package com.mo.fkLTY.hook

import android.content.Context
import com.mo.fkLTY.engine.RedirectEngine
import io.github.libxposed.api.XposedInterface

/**
 * 冗余 hook(17.32.453 新增):拦截 ActionData.parse(Context) —— 所有卡片 bean
 * (SchemeData/WebData/BaiduCloudData/IntentData/DeepLinkData/…) 的总出口。
 *
 * 17.32.453 实测:网盘分享卡片由服务端 platform.appPackage 指定网盘包名
 * (如 com.quark.clouddrive),网盘 App 未安装时 UI 走"去安装"面板跳软件商店,
 * 根本不会调用 TextIntent.invoke——必须在 parse 出口就地改写,并同步 isInstalled。
 *
 * 引擎自身幂等(pkg==target 跳过),与主 hook/逐 bean hook 并挂互为保险。
 */
class ActionDataHooker : XposedInterface.Hooker {

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val result = chain.proceed()
        try {
            val context = chain.getArg(0) as? Context
            if (context != null && result is List<*>) {
                for (item in result) {
                    if (item != null) {
                        RedirectEngine.apply(context, ReflectedTextIntent(item), "actionData.parse")
                    }
                }
            }
        } catch (t: Throwable) {
            HookLog.once("err:actionData", "ActionDataHooker error: ${t.javaClass.simpleName}: ${t.message}")
        }
        return result
    }
}
