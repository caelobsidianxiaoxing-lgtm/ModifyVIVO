# ModifyVIVO 注入与实现总览（详细版）

> 本文档描述：软件分层、模块划分、每个模块的注入目标、配置格式、还原策略与构建方式。
> 阅读顺序建议：00 总览 → 01 注入机制 → 02 配置与 UI → 03 采集与定位 → 04 已知问题。

## 1. 软件定位

ModifyVIVO = 一个 LSPosed 模块 + 自带管理界面。
在目标进程（设置、SystemUI、电话、桌面等）运行时替换文字、图片、背景与少量系统属性，
不改系统分区、不刷机，全部改动可关闭、可还原。

## 2. 三层结构

```
┌──────────────────────────────────────────────┐
│ 管理 App（Kotlin + Compose，Material / Miuix）│
│  - 选图、裁剪预览、编辑文字映射               │
│  - 写入配置到 /data/bbkcore/modifyvivo/…      │
│  - 应用后 am force-stop 目标应用让配置重载    │
└──────────────────┬───────────────────────────┘
                   │ 配置文件（777 目录、644 文件）
┌──────────────────▼───────────────────────────┐
│ 配置层 /data/bbkcore/modifyvivo/<module>/     │
│  texts.txt / icons.txt / bg.png / src.png …   │
└──────────────────┬───────────────────────────┘
                   │ 目标进程启动时读取
┌──────────────────▼───────────────────────────┐
│ 注入层（LSPosed）                             │
│  ModifyVivoHook → ModuleRegistry → FeatureModule
│  监视器：Activity / attach / setText / setImage │
└──────────────────────────────────────────────┘
```

## 3. 模块清单

| id | 名称 | 作用域 | 主要能力 |
|---|---|---|---|
| background | 背景自定义 | `*`（排除桌面/支付/自身/SystemUI） | 窗口背景、覆盖范围 |
| bg_effect | 背景图与效果 | settings | 原图/渐变/透明、纵向裁切 |
| account | 账号区 | settings | `account_title`、`summary_ex`、头像 |
| menu_text | 基础一级菜单文字 | settings | title/summary/subtitle/search 映射 |
| status_text | 修改右侧小字 | settings | 已开启/已连接等状态文字批量替换 |
| device_info | 关于本机 | settings | 型号/处理器等行标签与值、品牌属性 |
| system_card | 系统卡片 | settings、updater | 顶部图、升级页大卡片 |
| click_alpha | 点击框透明度 | settings | 按资源名调 alpha |
| super_card | 超级卡包 | systemui、supercard、launcher | 卡片底图 |
| fingerprint | 指纹弹窗 | systemui、fingerprint* | 弹窗背景、圆角 |
| dialpad | 电话拨号 | contacts、phone、dialer | 键区/底部底图 |
| game_sidebar | 游戏侧边栏 | gamecube、gamespace | 左右两侧背景 |
| update_fake | 系统升级伪装 | updater | 版本号 999.99、隐藏红点 |
| noshot | 强制截屏 | `*` | 去 FLAG_SECURE（App + system_server） |

## 4. 核心设计原则

1. **定位优先资源名**：`getResourceEntryName(view.id)`，其次资源名包含匹配、类名、容器结构；
   文字只用于“这一行是什么”的语义判断，不用来点击/定位。
2. **单模块隔离**：每个模块独立安装、独立 try/catch。一个模块出错不会影响其他模块。
3. **可还原**：
   - 文件类：删配置即恢复。
   - 属性类：首次修改记录原值（`orig_market_name.txt`），恢复时写回。
   - 全局：`disable` 文件暂停所有注入。
4. **幂等 + 防重入**：Guard 的 ThreadLocal 深度计数，值相同不重复写。
5. **失败可见**：统一日志 tag `ModifyVIVO-Mod`；采集模式把命中的资源名写文件。

## 5. 目录结构（源码）

```
ksu-source/manager/app/src/main/java/com/modify/vivo/
├── hook/ModifyVivoHook.kt        LSPosed 入口
├── mod/
│   ├── ModCore.kt                文件定位、位图缓存、日志
│   ├── ModuleBase.kt             FeatureModule 接口 + 注册表
│   ├── engine/Engine.kt          监视器、替换、窗口背景、采集、强制截屏
│   ├── config/ModConfigRepo.kt   App 侧读写配置（root 写入）
│   ├── config/ImageProcessor.kt  裁切、渐变、透明度、顶部渐隐
│   └── modules/*.kt              每个功能一个模块
└── ui/screen/…                   管理界面（Material + Miuix）
```

## 6. 构建

```
cd ksu-source/manager
./gradlew assembleRelease
# 产物 app/build/outputs/apk/release/*.apk
```
需要：JDK 21、Android SDK（compileSdk 37）、NDK（libkernelsu/adbroot）。
GitHub Actions 工作流见仓库根 `.github/workflows/build.yml`。
# 注入机制（详细版）

## 1. 入口与分发

