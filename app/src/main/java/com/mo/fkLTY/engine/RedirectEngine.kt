package com.mo.fkLTY.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.mo.fkLTY.hook.HookLog
import com.mo.fkLTY.hook.ReflectedTextIntent

/**
 * 重定向执行体(旧模块 redirectBrowser 的重写):只改 bean 字段与 Intent 对象本身,
 * 不改方法返回值、不拦截调用,原方法后续的 startActivity/startByZoom 自然使用改写后的值
 * ——这是旧模块被验证能覆盖所有下游路径的关键(01 号文档 §2.3)。
 *
 * 目标解析(两个独立选择,互不牵连):
 * - 浏览器类规则(1/2/3/5)→ 远程偏好 target_browser_package(如 Edge);
 * - 夸克分享规则(4)→ 远程偏好 target_netdisk_package(仅限夸克 / 夸克网盘);
 *   未设置时夸克卡片完全不干预、跟随系统。
 */
object RedirectEngine {

    /**
     * @param source      调用来源(主 hook "invoke" / 冗余 hook "parseIntent"/"actionData.parse"),用于日志区分
     * @param fallbackUrl 原始识别文本(ActionData.text):intent data 是夸克 App 私有 scheme 时的回退匹配/回填来源
     */
    fun apply(context: Context, bean: ReflectedTextIntent, source: String, fallbackUrl: String? = null) {
        val prefs = HookLog.prefs() ?: run {
            HookLog.once("prefs", "Remote preferences unavailable; redirection disabled")
            return
        }

        val intent = bean.intent ?: return
        val toggles = RedirectPrefs.toggles(prefs)
        val pkg = bean.packageName

        // 先评估规则,再按规则类别取各自独立的目标
        var scene = Policy.evaluate(pkg, bean.textType, intent.dataString, toggles) { candidate ->
            BrowserAvailability.isBrowserPackage(context, candidate)
        }
        // intent data 是 App 私有 scheme(如 quark://)时,用原始识别文本回退匹配
        var useFallbackData = false
        if (scene == null && fallbackUrl != null) {
            scene = Policy.evaluate(pkg, bean.textType, fallbackUrl, toggles) { candidate ->
                BrowserAvailability.isBrowserPackage(context, candidate)
            }
            val dataIsHttp = intent.dataString?.let { Policy.isValidHttpUrl(it) } == true
            useFallbackData = scene != null && scene.extractedUrl == null && !dataIsHttp
        }
        if (scene == null) return

        val target = when (scene.targetKind) {
            Policy.TargetKind.NETDISK -> prefs.getString(RedirectPrefs.KEY_TARGET_NETDISK, null)
                ?.trim()?.takeIf { it.isNotEmpty() } ?: return  // 未选择夸克目标 → 不干预
            Policy.TargetKind.BROWSER -> prefs.getString(RedirectPrefs.KEY_TARGET, null)
                ?.trim()?.takeIf { it.isNotEmpty() } ?: return  // 未选择浏览器 → 不干预
        }

        // 幂等键:metis 自己选中的就是目标应用,或冗余 hook 已改写过 → 跳过(03 号文档 §4.3)
        if (pkg == target) return

        if (!BrowserAvailability.isAvailable(context, target)) {
            HookLog.once("target:$target", "Selected target is unavailable: $target (rule=${scene.rule}, via=$source)")
            return
        }

        // ★ 核心三连:先清精确目标(组件名/选择器优先级高于包名),再 setPackage(01 号文档 §2.3)
        bean.setPackageName(target)
        intent.component = null
        intent.selector = null
        intent.setPackage(target)
        if (scene.extractedUrl != null) {
            intent.action = Intent.ACTION_VIEW
            intent.data = Uri.parse(scene.extractedUrl)
        } else if (useFallbackData && fallbackUrl != null) {
            // 卡片 data 是私有 scheme,目标应用可能打不开:回填原始 http(s) 链接
            intent.action = Intent.ACTION_VIEW
            intent.data = Uri.parse(fallbackUrl.trim())
        }

        // 同步卡片元数据:isInstalled 决定 metis UI 走"打开"还是"去安装面板"(17.32.453 网盘卡片实测);
        // 清空服务端塞的 appName/appIcon,让 UI 按新包名重新解析名称与图标
        bean.setInstalled(true)
        bean.setAppName(null)
        bean.setAppIcon(null)

        HookLog.log(
            "Redirected package=$target, rule=${scene.rule}, via=$source, " +
                "action=${intent.action}, data=${intent.dataString}"
        )
    }
}
