package com.modify.vivo.ui.screen.menutext

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.modify.vivo.menutext.MenuTextStore
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.TonalCard
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator

/** 模块 → 菜单文字修改（Material 版） */
@Composable
fun MenuTextMaterial(state: MenuTextState) {
    val navigator = LocalNavigator.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("菜单文字修改") },
                navigationIcon = { TopBarBackButton(onClick = { navigator.pop() }) },
                colors = expressiveTopAppBarColors(),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            IntroCardMaterial(state)

            SectionTitle("顶部标题 / 搜索提示")
            OtherTextCardMaterial(state)

            SectionTitle("一级菜单（设置首页 · " + MenuTextStore.HOME_ITEMS.size + " 项）")
            HomeCardMaterial(state)

            SectionTitle("二级 / 三级页面（添加条目）")
            state.config.extras.forEachIndexed { index, extra ->
                ExtraCardMaterial(index = index, extra = extra, state = state)
            }
            Button(onClick = state::addExtra, modifier = Modifier.fillMaxWidth()) {
                Text("＋ 添加条目")
            }

            ActionCardMaterial(state)

            state.status?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun IntroCardMaterial(state: MenuTextState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "设置 · 一级菜单改名",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "只改文字；留空＝保持原文，点「应用」才生效。已填 " + state.homeCount + " 项。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.applied) "已应用（改完再点一次应用）" else "未应用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun OtherTextCardMaterial(state: MenuTextState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = state.config.toolbarTitle,
                onValueChange = state::applyToolbarTitle,
                label = { Text("左上角大标题（默认：设置）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.config.searchHint,
                onValueChange = state::applySearchHint,
                label = { Text("搜索框提示（默认：搜索设置项）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun HomeCardMaterial(state: MenuTextState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MenuTextStore.HOME_ITEMS.forEach { original ->
                OutlinedTextField(
                    value = state.config.homeOf(original),
                    onValueChange = { state.applyHome(original, it) },
                    label = { Text(original) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ExtraCardMaterial(index: Int, extra: MenuTextStore.Extra, state: MenuTextState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "第 " + (index + 1) + " 条",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { state.removeExtra(index) }) {
                    Text("删除")
                }
            }
            OutlinedTextField(
                value = extra.page,
                onValueChange = { state.applyExtraPage(index, it) },
                label = { Text("页面标题（进该页后顶部那行字；留空＝任意页面）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = extra.from,
                onValueChange = { state.applyExtraFrom(index, it) },
                label = { Text("原文（页面上现在显示的完整文字）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = extra.to,
                onValueChange = { state.applyExtraTo(index, it) },
                label = { Text("新文字") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ActionCardMaterial(state: MenuTextState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = state::resetToDefault,
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text("恢复默认")
            }
            Button(
                onClick = state::apply,
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.busy) "处理中…" else "应用")
            }
        }
    }
}