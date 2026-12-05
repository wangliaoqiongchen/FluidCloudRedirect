package com.mo.fkLTY.hook

import android.content.Context
import com.mo.fkLTY.engine.RedirectEngine
import io.github.libxposed.api.XposedInterface

/**
 * 冗余 hook(17.32.453 新增):拦截 ActionData.parse(Context) —— 所有卡片 bean
 * (SchemeData/WebData/BaiduCloudData/IntentData/DeepLinkData/…) 的总出口。
 *
 * 17.32.453 实测:夸克分享卡片由服务端 platform.appPackage 指定网盘包名
 * (如 com.quark.clouddrive),网盘 App 未安装时 UI 走"去安装"面板跳软件商店,
 * 根本不会调用 TextIntent.invoke——必须在 parse 出口就地改写,并同步 isInstalled。
 *
 * 另:卡片 intent 的 data 可能是网盘 App 私有 scheme(服务端 deeplink),
 * 本钩子把原始识别文本(ActionData.text)传给引擎作回退匹配来源。
 *
 * 显示层说明:用户看到的卡片由 DisplayDataCreator 直接用服务端对象渲染,
 * ActionData.text 只是它的 JSON 副本,在此改写影响不到卡片显示——
 * 本钩子只负责点击行为,不碰显示(显示跟随方案已验证无效并移除)。
 *
 * 引擎自身幂等(pkg==target 跳过),与主 hook/逐 bean hook 并挂互为保险。
 */
class ActionDataHooker : XposedInterface.Hooker {

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val result = chain.proceed()
        try {
            val context = chain.getArg(0) as? Context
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

    /** 反射读 ActionData.text(原始识别文本,沿继承链查找) */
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
}