LSPosed 读取 `assets/xposed_init`，加载 `com.modify.vivo.hook.ModifyVivoHook`。
LSPosed 只注入用户在作用域里勾选的包；每个进程加载时回调一次。

```kotlin
override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
    if (lpparam.packageName == "com.modify.vivo") writeInjectionMarker()  // 供 App 判断“LSP 已注入”
    ModuleRegistry.installFor(lpparam.packageName, lpparam.processName, lpparam.classLoader)
}
```

`ModuleRegistry` 的流程：

1. `/data/bbkcore/modifyvivo/disable` 存在 → 直接返回（全局暂停）。
2. 过滤 `scopes` 命中的模块（`"*"` 表示所有包）。
3. 若有模块声明 `needsMonitors = true`，安装一次通用监视器。
4. 逐模块注册资源名并调用 `install()`，全部包在 `runCatching` 里。

## 2. 通用监视器（Monitors）

| 目标 | 方法 | 时机 | 用途 |
|---|---|---|---|
| Activity | onCreate(Bundle) / onResume | after | 窗口背景、全量扫描 |
| View | onAttachedToWindow | after | 新控件补替换、采集 |
| TextView | setText(CharSequence) | before | 改写参数 |
| TextView | setText(CharSequence, BufferType) | before | 兼容另一种重载 |
| TextView | setText(int) | after | 资源文本替换 |
| TextView | setHint(CharSequence) | before | 搜索框提示 |
| ImageView | setImageResource(int) | after | 图标替换 |
| ImageView | setImageDrawable(Drawable) | after | 按控件 id 替换 |
| View | setBackgroundResource(int) | after | 卡片/面板背景 |

所有回调都经过 `Guard.protect { }`：ThreadLocal 深度 > 2 直接跳过，
异常统一 `ModLog.e`，绝不让目标进程崩。

## 3. 替换算法

### 3.1 文本
```
idName = getResourceEntryName(tv.id)
modules = 精确匹配(idName) + 包含匹配(键是 idName 子串)
1) 直接覆盖文件 <idName>.txt 存在且非空 → 用它
2) 模块 texts.txt 里 原文==>新文 命中 → 用它
3) 关于本机：id 含 summary → 在同容器找 title，用 title 查 rows.txt
4) 都不命中 → 不改（返回 null）
```

### 3.2 图片
```
name = getResourceName(resId) 或控件 id
module = 精确/包含匹配
target = icons.txt[name] ?: 资源名末段
file = 模块目录/name(.png|.webp|.jpg)
bitmap = 解码（带 mtime 缓存，过滤 1x1 占位图）
iv.setImageDrawable(BitmapDrawable(res, bmp)); iv.imageTintList = null
```

### 3.3 透明度
`alpha_map.txt`：`资源名==>0-255`，命中后 `view.alpha = v/255f`。

### 3.4 窗口背景
```
packageName → 选模块：
  fingerprint 类窗口 / 含 fingerprint 的包 → fingerprint/bg.png
  com.android.phone / dialer → dialpad/bg.png
  含 game 的包 → game_sidebar/bg.png
  其余 → background/bg.png
排除：android、com.modify.vivo、launcher*、*pay*、com.android.systemui
Drawable: BitmapDrawable + Gravity.FILL；窗口 alpha 用 window_alpha.txt（默认 255）
同时在 onResume 与 decorView.post 各设置一次，避免被内容覆盖
```

## 4. 特殊功能

### 4.1 强制截屏（noshot）
- 开关文件 `/data/bbkcore/modifyvivo/noshot`
- App 层：`Window.setFlags/addFlags/setAttributes`、`WindowManagerImpl.addView`、
  `SurfaceView.setSecure` 清 `0x2000`；`Window.isSecure` 返回 false
- system_server 层：`WindowState.isSecureLocked/isSecure/isSecureVisible`、
  `DisplayContent.isSecure` 返回 false；`getAttrs` 清标志
- 自身进程（com.modify.vivo）不安装，避免影响自己的窗口

### 4.2 品牌与型号
- 隐藏 VIVO/iQOO：`resetprop -n ro.vivo.product.series vivo|IQOO` + `persist.vivo.product.series`
  + `/data/adb/service.d/zz_iqoo_hide.sh`（开机保持）；关闭时删除脚本
- 型号大字：`ro.vivo.market.name`（关于本机顶部显示的是它）+ `ro.product.model`
- 首次修改把原值存 `files/orig_market_name.txt`；恢复默认回写；没有记录时回退 V2505A / iQOO 15
- 使用 `/data/adb/ksu/bin/resetprop`（PATH 里没有 resetprop）

### 4.3 系统升级伪装
- 仅 `com.bbk.updater` 进程
- 文本匹配 `\d+\.\d+\.\d+.*` → `999.99`
- 控件 id 含 red/dot/badge/new_tip → GONE
- 不做任何真实升级动作

## 5. 还原策略

