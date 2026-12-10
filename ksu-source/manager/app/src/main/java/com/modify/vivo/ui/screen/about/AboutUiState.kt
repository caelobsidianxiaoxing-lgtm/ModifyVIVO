package com.modify.vivo.ui.screen.about

import androidx.compose.runtime.Immutable

/** 关于页的一行外链：显示的标题 + 要打开的地址 */
@Immutable
data class LinkInfo(
    val fullText: String,
    val url: String,
)

@Immutable
data class AboutUiState(
    val title: String,
    val appName: String,
    val versionName: String,
    val links: List<LinkInfo>,
)

@Immutable
data class AboutScreenActions(
    val onBack: () -> Unit,
    val onOpenLink: (String) -> Unit,
)
