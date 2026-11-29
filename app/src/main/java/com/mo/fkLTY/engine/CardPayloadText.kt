package com.mo.fkLTY.engine

/**
 * 卡片显示层修复:在 metis 把 ActionData.text(服务端 JSON)解析成卡片之前,
 * 就地改写其中的目标包名/名称/标题/安装态/deeplink/图标路径,让 UI 原生渲染为
 * "用用户选择的目标应用打开",而不是显示服务端指定的应用 + 引导安装。
 *
 * 覆盖两类载荷:
 * - 夸克分享卡片(qkcloudlink:// 包装 scheme,deeplink 内嵌真实 https 链接);
 * - 浏览器卡片(heytapbrowser:// 协议 / com.heytap.browser 包名)。
 *
 * 纯字符串逻辑,可单元测试;只做定向替换,数据不出设备。
 * iconPath:引擎预先把所选应用图标渲染好的本地 PNG 绝对路径
 * (DisplayDataCreator 对 largeIcon 做 new File(path).exists() + Drawable.createFromPath)。
 */
object CardPayloadText {

    /** 是否为夸克分享载荷 */
    fun looksQuark(text: String): Boolean =
        text.contains("pan.quark.cn") || text.contains("qkpanso.com") || text.contains("qkcloudlink://")

    /** 是否为浏览器类载荷(OPPO 浏览器协议卡片/包名) */
    fun looksBrowser(text: String): Boolean =
        text.contains("com.heytap.browser") || text.contains("heytapbrowser://")

    /**
     * @param text       ActionData.text 原始 JSON
     * @param targetPkg  目标应用包名(浏览器目标或夸克目标)
     * @param targetLabel 目标应用显示名
     * @param iconPath   目标应用图标的本地 PNG 路径(可空;空则不改图标)
     * @return 改写后的 JSON;无需或无法改写时返回 null
     */
    fun rewrite(text: String, targetPkg: String, targetLabel: String, iconPath: String?): String? {
        var out = text

        // 1. 图标:所有 largeIcon/smallIcon/downloadIcon 值 → 本地 PNG 路径(跟随所选应用)
        if (iconPath != null) {
            out = Regex("\"(largeIcon|smallIcon|downloadIcon)\":\"[^\"]*\"")
                .replace(out) { m -> "\"${m.groupValues[1]}\":\"$iconPath\"" }
        }

        // 2. deeplink 解包:qkcloudlink://...&url=<编码链接> → 真实 https 链接
        //    (让 metis 原生构建的 intent 直接携带可打开的分享链接)
        val deeplinkRe = Regex("\"deeplink\":\"([^\"]+)\"")
        deeplinkRe.find(out)?.let { m ->
            Policy.extractQuarkUrl(m.groupValues[1])?.let { real ->
                if (real != m.groupValues[1]) {
                    out = out.replace(m.value, "\"deeplink\":\"$real\"")
                }
            }
        }

        // 3. 目标包名
        for (legacy in arrayOf("com.quark.clouddrive", "com.quark.browser", "com.heytap.browser")) {
            if (legacy != targetPkg) out = out.replace(legacy, targetPkg)
        }

        // 4. 显示名与安装态
        out = Regex("\"appName\":\"[^\"]*\"").replace(out, "\"appName\":\"$targetLabel\"")
        out = out.replace("\"installed\":false", "\"installed\":true")

        // 5. 标题/卡片文案:去掉"去安装"引导
        out = out.replace("安装“夸克网盘”查看", "打开")
        out = out.replace("前往一加软件商店安装", "打开")

        return out.takeIf { it != text }
    }
}