| 类型 | 还原方式 |
|---|---|
| 文本/图片映射 | 删除对应 txt/png |
| 关于本机 | 删除 rows/labels/device_name.txt + 恢复属性 |
| 品牌 | 属性写回 IQOO + 删开机脚本 |
| 全局 | 删除 `disable`；或开关「暂停全部注入」 |
| 原值 | `Originals`（WeakHashMap）保存原背景/Drawable |

## 6. 日志与排错

统一 tag：`ModifyVIVO-Mod`
- `xxx -> pkg 已启用`：模块安装成功
- `noshot: app hooks installed` / `system hooks installed`
- `hook failed: …`：某条 Hook 失败，已被隔离

排查顺序：LSPosed 作用域是否勾选 → 目标应用是否重启 → 配置目录权限 →
采集日志里资源名是否命中。
# 配置格式与 UI 约定（详细版）

## 1. 配置根目录

`/data/bbkcore/modifyvivo/`（权限 777，目标进程可读；`/data/adb` 是 700，目标进程读不到，所以不用）

```
modifyvivo/
├── disable                 全局暂停（存在即暂停）
├── noshot                  强制截屏开关
├── update_fake/on          系统升级伪装开关
├── background/  bg_effect/  account/  menu_text/  status_text/
├── device_info/ system_card/ click_alpha/ super_card/
├── fingerprint/ dialpad/ game_sidebar/
└── _probe/on + _probe.log   采集开关与日志
```

## 2. 每个模块目录里的文件

| 文件 | 格式 | 说明 |
|---|---|---|
| `bg.png` | PNG | 窗口背景 |
| `src.png` | PNG | 原图（预览、重新生成用） |
| `avatar.png` | PNG 512×512 | 圆裁头像 |
| `card_a.png` / `card_b.png` | PNG | 关于本机顶部图 / 升级页大卡片 |
| `card_N.png` | PNG 1152×1864 | 超级卡包各卡 |
| `keypad.png` / `bottom.png` | PNG | 拨号键区 / 底部 |
| `left.png` / `right.png` | PNG | 游戏侧边栏左右 |
| `texts.txt` | `原文==>新文` 每行一条 | 文本替换表 |
| `<资源名>.txt` | 纯文本 | 该控件无条件替换内容 |
| `icons.txt` | `资源名==>文件名` | 图片替换表 |
| `alpha_map.txt` | `资源名==>0-255` | 控件透明度 |
| `alpha.txt` | 0–100 | 图片效果用（不是窗口透明度） |
| `window_alpha.txt` | 0–255 | 窗口背景透明度 |
| `text_alpha.txt` | 0–100 | 文字透明度 |
| `labels.txt` / `rows.txt` | `字段==>内容` | 关于本机小字/大字 |
| `device_name.txt` | 纯文本 | 设备名称 |
| `hide_logo.on` | 存在即开 | 品牌属性切换 |
| `scope.txt` | 每行一个包名 | 额外作用域 |

## 3. App 侧读写（ModConfigRepo）

- 写：先写应用 `cacheDir` 临时文件，`cp` 到目标目录，`chmod 644`，删除临时文件。
- 读：`/data/bbkcore` 是 777 但 App 受 SELinux 限制读不到文件内容，
  所以保存图片时同步在 `files/previews/<module>_<name>` 留一份给预览；
  读旧图时用 root `cat` 到缓存再 `chown` 给 App 解码。
- 应用后强停目标应用：
  - 设置相关：`com.android.settings`
  - 系统卡片：加 `com.bbk.updater`
  - 拨号：`com.android.contacts` + `com.android.phone`
  - 卡包/指纹：`com.android.systemui`
  - 游戏：`com.vivo.gamecube`
  - **从不强停桌面**（否则回不了主屏）

## 4. 图片处理（ImageProcessor）

```
process(src, outW, outH, offset, mode, alphaPct)
  1) 按 outW/outH 比例中心裁切（offset 控制上下）
  2) 缩放到 outW×outH
  3) 效果：
     MODE_NONE          原图
     MODE_GRADIENT      顶部 26% 纯白，26%~62% 渐隐
     MODE_GRADIENT_DARK 同上，纯黑
     MODE_ALPHA         整体盖白，alphaPct 0–100
applyTopFade(bitmap, strength)  顶部渐隐（系统卡片 A 的“蔓延”）
```

## 5. UI 约定

- 模块页：一行一个条目（Miuix 用 Card 分组、Material 用 SegmentedColumn）。
- 二级页：顶部大标题 + 返回；所有页面都有「应用 / 恢复默认」。
- 两种风格各自实现，共用 ModKit 里的行组件（modSwitchRow / modSliderRow /
  modActionRow / modTextFieldRow / modPreview / modApplyBar）。
- 预览：没有图片时完全不占位置；有图时按真实比例裁切预览。
- 深色模式：弹窗显式套中性配色，避免 Miuix 主题下出现紫色 Material 默认色。
# 资源名采集与定位（详细版）

## 1. 为什么需要采集

不同 ROM 的资源名不同。橘子7 的源码只有零散几个 id，不能直接照抄。
必须从设备上采集真实资源名，再写成映射表。

