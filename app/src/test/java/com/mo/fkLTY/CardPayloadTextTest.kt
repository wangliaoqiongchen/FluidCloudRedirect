package com.mo.fkLTY

import com.mo.fkLTY.engine.CardPayloadText
import com.mo.fkLTY.engine.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 卡片显示层载荷改写测试(夸克分享 / 浏览器卡片) */
class CardPayloadTextTest {

    private val quarkJson = "{\n" +
        "\"deeplink\":\"qkcloudlink://www.uc.cn/d28241335bda4522a538cc12052f89dd?action=open_url" +
        "&url=https%3a%2f%2fpan.quark.cn%2fs%2f563f986e153d\",\n" +
        "\"panelId\":1,\n" +
        "\"platform\":{\"appName\":\"夸克网盘\",\"appPackage\":[\"com.quark.clouddrive\"]," +
        "\"cardTitle\":\"安装“夸克网盘”查看\",\"platformType\":3003},\n" +
        "\"cardIcon\":{\"largeIcon\":\"https://store.heytapimage.com/img/quark.png\"," +
        "\"smallIcon\":\"https://store.heytapimage.com/img/quark_s.png\"},\n" +
        "\"pkgInfos\":[{\"installed\":false,\"pkgName\":\"com.quark.clouddrive\"}],\n" +
        "\"textContent\":{\"content\":\"https://pan.quark.cn/s/563f986e153d\"},\n" +
        "\"title\":\"前往一加软件商店安装\"\n" +
        "}"

    private val browserJson = "{\n" +
        "\"deeplink\":\"heytapbrowser://webpage?url=http%3A%2F%2Fwww.hdhej.com\",\n" +
        "\"platform\":{\"appName\":\"OPPO浏览器\",\"appPackage\":[\"com.heytap.browser\"]," +
        "\"cardTitle\":\"打开\",\"platformType\":3001},\n" +
        "\"cardIcon\":{\"largeIcon\":\"https://store.heytapimage.com/img/heytap.png\"," +
        "\"smallIcon\":\"https://store.heytapimage.com/img/heytap_s.png\"," +
        "\"downloadIcon\":\"https://store.heytapimage.com/img/heytap_d.png\"},\n" +
        "\"pkgInfos\":[{\"installed\":true,\"pkgName\":\"com.heytap.browser\"}],\n" +
        "\"title\":\"打开网页\"\n" +
        "}"

    private val ICON = "/data/user/0/com.oplus.metis/cache/fklty_icon_com.microsoft.emmx.png"

    @Test
    fun `payload detection`() {
        assertTrue(CardPayloadText.looksQuark(quarkJson))
        assertFalse(CardPayloadText.looksQuark(browserJson))
        assertTrue(CardPayloadText.looksBrowser(browserJson))
        assertFalse(CardPayloadText.looksBrowser(quarkJson))
        assertFalse(CardPayloadText.looksQuark("{\"panelId\":1}"))
    }

    @Test
    fun `quark payload follows chosen target`() {
        val out = CardPayloadText.rewrite(quarkJson, "com.quark.browser", "夸克", ICON)!!
        assertFalse(out.contains("com.quark.clouddrive"))
        assertTrue(out.contains("\"appPackage\":[\"com.quark.browser\"]"))
        assertTrue(out.contains("\"pkgName\":\"com.quark.browser\""))
        assertTrue(out.contains("\"appName\":\"夸克\""))
        assertTrue(out.contains("\"installed\":true"))
        assertFalse(out.contains("安装“夸克网盘”查看"))
        assertFalse(out.contains("前往一加软件商店安装"))
    }

    @Test
    fun `quark payload icons follow target and deeplink is unwrapped`() {
        val out = CardPayloadText.rewrite(quarkJson, "com.quark.clouddrive", "夸克网盘", ICON)!!
        assertTrue(out.contains("\"largeIcon\":\"$ICON\""))
        assertTrue(out.contains("\"smallIcon\":\"$ICON\""))
        assertFalse(out.contains("store.heytapimage.com"))
        assertFalse(out.contains("qkcloudlink://"))
        assertTrue(out.contains("\"deeplink\":\"https://pan.quark.cn/s/563f986e153d\""))
        // 解包出的真实链接可被 Policy 复核
        assertTrue(Policy.isValidHttpUrl("https://pan.quark.cn/s/563f986e153d"))
    }

    @Test
    fun `browser payload follows chosen browser`() {
        val out = CardPayloadText.rewrite(browserJson, "com.microsoft.emmx", "Edge", ICON)!!
        assertFalse(out.contains("com.heytap.browser"))
        assertTrue(out.contains("\"appPackage\":[\"com.microsoft.emmx\"]"))
        assertTrue(out.contains("\"pkgName\":\"com.microsoft.emmx\""))
        assertTrue(out.contains("\"appName\":\"Edge\""))
        assertTrue(out.contains("\"largeIcon\":\"$ICON\""))
        assertTrue(out.contains("\"downloadIcon\":\"$ICON\""))
        // 浏览器协议 deeplink 保持原样:引擎的规则 1 负责解出真实 URL
        assertTrue(out.contains("heytapbrowser://webpage?url=http%3A%2F%2Fwww.hdhej.com"))
    }

    @Test
    fun `no icon path leaves icons untouched`() {
        val out = CardPayloadText.rewrite(browserJson, "com.microsoft.emmx", "Edge", null)!!
        assertTrue(out.contains("store.heytapimage.com"))
        assertFalse(out.contains(ICON))
    }

    @Test
    fun `rewrite is idempotent`() {
        val once = CardPayloadText.rewrite(quarkJson, "com.quark.clouddrive", "夸克网盘", ICON)!!
        assertNull(CardPayloadText.rewrite(once, "com.quark.clouddrive", "夸克网盘", ICON))
    }

    @Test
    fun `unrelated payload returns null`() {
        assertNull(CardPayloadText.rewrite("{\"panelId\":1}", "com.quark.browser", "夸克", ICON))
    }

    @Test
    fun `policy still unwraps the real card data`() {
        val scene = Policy.evaluate(
            "com.quark.clouddrive", 17,
            "qkcloudlink://www.uc.cn/d28241335bda4522a538cc12052f89dd?action=open_url" +
                "&url=https%3a%2f%2fpan.quark.cn%2fs%2f563f986e153d",
            com.mo.fkLTY.engine.RuleToggles(true, true, true, true, false),
        )
        assertEquals("https://pan.quark.cn/s/563f986e153d", scene?.extractedUrl)
        assertEquals("rule4_quark_share", scene?.rule)
    }
}
