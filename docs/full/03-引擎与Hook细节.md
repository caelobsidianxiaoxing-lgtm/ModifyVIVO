# 三、引擎与 Hook 细节

## 1. 入口

```kotlin
// hook/ModifyVivoHook.kt
handleLoadPackage(lpparam):
  if pkg == "com.modify.vivo": 写 files/lsp_injected.pid（pid）
  ModuleRegistry.installFor(pkg, processName, classLoader)
```

## 2. 分发（ModuleRegistry）

```kotlin
if (存在 /data/bbkcore/modifyvivo/disable) return       // 全局暂停
matched = modules.filter { "*" in scopes || pkg in scopes || pkg in scope.txt }
if (matched.any { it.needsMonitors }) Engine.installMonitors(classLoader)
matched.forEach { m ->
  runCatching {
    m.textIds.forEach { Engine.registerText(it, m.id) }
    m.iconIds.forEach { Engine.registerIcon(it, m.id) }
    m.alphaIds.forEach { Engine.registerAlpha(it, m.id) }
    m.install()
  }.onFailure { 记录日志，不影响其他模块 }
}
```

## 3. 监视器（Engine.installMonitors）

| Hook | 时机 | 行为 |
|---|---|---|
| Activity.onCreate/onResume | after | 窗口背景 + 遍历 root 应用替换 + 采集 Activity |
| View.onAttachedToWindow | after | 对单个 View 做文本/图片/透明度/拨号键/卡包/圆角/采集 |
| TextView.setText(CharSequence) | before | 替换参数 |
| TextView.setText(CharSequence, BufferType) | before | 同上 |
| TextView.setText(int) | after | 取资源字符串再替换 |
| TextView.setHint(CharSequence) | before | 搜索框提示 |
| ImageView.setImageResource(int) | after | 按资源名替换 |
| ImageView.setImageDrawable(Drawable) | after | 按控件 id 替换 |
| View.setBackgroundResource(int) | after | 按 id/资源名替换背景 |

补充（ExtraHooks）：`View.setBackground`、`View.setBackgroundDrawable`、重复的 `setImageResource`、
`PhoneWindow.setBackgroundDrawable`。

## 4. 文本替换算法

```
idName = getResourceEntryName(tv.id)

A. 关于本机行匹配
   若 id 含 summary：找同一容器里的 title（6 层内、含一层递归）
   key = title 文本；若 rows.txt 命中返回值；
   若 key 是 labels.txt 的新值，则反查原字段名再查 rows.txt

B. 直读覆盖
   模块目录下 "<idName>.txt" 非空 → 直接返回其内容

C. 映射表
   依次尝试该 idName 注册的所有模块的 texts.txt：map[原文]

D. 都不命中 → 不改
```

文本透明度：`text_alpha.txt` 0–100，改 `setTextColor` 的 alpha。

## 5. 图片替换算法

```
name = getResourceName(resId) 或控件 id
module = 精确 / 包含匹配
target = icons.txt[name] ?: 资源名末段
file = 模块目录/target(.png/.webp/.jpg)
bitmap = decode（mtime 缓存，跳过 1x1）
setImageDrawable + imageTintList = null
```

## 6. 背景替换

- 窗口：按包名/类名选模块 → BitmapDrawable + Gravity.FILL + window_alpha
- 视图：`replaceBackground` 先控件 id 名、再资源名；命中后设 background
- 指纹卡片圆角：`clipToOutline` 或 GradientDrawable.cornerRadius
- 拨号键：Button 文本 → RoundedBitmapDrawable（按 radius.txt）

## 7. 防重入与异常

```kotlin
object Guard {
  ThreadLocal<Int> depth
  fun <T> protect(block): T? {
    if (depth > 2) return null
    depth++; try { return block() } catch (t) { log } finally { depth-- }
  }
}
```
所有 Hook 回调、替换动作都包在 protect 里。

## 8. 采集（Probe）

- `/data/bbkcore/modifyvivo/_probe/on` 存在才开启
- 写 `_probe.log`：`TEXT|pkg|class|id|text`、`ICON|pkg|class|res`、`VIEW|pkg|class|id`、`ACT|pkg|activity`
- 去重后追加，供后续填表

## 9. 属性类操作

- 品牌：`ro.vivo.product.series`、`persist.vivo.product.series`、`/data/adb/service.d/zz_iqoo_hide.sh`
- 型号：`ro.vivo.market.name`（关于本机顶部大字实际读的是它）、`ro.product.model`
- 使用 `/data/adb/ksu/bin/resetprop`（PATH 里没有 resetprop）
- 首次修改记录原值到 `files/orig_market_name.txt`，恢复时回写；无记录回退 V2505A / iQOO 15

## 10. 上游工具链

- Xposed API 用 `app/libs/xposed-api.jar`（compileOnly，stub 签名与真实一致）
- R8 保留 `com.modify.vivo.hook.**` 与 `de.robv.android.xposed.**`，否则入口类被改名导致 LSPosed 找不到