## 2. 采集开关

```bash
mkdir -p /data/bbkcore/modifyvivo/_probe
touch /data/bbkcore/modifyvivo/_probe/on
# 关闭
rm -rf /data/bbkcore/modifyvivo/_probe
```

采集只在“已注入且已勾选作用域”的进程里工作。

## 3. 日志格式

`/data/bbkcore/modifyvivo/_probe.log`

```
TEXT|包名|类名|资源名|文本
ICON|包名|类名|资源名
VIEW|包名|类名|资源名
ACT |包名|Activity类名
```

去重后写入，重复行只记一次。

## 4. 已采集到的本机资源名

### 设置（com.android.settings）
| 用途 | 资源名 |
|---|---|
| 首页大标题 | `originui_vtoolbar_normal_title_rom14_0`、`originui_vtoolbar_edit_center_title_rom14_0` |
| 行标题 | `title` |
| 行说明 | `summary`、`description`、`subtitle` |
| 账号标题 / 副标题 | `account_title`、`summary_ex` |
| 行图标 | `android:id/icon` |
| 右侧箭头 | `arrow`、`dropDownMenu`、`family_arrow` |
| 搜索框 | `vigour_search_edit` |

### 关于手机（OriginDeviceSettingsActivity）
| 用途 | 资源名 |
|---|---|
| 顶部图 | `origin_logo_image`、`origin_logo_image_bg` |
| 产品图 | `product_model_img` |
| 版本图 | `iv_origin_version`、`iv_origin_android_version` |

### 拨号（com.android.contacts）
| 用途 | 资源名 |
|---|---|
| 底部背景 | `com.android.contacts:id/image_bottom` |
| 拨号盘按钮 | `dialpadOpenButton` |
| 文本 | `text_1`、`text_2`、`line1`、`label` |

### SystemUI
| 用途 | 资源名 |
|---|---|
| 状态栏时钟 | `clock`、`header_clock`、`fake_bar_clock` |

## 5. 定位优先级

1. 资源名精确匹配
2. 资源名包含匹配（如 `origin_logo`）
3. 类名 / 容器结构（同一行里找 title 与 summary 兄弟）
4. 文字只用于行语义判断（如“设备名称”这一行）

## 6. 采集流程建议

1. 开采集 → 强停目标应用 → 打开页面 → 操作到目标界面
2. 读日志，按包名分组，筛 `ICON|` 与 `TEXT|`
3. 把结果写进对应模块的 `icons.txt` / `title.txt` / `texts.txt`
4. 关采集，重启目标应用验证

## 7. 当前缺口

- `com.bbk.updater`：版本号文本 id、红点 id
- 指纹弹窗：窗口类名或背景 ImageView id
- 超级卡包：卡片 ImageView id
- 设置键区背景：拨号盘容器 id（无独立 id 的可能性大）
# 已知问题与还原说明（详细版）

## 1. 待修复

| # | 问题 | 现状 | 计划 |
|---|---|---|---|
| 1 | 背景连续点应用会乱/闪 | 已把窗口透明度与图片效果分离，默认不透明 | 加“应用中”节流，避免重复重启 |
| 2 | 只有设置被换背景 | 背景模块已改通配并排除桌面/支付/自身/SystemUI | 需要目标应用重启才生效 |
| 3 | 关于本机型号显示 iPhone | 属性被旧版本改坏，已恢复 V2505A / iQOO 15 | 恢复默认加兜底（已做） |
| 4 | 系统升级 999.99 / 红点无效 | 缺 updater 资源名，目前靠正则 | 采集后按资源名精确替换 |
| 5 | 卡片 A 顶部泛白 | 蔓延默认值改为 0，不再默认加白 | 需要重新选图；模糊蔓延未实现 |
| 6 | 指纹 / 卡包无法注入 | 缺资源名 | 采集后补映射 |

## 2. 还原手册

### 恢复单个功能
- 文字：清空该模块 `texts.txt`
- 图片：删 `bg.png` / `card_*.png` / `avatar.png`
- 关于本机：删 `rows.txt`、`labels.txt`、`device_name.txt`，并执行
  `resetprop -n ro.product.model V2505A`、`resetprop -n ro.vivo.market.name "iQOO 15"`
- 品牌：执行 `resetprop -n ro.vivo.product.series IQOO` 并删除
  `/data/adb/service.d/zz_iqoo_hide.sh`

### 恢复全部
删除 `/data/bbkcore/modifyvivo/` 整个目录，或在设置里打开「暂停全部注入」。

### 卸载
卸载 APK → LSPosed 中移除模块 → 删除 `/data/bbkcore/modifyvivo/`。

## 3. 调试入口

- 日志：`adb logcat -s ModifyVIVO-Mod`
- 采集：`/data/bbkcore/modifyvivo/_probe.log`
- 全局暂停：`/data/bbkcore/modifyvivo/disable`
- 强制截屏开关：`/data/bbkcore/modifyvivo/noshot`

## 4. 安全边界

