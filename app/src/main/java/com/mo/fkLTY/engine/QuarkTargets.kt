package com.mo.fkLTY.engine

/**
 * 夸克分享卡片(规则 4)的可选目标——仅限夸克系两个应用,不牵扯其他网盘。
 * UI 展示全部条目并标注安装状态;引擎只校验所选项是否可用(未安装则不干预,卡片跟随系统)。
 */
object QuarkTargets {

    data class App(val pkg: String, val label: String)

    val QUARK_BROWSER = App("com.quark.browser", "夸克")
    val QUARK_CLOUD = App("com.quark.clouddrive", "夸克网盘")

    val ALL = listOf(QUARK_BROWSER, QUARK_CLOUD)

    fun labelOf(pkg: String): String = ALL.firstOrNull { it.pkg == pkg }?.label ?: pkg
}
