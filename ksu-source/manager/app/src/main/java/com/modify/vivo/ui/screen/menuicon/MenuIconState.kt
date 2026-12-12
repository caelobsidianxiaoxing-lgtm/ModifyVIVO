package com.modify.vivo.ui.screen.menuicon

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.modify.vivo.menuicon.MenuIconStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「模块 → 一级菜单图标与箭头」的状态与动作。
 *
 * 改动只存内存 + 图片立即落盘（vivo 冻进程会吞异步写）；点「应用」才写配置并重启设置。
 */
@Stable
class MenuIconState(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    /** 选图目标：哪个条目、选的是左图标还是箭头图标 */
    data class PickTarget(val original: String, val isArrow: Boolean)

    var config by mutableStateOf(MenuIconStore.load(context))
        private set
    var applied by mutableStateOf(MenuIconStore.isEnabled(context))
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var picking by mutableStateOf<PickTarget?>(null)
        private set
    var leftPreviews by mutableStateOf(loadPreviews(isArrow = false))
        private set
    var arrowPreviews by mutableStateOf(loadPreviews(isArrow = true))
        private set

    val configuredCount: Int get() = config.items.size

    private fun loadPreviews(isArrow: Boolean): Map<Int, Bitmap?> {
        val map = HashMap<Int, Bitmap?>()
        MenuIconStore.HOME_ITEMS.forEachIndexed { index, _ ->
            val file = if (isArrow) {
                MenuIconStore.arrowFile(context, index)
            } else {
                MenuIconStore.leftFile(context, index)
            }
            map[index] = MenuIconStore.loadImage(file)
        }
        return map
    }

    // ------------------------------------------------------------ 箭头

    fun applyArrowMode(original: String, mode: String) {
        val item = config.itemOf(original)
        config = config.withItem(original, item.copy(arrowMode = mode))
    }

    fun applyArrowText(original: String, value: String) {
        val item = config.itemOf(original)
        config = config.withItem(original, item.copy(arrowText = value))
    }

    // ------------------------------------------------------------ 左图标形状

    fun applyLeftShape(original: String, shape: String) {
        val item = config.itemOf(original)
        config = config.withItem(original, item.copy(leftShape = shape))
    }

    fun applyArrowShape(original: String, shape: String) {
        val item = config.itemOf(original)
        config = config.withItem(original, item.copy(arrowShape = shape))
    }

    /** 箭头图标大小（% of 行高，50–160） */
    fun applyArrowScale(original: String, value: Int) {
        val item = config.itemOf(original)
        config = config.withItem(original, item.copy(arrowScale = value.coerceIn(40, 100)))
    }

    // ------------------------------------------------------------ 选图

    fun beginPick(original: String, isArrow: Boolean) {
        picking = PickTarget(original, isArrow)
    }

    fun finishPick(uri: Uri?) {
        val target = picking
        picking = null
        if (uri == null || target == null) return
        val index = MenuIconStore.indexOf(target.original)
        if (index < 0) return
        val outcome = runCatching {
            val bitmap = MenuIconStore.decodeSelected(context, uri)
                ?: return@runCatching "解码失败（相册权限或格式问题）"
            val file = if (target.isArrow) {
                MenuIconStore.arrowFile(context, index)
            } else {
                MenuIconStore.leftFile(context, index)
            }
            if (!MenuIconStore.saveImage(file, bitmap)) return@runCatching "保存失败（磁盘写入被中断）"
            null
        }.getOrElse { "选择失败：" + it.message }
        status = outcome ?: if (target.isArrow) "已选择箭头图标" else "已选择左侧图标"
        val stamp = System.currentTimeMillis()
        val item = config.itemOf(target.original)
        config = config.withItem(
            target.original,
            if (target.isArrow) item.copy(arrowStamp = stamp) else item.copy(leftStamp = stamp),
        )
        if (target.isArrow) {
            arrowPreviews = loadPreviews(isArrow = true)
        } else {
            leftPreviews = loadPreviews(isArrow = false)
        }
    }

    fun clearLeft(original: String) {
        val index = MenuIconStore.indexOf(original)
        if (index < 0) return
        runCatching { MenuIconStore.leftFile(context, index).delete() }
        config = config.withItem(original, config.itemOf(original).copy(leftStamp = 0L))
        leftPreviews = loadPreviews(isArrow = false)
        status = "已清除左侧图标（" + original + "）"
    }

    fun clearArrow(original: String) {
        val index = MenuIconStore.indexOf(original)
        if (index < 0) return
        runCatching { MenuIconStore.arrowFile(context, index).delete() }
        config = config.withItem(original, config.itemOf(original).copy(arrowStamp = 0L))
        arrowPreviews = loadPreviews(isArrow = true)
        status = "已清除箭头图标（" + original + "）"
    }

    // ------------------------------------------------------------ 应用 / 恢复

    fun apply() {
        if (config.items.isEmpty()) {
            status = "一个都没改，先设点东西"
            return
        }
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { MenuIconStore.save(context, config) }
            val killed = if (ok) restartTarget() else false
            busy = false
            applied = ok
            status = when {
                !ok -> "保存失败，配置没有写入"
                killed -> "已应用，设置已重启，重新进设置看效果"
                else -> "已应用（未取得 root，需手动重启设置）"
            }
        }
    }

    fun resetToDefault() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { MenuIconStore.reset(context) }
            val killed = restartTarget()
            busy = false
            config = MenuIconStore.Config()
            applied = false
            leftPreviews = loadPreviews(isArrow = false)
            arrowPreviews = loadPreviews(isArrow = true)
            status = if (killed) "已恢复默认，设置已重启" else "已恢复默认（未取得 root，需手动重启设置）"
        }
    }

    private suspend fun restartTarget(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (!RootShell.isRooted) return@runCatching false
            RootShell.execOk("am force-stop " + TARGET_PACKAGE)
        }.getOrDefault(false)
    }

    private companion object {
        const val TARGET_PACKAGE = "com.android.settings"
    }
}

@Composable
fun rememberMenuIconState(): MenuIconState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { MenuIconState(context, scope) }
}