- 不写 /system、/vendor、/product、boot
- 不改 SELinux、不刷机
- 所有属性修改都记录原值并可回滚
- 升级伪装不会触发真实升级
# 审计修正记录与补充（v86）

> 来源：外部 AI 对源码的审计补丁（/Download/ModifyVIVO-patch），已全部合并进 v86。

## 一、这次合并的修正

### 1. 指纹模块
- 作用域：com.android.systemui、com.vivo.fingerprintui、com.vivo.fingerprintservice
- 注册 id：原本只有 finger/fp，新增真实卡片 id `vivo_global_auth_container`

### 2. 超级卡包模块
- 作用域：原 `com.vivo.supercard`（不存在）→ `com.vivo.upslide`、`com.vivo.card`、systemui、launcher
- 注册 id：新增 `screenShotBgView`（面板背景）、`bg_paycard*`、`bg_camera_card*`

### 3. 窗口背景规则（Engine.WindowBg）
- 不再整体排除 com.android.systemui，只放行生物识别窗口
  （类名含 finger/biometric/keyguard/auth/confirmdevice/verify）
- 桌面本体仍排除；com.vivo.upslide 不再被 launcher 规则误伤
- 模块选择新增 upslide/card → super_card

### 4. 背景资源匹配
replaceBackground 先取控件 id 名，再退回资源名。
vivo_global_auth_container、screenShotBgView 这类是 id，之前永远不命中。

### 5. 作用域
- arrays.xml 补齐 fingerprintui / fingerprintservice / vivo.dialer / android.dialer
- 已直接写入 LSPosed 数据库：63 个推荐包（当前 scope 表 65 项）
- 注意：lspd 有作用域缓存，改完要重启（软重启）才生效

### 6. 运行时配置
补丁里的 scope.txt、icons.txt、window_alpha.txt、update_fake/on
已放入 /data/bbkcore/modifyvivo/ 作为初始值。

## 二、审计提到、之前没考虑到的点

1. Guard 深度上限（2）：嵌套替换会被跳过，复杂页面可能漏替换。
2. Originals 不持久化：进程重启即丢，还原靠删配置 + 属性写回。
3. 普通应用只装背景模块：文字/图标模块作用域仅设置等，避免误伤第三方。
4. 多进程插件：com.vivo.systemuiplugin 在作用域里，但指纹/卡包模块没把它列进作用域。
5. LSP 检测误判：没勾 com.modify.vivo 自身时，App 内显示“未注入”，不代表其他应用没注入。
6. 配置目录：只认 /data/bbkcore/modifyvivo；/data/adb 是 700，目标进程读不到。
7. 纯 Compose / Flutter / WebView 应用：没有 TextView/ImageView，只能换窗口背景。
8. 加固/热修复应用：类加载器变化，Hook 可能不生效。

## 三、验证步骤（v86）

1. 软重启手机（让 LSPosed 重新加载作用域）
2. 打开指纹支付弹窗 → 看卡片背景
3. 划出超级卡包 → 看面板背景
4. 打开微信/抖音（background/scope.txt 已列）→ 看窗口背景
5. logcat -s ModifyVIVO-Mod 看模块加载
6. 开采集后看 /data/bbkcore/modifyvivo/_probe.log 的真实 id

## 四、仍未解决

- 系统升级 999.99 / 红点：缺 updater 资源名，仍是正则兜底
- 卡片 A 模糊蔓延：未实现模糊，仅顶部渐隐（默认关闭）
- 指纹/卡包 id 是审计推测值，需采集验证
- 背景连续点“应用”可能重复重启，可先用全局暂停开关应急

## 五、版本记录

| 版本 | 内容 |
|---|---|
| v83 | 59 项作用域、厂商设置入口、背景闪烁修复、状态小字模块 |
| v84 | 全局暂停、背景通配+排除、蔓延默认 0、AOSP 设置入口 |
| v85 | 详细文档、源码注释、可构建快照 |
| v86 | 合并审计补丁：指纹/卡包作用域与 id、窗口背景规则、id 匹配、作用域写库 |
# 一、源码结构总览

## 1. 仓库根

```
ModifyVIVO/
├── ksu-source/
│   ├── manager/           安卓 App（唯一构建产物）
│   └── uapi/              JNI 头文件
├── .github/workflows/build.yml   CI：编译 + 签名 + 发 Release
├── docs/                  文档（injection 简要 / full 详细）
└── 说明类 md（BUILD、MODIFICATIONS 等历史文档）
```

## 2. manager 工程

