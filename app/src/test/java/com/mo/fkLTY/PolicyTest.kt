package com.mo.fkLTY

import com.mo.fkLTY.engine.Policy
import com.mo.fkLTY.engine.RuleToggles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Policy 与旧模块 a/m.d 逐行对位的行为测试(01 号文档 §2.4 三规则)+
 * 新版扩展规则(17.32.453 网盘分享卡片)。
 */
class PolicyTest {

    private val on = RuleToggles(
        protocol = true,
        textSearch = true,
        heytapHttp = true,
        netdiskShare = true,
        anyBrowserCard = false,
    )

    private fun evaluate(pkg: String? = null, textType: Int? = null, data: String? = null) =
        Policy.evaluate(pkg, textType, data, on)

    @Test
    fun `rule1 extracts url param`() {
        val scene = evaluate(
            data = "heytapbrowser://webpage?url=https%3A%2F%2Fexample.com%2Ftest",
        )
        assertEquals("https://example.com/test", scene?.extractedUrl)
        assertEquals("rule1_protocol", scene?.rule)
    }

    @Test
    fun `rule1 accepts undecoded url`() {
        val scene = evaluate(data = "heytapbrowser://webpage?url=https://example.com/a?b=1")
        assertEquals("https://example.com/a?b=1", scene?.extractedUrl)
    }

    @Test
    fun `rule1 prefix is case insensitive`() {
        val scene = evaluate(data = "HeyTapBrowser://webpage?url=https://example.com")
        assertEquals("https://example.com", scene?.extractedUrl)
    }

    @Test
    fun `rule1 requires webpage host`() {
        assertNull(evaluate(data = "heytapbrowser://other?url=https://example.com"))
    }

    @Test
    fun `rule1 without query fails`() {
        assertNull(evaluate(data = "heytapbrowser://webpage"))
    }

    @Test
    fun `rule1 with non-http url fails`() {
        assertNull(evaluate(data = "heytapbrowser://webpage?url=ftp://example.com/file"))
    }

    @Test
    fun `rule1 short-circuits later rules when unparseable`() {
        // 协议前缀命中但解析失败 → 即使 textType==29 也不干预(与旧实现一致)
        assertNull(evaluate(textType = 29, data = "heytapbrowser://garbage"))
    }

    @Test
    fun `rule2 matches text search cards`() {
        val scene = evaluate(textType = 29)
        assertNull(scene?.extractedUrl)
        assertEquals("rule2_text_search", scene?.rule)
    }

    @Test
    fun `rule2 does not match other text types`() {
        assertNull(evaluate(textType = 2, data = "intent://whatever"))
    }

    @Test
    fun `rule3 matches heytap http cards`() {
        val scene = evaluate(pkg = "com.heytap.browser", data = "https://example.com/page")
        assertNull(scene?.extractedUrl)
        assertEquals("rule3_heytap_http", scene?.rule)
    }

    @Test
    fun `rule3 ignores other packages`() {
        assertNull(evaluate(pkg = "com.other.app", data = "https://example.com/page"))
    }

    @Test
    fun `rule3 ignores non-http data`() {
        assertNull(evaluate(pkg = "com.heytap.browser", data = "intent://example.com#Intent;end"))
    }

    @Test
    fun `rule4 unwraps qkcloudlink wrapper scheme`() {
        // 真机实测:卡片 data 是夸克包装 scheme,真实链接藏在 url 参数(URL 编码)
        val scene = evaluate(
            pkg = "com.quark.clouddrive",
            data = "qkcloudlink://www.uc.cn/d28241335bda4522a538cc12052f89dd?action=open_url" +
                "&url=https%3a%2f%2fpan.quark.cn%2fs%2f563f986e153d",
        )
        assertEquals("https://pan.quark.cn/s/563f986e153d", scene?.extractedUrl)
        assertEquals("rule4_quark_share", scene?.rule)
    }

    @Test
    fun `rule4 matches direct quark share link`() {
        val scene = evaluate(pkg = null, data = "https://pan.quark.cn/s/563f986e153d")
        assertEquals("https://pan.quark.cn/s/563f986e153d", scene?.extractedUrl)
        assertEquals("rule4_quark_share", scene?.rule)
    }

    @Test
    fun `rule4 matches quark apex domain and qkpanso`() {
        assertEquals("https://quark.cn/s/abc", evaluate(data = "https://quark.cn/s/abc")?.extractedUrl)
        assertEquals(
            "https://www.qkpanso.com/s/xyz",
            evaluate(data = "https://www.qkpanso.com/s/xyz")?.extractedUrl,
        )
        assertEquals("https://m.pan.quark.cn/s/abc", evaluate(data = "https://m.pan.quark.cn/s/abc")?.extractedUrl)
    }

    @Test
    fun `rule4 ignores other netdisk hosts`() {
        // 仅限夸克,不牵扯其他网盘
        assertNull(evaluate(pkg = "com.baidu.netdisk", data = "https://pan.baidu.com/s/1abc"))
        assertNull(evaluate(data = "https://www.alipan.com/s/xyz"))
        assertNull(evaluate(data = "https://cloud.189.cn/t/abc"))
    }

    @Test
    fun `rule4 does not match lookalike hosts`() {
        // host 必须完全落在夸克域名集合内;quark.cn 顶域的任意子域均视为夸克链接
        assertNull(evaluate(data = "https://pan.quark.cn.evil.com/s/abc"))
        assertNull(evaluate(data = "https://example.com/s/abc"))
    }

    @Test
    fun `rule4 can be disabled`() {
        val off4 = on.copy(netdiskShare = false)
        assertNull(Policy.evaluate("com.baidu.netdisk", null, "https://pan.quark.cn/s/1", off4))
    }

    @Test
    fun `rule4 does not fire for non-http`() {
        assertNull(evaluate(data = "quark://app/share?k=abc"))
    }

    @Test
    fun `rule5 disabled by default`() {
        assertNull(evaluate(pkg = "com.microsoft.emmx", data = "https://example.com/page"))
    }

    @Test
    fun `rule5 matches other browser when enabled`() {
        val on5 = on.copy(anyBrowserCard = true)
        val scene = Policy.evaluate(
            "com.microsoft.emmx", null, "https://example.com/page", on5,
        ) { pkg -> pkg == "com.microsoft.emmx" }
        assertEquals("rule5_browser_card", scene?.rule)
    }

    @Test
    fun `rule5 requires browser callback`() {
        val on5 = on.copy(anyBrowserCard = true)
        assertNull(
            Policy.evaluate(
                "com.some.random.app", null, "https://example.com/page", on5,
            ) { false },
        )
    }

    @Test
    fun `toggles can disable rules`() {
        val off = RuleToggles(
            protocol = false, textSearch = false, heytapHttp = false,
            netdiskShare = false, anyBrowserCard = false,
        )
        assertNull(
            Policy.evaluate(
                "com.heytap.browser", 29, "heytapbrowser://webpage?url=https://example.com", off,
            )
        )
    }

    @Test
    fun `null and blank data never matches`() {
        assertNull(evaluate())
        assertNull(evaluate(data = "   "))
        assertFalse(Policy.isValidHttpUrl(null))
        assertFalse(Policy.isValidHttpUrl("  "))
        assertFalse(Policy.isValidHttpUrl("not a url"))
        assertTrue(Policy.isValidHttpUrl("HTTPS://Example.COM"))
    }
}
