package com.modify.vivo.ui.screen.module

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * 模块页的第一版占位 UI：
 * 竖排、一行一个可点击条目（每行独立卡片），后续再填真实功能。
 */
private val placeholderIcons = listOf(
    Icons.Filled.Extension,
    Icons.Filled.Palette,
    Icons.Filled.Security,
    Icons.Filled.Tune,
    Icons.Filled.Build,
    Icons.Filled.Memory,
)

private const val PLACEHOLDER_TITLE = "自定义文本"
private const val PLACEHOLDER_SUMMARY = "这里是小字说明"

@Composable
fun ModulePager(
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    when (LocalUiMode.current) {
        UiMode.Miuix -> ModulePlaceholderMiuix(bottomInnerPadding)
        UiMode.Material -> ModulePlaceholderMaterial(bottomInnerPadding)
    }
}

@Composable
private fun ModulePlaceholderMaterial(bottomInnerPadding: Dp) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        placeholderIcons.forEach { icon ->
            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        onClick = {},
                        headlineContent = { Text(PLACEHOLDER_TITLE) },
                        supportingContent = { Text(PLACEHOLDER_SUMMARY) },
                        leadingContent = { MaterialIcon(icon, contentDescription = null) },
                        trailingContent = {
                            MaterialIcon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                            )
                        },
                    )
                })
            )
        }
        Spacer(Modifier.height(bottomInnerPadding))
    }
}

@Composable
private fun ModulePlaceholderMiuix(bottomInnerPadding: Dp) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        placeholderIcons.forEach { icon ->
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = PLACEHOLDER_TITLE,
                    summary = PLACEHOLDER_SUMMARY,
                    startAction = {
                        MiuixIcon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                            tint = colorScheme.onBackground,
                        )
                    },
                    onClick = {},
                )
            }
        }
        Spacer(Modifier.height(bottomInnerPadding))
    }
}