```
manager/
├── settings.gradle.kts       只 include(":app")
├── build.gradle.kts          版本号、SDK、Java 版本
├── gradle.properties、gradlew、gradle/wrapper
├── app/
│   ├── build.gradle.kts      compileSdk 37、NDK、compose、R8、protobuf、aidl
│   ├── proguard-rules.pro    保留 hook 入口与 Xposed 接口
│   ├── libs/xposed-api.jar   编译期 Xposed API 桩（不打进 APK）
│   └── src/main/
│       ├── AndroidManifest.xml   xposed_init、xposedmodule、xposedscope
│       ├── assets/xposed_init    模块入口类名
│       ├── aidl/com/modify/vivo/IKsuInterface.aidl
│       ├── cpp/                  jni.cc、ksu.cc、CMakeLists、uapi 软链
│       ├── proto/update_metadata.proto
│       └── java/com/modify/vivo/  ← 主代码
│           ├── hook/              LSPosed 入口
│           ├── mod/               注入引擎与功能模块
│           ├── ui/                管理界面
│           ├── data/              数据层（模块、仓库、脚本）
│           ├── profile/           应用配置
│           └── magica/            晚期加载服务
```

## 3. mod/（注入核心）

```
mod/
├── ModCore.kt         日志、文件定位、位图缓存
├── ModuleBase.kt      FeatureModule 接口 + ModuleRegistry 分发
├── engine/
│   ├── Engine.kt      监视器、文本/图片/透明度/窗口背景、设备名、采集
│   ├── ExtraHooks.kt  补 setBackground/setBackgroundDrawable/setImageResource、账号头像、卡片修正
│   ├── RedDotHooks.kt 设置/升级页红点、desc 计数
│   ├── RuntimeBootstrap.kt  目标进程首次注入时创建配置目录
│   └── UpdateFakeState.kt   版本号与红点原值记录/恢复
└── modules/           每个功能一个 object（见 02 文档）
```

## 4. ui/（管理界面）

```
ui/
├── MainActivity.kt        导航容器、底部 4 个 tab、主题与 pager
├── navigation3/           Route 定义、Navigator、IntentDispatcher
├── screen/
│   ├── home/              主页：状态卡、信息卡、支持链接
│   ├── module/            模块列表、各功能配置页、背景覆盖应用页
│   ├── more/              更多页（设置入口 + 待完成）
│   ├── settings/          设置页（含强制截屏、升级伪装、暂停注入）
│   ├── superuser/         超级用户
│   ├── module…/ 等        其他内置页面
├── component/             通用组件（底部栏、对话框、SegmentedList、miuix 组件）
└── theme/                 两套主题（Miuix / Material）
```

## 5. 关键类职责

| 类 | 职责 |
|---|---|
| `ModifyVivoHook` | 入口：写自身注入标记；把进程交给 ModuleRegistry |
| `ModuleRegistry` | 全局暂停判断、作用域匹配、监视器安装、逐模块注册 |
| `Engine` | 五类监视器、替换算法、窗口背景、设备名、采集、强制截屏 |
| `ExtraHooks` | 背景/头像/卡片补充 Hook |
| `RedDotHooks` | 红点与 contentDescription 计数处理 |
| `UpdateFakeState` | 版本文本与红点原值记录，关闭开关自动恢复 |
| `ModConfigRepo` | App 侧读写配置、强停应用、属性修改、开关文件 |
| `ImageProcessor` | 裁切、渐变、透明度、顶部渐隐 |
| `ModuleConfigScreen` | 按 moduleId 分发到具体配置页 |
| `ModKit` | 配置页通用组件（行、滑条、开关、预览、应用栏） |
# 二、每个功能的实现逻辑

> 统一模型：App 写配置 → 目标进程启动时读配置 → Hook 匹配控件 → 替换 → 可还原。

## 1. background（背景自定义）

- 作用域：`*`，排除 `android`、`com.modify.vivo`、含 `pay`、`launcher`（launcher 内的 panel/card/upslide 窗口除外）、非生物识别的 systemui
- 白名单：`background/allow.txt` 存在时只对列出的包生效（App 里「背景覆盖应用」页勾选系统应用）
- 素材：`background/bg.png`（或 light/dark.png）
- Hook：`Activity.onCreate/onResume` → `Window.setBackgroundDrawable` + `decorView.post` 再设一次；`ExtraHooks` 补 `View.setBackground`
- 透明度：窗口用 `window_alpha.txt`（0–255），与图片效果里的 `alpha.txt` 分离
- 覆盖范围开关：设置首页/二三级/升级页/电话/短信/联系人/更多系统应用（目前只写配置文件，由 allow.txt + 模块作用域共同决定生效范围）

## 2. bg_effect（背景图与效果）

- 作用域：settings；窗口背景同上
- 效果由 App 生成成品 `bg.png`：中心裁切到屏幕比例 → 原图/顶部渐变/整体透明/深色渐变
- `vertical offset` 控制裁切位置；`ImageProcessor.applyTopFade` 用于蔓延

## 3. account（账号区文字与头像）

- 作用域：settings
- 文本：`account_title`、`summary_ex`，两种方式
  - 直接覆盖：`account/account_title.txt`、`account/summary_ex.txt`（整段替换）
  - 映射表：`account/texts.txt`（原文==>新文）
- 头像：`account/avatar.png`，引擎按控件 id 含 avatar/portrait/head 或在账号区（ExtraHooks.inAccountArea）替换

## 4. menu_text（基础一级菜单文字）

