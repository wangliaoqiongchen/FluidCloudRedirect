package com.mo.fkLTY.hook

import android.content.Context
import android.graphics.Bitmap
import com.mo.fkLTY.engine.BrowserAvailability
import com.mo.fkLTY.engine.CardPayloadText
import com.mo.fkLTY.engine.QuarkTargets
import com.mo.fkLTY.engine.RedirectEngine
import com.mo.fkLTY.engine.RedirectPrefs
import androidx.core.graphics.drawable.toBitmap
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.FileOutputStream

/**
 * 冗余 hook(17.32.453 新增):拦截 ActionData.parse(Context) —— 所有卡片 bean
 * (SchemeData/WebData/BaiduCloudData/IntentData/DeepLinkData/…) 的总出口。
 *
 * 两阶段:
 *  【前·显示层】若载荷是夸克分享卡片或浏览器卡片(服务端 JSON)且对应目标已被用户选择并安装,
 *        就地改写 text 字段:目标包名/显示名/安装态/标题/图标(所选应用图标渲染为本地 PNG,
 *        DisplayDataCreator 按 File(path).exists()+createFromPath 原生加载)——
 *        UI 显示与点击行为全部跟随用户选择,不再残留"官方浏览器/去安装夸克网盘"文案。
 *        核心:metis 解析 JSON 之前改写,解析后的一切原生流程不受影响。
 *  【后·规则层】遍历 parse 产出的 TextIntent 逐个过 RedirectEngine(规则匹配 + 幂等改写),
 *        并把原始识别文本作为回退匹配来源。
 */
class ActionDataHooker : XposedInterface.Hooker {

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val context = chain.getArg(0) as? Context
        if (context != null && chain.thisObject != null) {
            runCatching { rewritePayloadBeforeParse(chain.thisObject!!, context) }
        }
        val result = chain.proceed()
        try {
            if (context != null && result is List<*>) {
                val originalText = readTextField(chain.thisObject)
                for (item in result) {
                    if (item == null) continue
                    val bean = ReflectedTextIntent(item)
                    HookLog.verbose(
                        "card seen pkg=${bean.packageName}, textType=${bean.textType}, " +
                            "installed=${bean.isInstalled}, data=${bean.intent?.dataString}"
                    )
                    RedirectEngine.apply(context, bean, "actionData.parse", originalText)
                }
            }
        } catch (t: Throwable) {
            HookLog.once("err:actionData", "ActionDataHooker error: ${t.javaClass.simpleName}: ${t.message}")
        }
        return result
    }

    /** 解析前按载荷类型改写显示层(实验性:受 display_follow 开关控制,默认关 = 与 v1.0.7 一致) */
    private fun rewritePayloadBeforeParse(actionData: Any, context: Context) {
        val prefs = HookLog.prefs() ?: return
        if (!prefs.getBoolean(RedirectPrefs.KEY_DISPLAY_FOLLOW, false)) return

        val original = readTextField(actionData) ?: return
        // 载荷必须是合法 JSON 对象,否则绝不改写(防把坏 JSON 喂给 metis)
        if (!isValidJsonObject(original)) return

        val isQuark = CardPayloadText.looksQuark(original)
        val isBrowser = !isQuark && CardPayloadText.looksBrowser(original)
        if (!isQuark && !isBrowser) return

        val target: String
        val label: String
        if (isQuark) {
            target = prefs.getString(RedirectPrefs.KEY_TARGET_NETDISK, null)
                ?.trim()?.takeIf { it.isNotEmpty() } ?: return
            label = QuarkTargets.labelOf(target)
        } else {
            target = prefs.getString(RedirectPrefs.KEY_TARGET, null)
                ?.trim()?.takeIf { it.isNotEmpty() } ?: return
            label = appLabel(context, target) ?: return
        }
        // 目标未安装时不改显示层,保持原生面板(引擎侧同样会放行)
        if (!BrowserAvailability.isAvailable(context, target)) return

        val iconPath = renderTargetIcon(context, target)
        val mutated = CardPayloadText.rewrite(original, target, label, iconPath) ?: return
        // 改写结果必须是合法 JSON 对象,否则放弃(宁可显示残留也不破坏卡片)
        if (!isValidJsonObject(mutated)) {
            HookLog.verbose("mutated payload is not valid JSON; skipped")
            return
        }
        if (writeTextField(actionData, mutated)) {
            HookLog.verbose("card payload rewritten before parse (target=$target, kind=${if (isQuark) "quark" else "browser"})")
        }
    }

    /** JSON 对象合法性校验(失败返回 false,调用方放弃改写) */
    private fun isValidJsonObject(s: String): Boolean = try {
        org.json.JSONObject(s)
        true
    } catch (_: Throwable) {
        false
    }

    /** 把目标应用图标渲染为 metis 缓存内的本地 PNG(按目标包名缓存,存在即复用) */
    private fun renderTargetIcon(context: Context, targetPkg: String): String? = runCatching {
        val file = File(context.cacheDir, "fklty_icon_$targetPkg.png")
        if (!file.exists() || file.length() == 0L) {
            val drawable = context.packageManager.getApplicationIcon(targetPkg)
            val bitmap = drawable.toBitmap(192, 192)
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
        file.absolutePath
    }.getOrNull()

    private fun appLabel(context: Context, pkg: String): String? = runCatching {
        context.packageManager.getApplicationLabel(
            context.packageManager.getApplicationInfo(pkg, 0),
        ).toString()
    }.getOrNull()

    /** 反射读 ActionData.text(沿继承链查找) */
    private fun readTextField(actionData: Any?): String? {
        if (actionData == null) return null
        var c: Class<*>? = actionData.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField("text")
                f.isAccessible = true
                return f.get(actionData) as? String
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            } catch (_: Throwable) {
                return null
            }
        }
        return null
    }

    /** 反射写 ActionData.text(Kotlin val 字段,ART 允许 setAccessible 后写实例字段;失败返回 false) */
    private fun writeTextField(actionData: Any, value: String): Boolean {
        var c: Class<*>? = actionData.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField("text")
                f.isAccessible = true
                f.set(actionData, value)
                return true
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            } catch (_: Throwable) {
                return false
            }
        }
        return false
    }
}