- 作用域：settings
- 控件：`title`、`summary`、`subtitle`、`search`
- 配置：`menu_text/texts.txt`（原文==>新文）；标题/搜索框可单独映射
- UI 交互：已有的一级条目点开只显示原文（只读）+ “改成”；「添加一条」才需要手输原文

## 5. status_text（修改右侧小字）

- 作用域：settings
- 控件：subtitle/summary/description/state/status
- 配置：`status_text/texts.txt`
- UI 提供常用预设（已开启/已关闭/已连接/未连接/已配对…）一键改成同一个值

## 6. device_info（关于本机）

- 作用域：settings
- 顶部：型号名称 → 属性 `ro.vivo.market.name` + `ro.product.model`（resetprop，记录原值可还原）
- 行：`labels.txt`（原文==>新小字，作用于 title）、`rows.txt`（字段==>新大字，作用于同行的 summary）
- 行匹配：先按 title 文本查 rows；若 title 已被改名，再用 labels 反查原始字段名
- 设备名称：`device_name.txt`；特殊处理“设备名称”这一行（找同行 summary）
- 隐藏 VIVO/iQOO：只改 `ro.vivo.product.series`（vivo/IQOO）+ `persist.*` + 开机脚本，不隐藏图片

## 7. system_card（系统卡片）

- 作用域：settings、updater
- 图片：`card_a.png`（1440×810 裁切）、`card_b.png`（1242×780）
- 命中：`icons.txt` 资源名映射；注册 `banner/img_card/upd_card/origin_logo/product_model/iv_origin`
- 蔓延：保存 A 图时按浓度做顶部渐隐（默认 0）

## 8. click_alpha（点击框透明度）

- 作用域：settings；注册 `section_view/section_header/click/card`
- 配置：`alpha_map.txt`（资源名==>0–255）
- 引擎在 attach/背景设置后设 `view.alpha`

## 9. super_card（超级卡包）

- 作用域：`com.vivo.card`、`com.vivo.upslide`、systemui、launcher
- 真实 id（抓树得到）：`cardBgView`、`backgroundView`、`cardPanel`、`cardPageContainer`
- 素材：`super_card/bg.png`；`applyCardPanel` 命中面板层设背景
- 打开方式：桌面右下角向左滑

## 10. fingerprint（指纹弹窗）

- 作用域：systemui、fingerprintui、fingerprintservice
- 卡片 id：`vivo_global_auth_container`
- 背景：`fingerprint/bg.png`（1:1 裁切）
- 圆角：`fingerprint/radius.txt` 0–3 档 → clipToOutline / GradientDrawable.cornerRadius

## 11. dialpad（电话拨号）

- 作用域：contacts、phone、dialer
- 底部：`image_bottom` → `bottom.png`
- 数字键：无 id Button（文本 1–9/*/0/#）→ `key_<字符>.png` 或 `key.png`
- 圆角：`dialpad/radius.txt` → RoundedBitmapDrawable
- 透明度：`alpha.txt`（作用于键位图预览）

## 12. game_sidebar（游戏侧边栏）

- 作用域：gamecube、gamespace
- 左右背景：`left.png`、`right.png`（6:10 裁切），各自 `left_alpha/right_alpha`

## 13. update_fake（系统升级伪装）

- 作用域：updater
- 开关：`update_fake/on`
- 文本：匹配 `\d+\.\d+\.\d+` 的版本号 → `9999`
- 红点：`UpdateFakeState` 记录原 visibility 后隐藏（id 含 red/dot/badge/new_tip 或小圆点）
- 关闭开关会恢复原文本与可见性；不会触发真实升级

## 14. noshot（强制截屏）

- 开关：`noshot`
- App 层：Window.setFlags/addFlags/setAttributes、WindowManagerImpl.addView、SurfaceView.setSecure、Window.isSecure
- system_server：WindowState.isSecureLocked/isSecure/isSecureVisible、DisplayContent.isSecure、getAttrs
- 自身进程不安装，避免影响自己窗口

## 15. 通用监视器（所有模块共用）

Activity(onCreate/onResume)、View.onAttachedToWindow、TextView.setText(三种)、setHint、
ImageView.setImageResource/setImageDrawable、View.setBackground/Resource/Drawable。

每条回调都过 Guard（ThreadLocal 深度、异常隔离）。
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
# 四、UI 与配置

## 1. 导航

- 底部四个 tab：主页 / 模块 / 更多 / 设置
- 主页：Root + LSP 检测状态卡（有图才显示大勾）
- 模块：竖排功能入口，一行一条
- 更多：设置入口 + 待完成功能（一行一组）
- 设置：外观、界面风格、强制截屏、系统升级伪装、暂停全部注入、打开原生设置

## 2. 二级页面

- 背景自定义：选择/更换/清除背景、图片效果、纵向位置、整体透明度、点击框透明度、背景覆盖应用、覆盖范围开关
- 背景覆盖应用：系统应用列表 + 开关，保存写 `background/allow.txt`
- 账号区：头像圆形预览、标题/副标题、清除
- 基础一级菜单文字：顶部标题、五组基础菜单（点开只填替换值）、底部搜索提示、文字透明度、添加条目
- 修改右侧小字：常用状态预设 + 自定义条目
- 关于本机：型号名称（顶部大字）、隐藏标识、各字段左侧大字/右侧小字
- 系统卡片：卡片 A/B 选图 + 蔓延浓度
- 超级卡包：支付卡/相机包选图 + 应用全部
- 指纹弹窗：选图 + 圆角四档
- 电话拨号：键区/底部选图、透明度、圆角
- 游戏侧边栏：左右选图 + 透明度 + 删除

## 3. 组件约定（ModKit）

| 组件 | 用途 |
|---|---|
| modHeader / modNote | 分组标题 / 说明 |
| modSwitchRow | 开关行（Miuix SwitchPreference / Material Switch） |
| modSliderRow | 滑条（Miuix SliderPreference / Material Slider） |
| modActionRow | 可点击行（右箭头） |
| modTextFieldRow | 输入行（Miuix TextField / Material OutlinedTextField） |
| modPreview / modAvatarPreview | 按真实比例预览 / 圆形头像预览，无图不占位 |
| modApplyBar | 应用/恢复（按钮统一 48dp 高，应用后强停目标应用） |
| modChoiceRow | 多选一 |

## 4. 配置读写（ModConfigRepo）

- 写：cacheDir 临时文件 → root `cp` → `chmod 644`
- 读：优先私有预览副本；否则 root `cat` 到缓存 + `chown` 再解码
- 应用后强停：设置 / 电话+联系人 / SystemUI / 游戏 / 升级器，**绝不动桌面**

## 5. 图片处理（ImageProcessor）

- 中心裁切到目标比例（offset 控制上下）
- MODE_NONE / GRADIENT / GRADIENT_DARK / ALPHA
- applyTopFade 顶部渐隐
- 保存类型：背景用屏幕比例；卡片用固定比例；头像 1:1 圆裁

## 6. 深色模式

- 弹窗显式使用中性 darkColorScheme（避免默认紫色）
- Miuix 下没有 MaterialTheme，单独包一层配色

## 7. 还原入口

- 每页「恢复默认」删除对应配置文件
- 设置「暂停全部注入」写 `disable`
- 关于本机恢复会回写属性
# 五、构建、发布与限制

## 1. 构建

```
cd ksu-source/manager
./gradlew assembleRelease
```
依赖：JDK 21、SDK compileSdk 37 / buildTools 36.0.0、NDK（libkernelsu/adbroot）。
签名：`sign.properties` 或 `-PKEYSTORE_FILE/-PKEYSTORE_PASSWORD/-PKEY_ALIAS/-PKEY_PASSWORD`。

## 2. CI

`.github/workflows/build.yml`：
checkout → JDK 21 → Android SDK licenses → 生成 sign.properties（secrets）→ assembleRelease → 上传 APK → 创建 Release。

## 3. 安装

- 与官方 KernelSU 签名不同，需要先卸载官方管理器
- LSPosed 中启用模块，勾选作用域（设置/SystemUI/电话/联系人/升级器/卡包/桌面…）
- 改完作用域需要**软重启**，lspd 才会重新加载

## 4. 已知限制

| 项 | 说明 |
|---|---|
| AOSP 原生设置 | 现代 AOSP Settings 无法作为普通 APK 安装，GitHub 上只有 4.x 复刻 |
| 红点 | 无 id，需要采集后按结构定位 |
| 卡包卡片 | 面板层已支持，单卡底图需按 cardPageContainer 子项继续适配 |
| 纯 Compose/Flutter/WebView 应用 | 只能换背景，改不了文字图标 |
| 加固应用 | 类加载器变化，Hook 可能失效 |
| 全量背景 | 通配会有开销，建议用 allow.txt 白名单 |
| Guard 深度 2 | 嵌套替换可能被跳过 |
| Originals | 进程内有效，重启即丢，还原靠删配置/回写属性 |

## 5. 版本记录

| 版本 | 内容 |
|---|---|
| v83–v85 | 作用域、厂商设置入口、背景闪烁、状态小字、文档与源码快照 |
| v86 | 审计补丁：指纹/卡包作用域与 id、窗口背景规则、id 匹配 |
| v89 | 合并 work.zip：ExtraHooks/RedDotHooks/RuntimeBootstrap/UpdateFakeState |
| v91 | 菜单原文只读、按钮 48dp、背景覆盖应用白名单、设置启动器 |
| v92 | 拨号键按文本替换、白名单默认不勾选 |
| v93 | 卡包真实 id、指纹圆角、拨号键 |
| v94 | 圆角写文件、键位圆角 |

## 6. 调试

- 日志：`logcat -s ModifyVIVO-Mod`
- 采集：`/data/bbkcore/modifyvivo/_probe.log`
- 暂停：`/data/bbkcore/modifyvivo/disable`
- 强停：`am force-stop <pkg>`
