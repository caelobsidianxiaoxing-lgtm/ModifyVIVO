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
# ModifyVIVO 修复清单（基于 v94 源码）

原目录 /storage/emulated/0/Download/ModifyVIVO 未改动。
工作副本：/storage/emulated/0/Download/ModifyVIVO-fix/

## 一、让“UI 有但没生效”的功能真正生效

| # | 模块 | 原问题 | 修法 |
|---|---|---|---|
| 1 | 电话拨号 | 只在 com.android.contacts 处理，实际在 com.android.phone | 新增 isDialpadPkg()，覆盖 phone/contacts/dialer |
| 2 | 电话拨号 | UI 存 keypad.png/bottom.png，代码只找 key_*.png | applyDialpadKey 按 id 区分 |
| 3 | 超级卡包 | 只在 com.vivo.card 处理，面板在 com.vivo.upslide | 新增 isCardPkg()，覆盖 upslide/card/cardstore |
| 4 | 超级卡包 | UI 存 card_0..N.png，代码没读 | 新增 applySuperCardItem + slotOf |
| 5 | 超级卡包 | UI 存 radius.txt，代码没读 | 卡片圆角按 radius.txt 应用 |
| 6 | 游戏侧边栏 | UI 只存 left/right.png，代码找 bg.png，完全无效 | 新增 applyGameSidebar |
| 7 | 背景自定义 | UI 存 alpha.txt(0-100)，代码读 window_alpha.txt(0-255) | buildDrawable 增加 alpha.txt 回退换算 |
| 8 | 背景自定义 | UI 存 click_alpha.txt，代码读 alpha_map.txt | 新增 applyClickAlpha，带 mtime 缓存 |
| 9 | 背景自定义 | 覆盖范围 7 开关写 App 私有 SP，目标进程读不到 | 改写 background/ranges.txt，Engine 加 rangeAllowed() |
| 10 | 关于本机 | UI 存 hide_logo.on，代码没读 | 新增 hideLogoEnabled() |
| 11 | 背景图与效果 | 模块存在但无入口 | ModulePlaceholder 增加入口 |
| 12 | 点击框透明度 | 模块存在但无入口 | 同上 |

## 二、修逻辑错误

| # | 问题 | 修法 |
|---|---|---|
| 13 | setImageDrawable 自触发循环 | 新增 REPLACING ThreadLocal |
| 14 | Guard 深度上限 2，嵌套替换被吞 | 上限改为 8 |
| 15 | title/summary 对所有页面生效 | 新增 isAboutPhone() 限制 |
| 16 | onView 里 ?: return 跳过采集 | 改为 if 分支 |
| 17 | installMonitors 先置位后安装 | 改为装完才置位 |
| 18 | Probe.enabled 用 lazy | 改为 mtime 缓存 getter |

## 三、修云端构建

| # | 问题 | 修法 |
|---|---|---|
| 19 | build.yml 工作目录 ksu-source/manager 错 | 改为 source/manager |
| 20 | 浅克隆导致 versionCode 恒 30001 | checkout 加 fetch-depth: 0 |
| 21 | sign.properties 明文密码未 gitignore | 追加 sign.properties、*.keystore、*.jks |

## 四、未改（保留原样）

- androidx.core 的 RoundedBitmapDrawableFactory 依赖：保留。
- WindowBg 的 decorView.setBackground 双重设置：保留作兜底。
- Originals 的 WeakHashMap：保留。
- 十项“待完成”功能：按要求不添加新功能。

## 五、需要确认

1. 拨号键区容器 id 是否为 keypad/dialpad 开头。
2. 卡包卡片容器类名是否含 Recycler/CardPage/Container。
3. 游戏侧边栏包名是否含 game。

---

## 六、第七轮：真实控件抓取与功能下线

### 1. 游戏侧边栏改为「待开发」
- 从 `ModuleRegistry` 移除 `GameSidebarModule`，不再注入。
- `GameSidebarPageContent` 改为 `ComingSoonPage`：发光四角星（`Icons.Filled.AutoAwesome`，Gemini 风格）+ 功能名 + 说明 + “待开发”标签。
- `Engine` 里移除 `applyGameSidebar` 调用（函数保留，未使用）。

### 2. 拨号真机结构（实测）
| 控件 | id |
|---|---|
| 键区容器 | `#dialpad_list`（GridView） |
| 键区外层 | `#dialpad_view` |
| 底部条 | `#dialpad_bottom_layout` / `#BottomRl` |
| 数字键 | 无 id 的 `LinearLayout`，子 `#text_1` 是字符 |
| 呼叫/删除 | `#dialButtonSim1/2`、`#deleteButton` |

修正：`applyDialpadKey` 不再只认 `Button`，改为识别 `ViewGroup + text_1`；`keypad.png` 设到 `dialpad_list`，`bottom.png` 设到 `dialpad_bottom_layout`。

### 3. 卡包真机 id（从 UpSlide.apk 资源解析）
| id | 用途 |
|---|---|
| `backImage` | 卡片背景图 |
| `single_card` | 单卡容器 |
| `card_top` / `card_middle` / `card_bottom` | 卡片分段 |
| `screenShotBgView` | 面板截屏底 |

修正：面板背景匹配 `screenshotbgview/cardbgview/cardpanel/backgroundview/backimage`；单卡用 `applySuperCardItem` 按槽位取 `card_N.png`。

### 4. 未验证部分
卡包面板是桌面右滑的悬浮窗，后台无法模拟手势划出，`single_card` 的实际层级与索引顺序需要用采集（`_probe/on`）确认一次。

---

## 七、系统升级：伪装「已是最新版本」

原做法是把版本卡片整块隐藏，结果顶部只剩一张图、看不到版本号。
现改为**伪装成已是最新**，从 updater 资源里取到官方文案与控件：

- `already_newest` → 显示，文案「当前系统已是最新版本」
- `card_up_title` → 同一句文案
- `card_version` → `99999`
- `card_subtitle`（包大小）→ 清空
- `download_controller_view` / `progress_button` / `vbutton_title` → 隐藏
- `checking_layout` / `checking_progressbar` / `checking_hint` / `check_new_update` → 隐藏
- 更新日志 WebView → 隐藏
- 带「更新版本 / 升级包大小 / 检测到」描述的无 id 卡片 → 隐藏

红点：首页「系统管理与升级」、二级「系统升级」的 `,N` 计数清零，
行内 ≤20dp 的圆点递归隐藏（3 层）。

实测当前设备：首页 `desc="系统管理与升级"`、二级 `desc="系统升级"`，**本来就没有红点**。

---

## 八、按反馈重做（第八轮）

### 1. 系统升级：改为“禁止联网”，界面恢复原样
- 移除全部版本号伪装（9999/99999）与「已是最新」文案改写。
- 设置页开关改名「禁止系统升级联网」：
  - `iptables -I OUTPUT -m owner --uid-owner <updater_uid> -j DROP`
  - 规则写入 `/data/adb/service.d/zz_block_updater.sh`，重启自动恢复
  - 关闭时删除规则与脚本
- `RedDotHooks` 只保留红点兜底（清 desc 计数 + 隐藏小圆点），不再动文案。

### 2. 关于本机顶部图片：底部颜色蔓延
- `ImageProcessor.applyBottomSpread(bitmap, strength)`：取图片最后一行的平均色，
  从 strength% 高度向下渐变到该色，消除硬边。
- `saveCroppedImage` 新增 `spreadPercent` 参数，卡片 A/B 保存时用 35%。

### 3. 修 logo 隐藏误伤顶部图片
- 原来 `id.contains("origin") || id.contains("logo")` 会把 `iv_origin`（顶部图片）
  一起隐藏。
- 改为白名单 `BRAND_LOGO_IDS`：`origin_logo`、`vivo_logo`、`iqoo_logo`、
  `brand_logo`、`logo_view`、`logo_iv`，其余一律不动。

### 4. 超级卡包：只处理支付卡与相机卡
- 去掉按父容器索引取 `card_N.png` 的槽位逻辑（记忆卡只在卡包界面显示，会乱换）。
- 面板背景：`backImage` / `screenShotBgView` / `cardBgView` / `cardPanel`
  / `backgroundView` → `bg.png`
- 支付卡：id 含 `paycard` → `bg_paycard.png`
- 相机卡：id 含 `camera_card` / `cameracard` → `bg_camera_card.png`
- `replaceBackground` 改为**优先用资源名**，`bg_paycard00` 会去掉编号找 `bg_paycard`。

### 5. 删掉两个重复入口
- 移除模块列表里的「背景图与效果」与「点击框透明度」。
- 点击框透明度本来就已合并在「背景自定义」页里（一级 / 二三级两个滑块）。

### 6. 拨号：完整覆盖 + 圆角
- `keypad.png` 同时铺 `#dialpad_view`（外层）与 `#dialpad_list`（GridView），
  解决上方留白。
- `bottom.png` 同时铺 `#dialpad_bottom_layout`、`#BottomRl`、`#dialpad_bottom_space`。
- 新增 `setBackgroundRounded`：`radius.txt` 对键区、底部、单键全部生效
  （`RoundedBitmapDrawableFactory`）。

### 7. 保留
- 「点击框透明度」功能仍在背景自定义页，读写 `background/click_alpha.txt`。

---

## 九、背景覆盖范围扩展 + UI 尺寸统一（第九轮）

### 1. 覆盖范围从 7 项扩到 8 项，按界面精确归类

| 键 | 界面 | 判定 |
|---|---|---|
| `settings_home` | 设置首页 | Settings 且非 SubSettings |
| `settings_sub` | 设置二级 / 三级 | SubSettings 或 Activity 名含 `$` |
| `updater` | 系统升级页 | `com.bbk.updater` |
| `dialer` | 拨号（含底部拨号栏） | contacts 里含 dialer/dialtacts/twelvekey，或 phone |
| `contacts` | 联系人全部界面 | contacts 其余界面 |
| `sms_list` | 短信列表 | mms 里 ConversationList |
| `sms_chat` | 短信会话（含底部输入栏） | mms 里 Compose/Conversation/MessageList |
| `more_apps` | 其他 | 兜底 |

- `rangeKeyOf(activity)` 统一归类，`rangeAllowed()` 只查一次列表。
- 短信真实包名 `com.android.mms`，入口 `com.android.mms/.ui.ConversationList`。
- 拨号真实入口 `com.android.contacts/com.android.dialer.BBKTwelveKeyDialer`。

### 2. 拨号/短信/联系人统一走窗口背景
`WindowBg.moduleFor()` 去掉 `phone/dialer → dialpad` 的分支，
这四个包全部走 `background/bg.png` 的窗口背景；
`dialpad` 模块只负责键区 `keypad.png` 和底部 `bottom.png`，两者不再抢同一个窗口。

### 3. 点击框透明度
仍在「背景自定义」页，读写 `background/click_alpha.txt`，
`applyClickAlpha` 按一级 / 二三级两行取值，带 mtime 缓存。

### 4. UI 尺寸统一
- 模块列表 10 个条目的 summary 全部缩到一行（原来 3 行、2 行混排，导致卡片高矮不一）。
- Miuix 卡片刻度统一：`Card(Modifier.fillMaxWidth().heightIn(min = 76.dp))`。
- 游戏侧边栏文案改为「待开发」。

---

## 十、推荐作用域 + 代码复查（第十轮）

### 1. 推荐作用域已打进项目
- 新增 `manager/app/src/main/assets/xposed/scope.list`（LSPosed 标准位置，自动作为默认作用域）
- 新增 `推荐作用域.md`，逐条说明每个包管什么

### 2. 复查发现并修掉 3 个重入问题

**a. Engine 设背景会触发 ExtraHooks 的 setBackground**
Engine 的 `setBackground` / `setBackgroundRounded` 直接 `view.background = ...`，
会再次进入 `ExtraHooks.hookBackground`，可能被二次替换成 `bg.png`。
→ 新增 `ExtraHooks.withoutHook { }`，Engine 两处设背景都包在里面。

**b. setText 自触发**
`onView` 里 `view.text = it` 会触发 `textCallback` → 再跑一次 `replaceText`。
→ 新增 `setTvText(tv, value)`：置位 `REPLACING` 后写入，
并在 `textCallback` 开头 `if (REPLACING.get()) return`。

**c. 内部写文本散落四处**
`applyDeviceName`、`replaceText` 里的 `findSummaryView(...).text = value`
各自直写。
→ 全部改为走 `setTvText`，共 5 处。

### 3. 复查确认无问题的部分
- `ModulePages.BackgroundPageContent` 的 `RANGE_KEYS` / `ranges` 作用域正确，
  `modApplyBar` 的 lambda 能捕获。
- `ModConfigRepo.setBlockUpdater` 的 `return@runCatching` 在 runCatching 内，编译安全。
- `ImageProcessor.applyBottomSpread` 依赖的 Color/Canvas/Paint/LinearGradient/Shader 均已 import。
- 未使用的私有函数（`isGamePkg`、`applyGameSidebar`、`slotOf`）只是 warning，不影响编译。

---

## 十一、真机抓控件后的重做（第十一轮）

### 抓到的真实结构（后台逐页点进去看的）

| 位置 | 资源名 | 说明 |
|---|---|---|
| 关于手机 · 卡片 A | `#vv_origin_ocean_card_view` | FrameLayout，卡片本体 |
| 关于手机 · logo | `#origin_logo_image` | desc="ORIGIN OS7" |
| 关于手机 · 型号 | `#product_model` | desc="iQOO 15" |
| 升级页 · 卡片 B | `#wallpaper_layout_parent` | RelativeLayout，desc="当前系统为OriginOS 7，15" |
| 升级页 · 机型 | `#product_market_name` | 显示 "15" |
| 拨号 · 键区 | `#dialpad_view` / `#dialpad_list` | View / GridView |
| 拨号 · 底部 | `#dialpad_bottom_layout` / `#BottomRl` / `#dialpad_bottom_space` | 三个平级节点 |
| 账号区 | `#account_category` | 头像 ImageView **没有 id** |

### 1. 卡片 A / B 按真实 id + 真实尺寸
- 卡片 A：`1440×810` → **`1242×1166`**（原来比例不对，图没填满，露出下面默认底图）
- 卡片 B：`1242×780` → **`1242×1860`**（升级页是竖向大卡，原来按横卡裁的）
- `SystemCardModule.iconIds` 加 `vv_origin_ocean_card_view`、`wallpaper_layout_parent`
- `ExtraHooks.cardAlias()` 把这两个 id 映射到 `card_a.png` / `card_b.png`
- 卡片专用素材**不再回退到 bg.png**，避免被整窗背景覆盖

### 2. 蔓延改为径向
- 新增 `ImageProcessor.applyRadialSpread(bitmap, strength)`：
  取四边一圈像素平均色，从中心向外径向渐变，边缘变成该色
- `saveCroppedImage` 的 `spreadPercent` 改为调用它
- 卡片页的「蔓延浓度」滑块直接传给裁切函数

### 3. 头像按容器找，不再依赖 id
原来 `id.contains("avatar")` 判断，但账号区头像 **没有 id**，所以永远不匹配。
改为：在 `#account_category` 容器内 + 尺寸 ≥44dp 就替换。

### 4. 拨号键区与底部自动裁成一块
- 新增 `ModConfigRepo.saveDialpadCombined()`：
  用户选一张图 → 裁 `1440×1170` → 上半 900px 存 `keypad.png`、下半 270px 存 `bottom.png`
- UI 删掉「默认使用裁剪后的拨号键区图片」开关
- UI 删掉分开选键区/底部的两个入口，只留一个「选择图片」

### 5. 内容层透明化
新增 `clearContentBackground(activity)`：把 `android.R.id.content` 直接子层的背景清空。
短信、拨号的 RecyclerView 自带不透明底色，只改窗口背景会被它盖住，这一步让它透出来。

### 未完成（本轮时间不够，下轮继续）
- 超级卡包面板背景与支付卡/相机卡的实际替换验证
- 点击框透明度对二级页的实测
- 短信会话输入栏的单独适配

---

## 十二、超级卡包重做（第十二轮）

### 解析 SuperCard.apk 得到的真实 id

之前文档里的 `screenShotBgView` **根本不存在**，是错误信息。真实的是：

| id | 用途 |
|---|---|
| `cardBgView` | 卡包面板背景 |
| `cardPanel` / `cardPageContainer` | 面板容器 |
| `backgroundView` / `img_bg` / `backImage` | 背景层 |
| `pay_card` / `pay_container` | 支付卡（注意是 `pay_card` 不是 `paycard`） |
| `camera_card` | 相机卡 |
| `card_manager_recycler` | 卡包管理列表（记忆卡在这里） |

### 修正
- `applyCardPanel` 的匹配从 `paycard` 改成 `pay_card`（原来带下划线，永远不匹配）
- 面板背景匹配扩展到 `cardBgView` / `cardPanel` / `cardPageContainer` / `backgroundView` / `img_bg` / `backImage`
- `SuperCardModule.iconIds` 按真实 id 重写
- 卡包页 UI 从「槽位 card_N.png」改成三个明确入口：
  - 卡包面板背景 → `bg.png`
  - 支付卡底图 → `bg_paycard.png`
  - 相机卡底图 → `bg_camera_card.png`
- 删掉 `cardSlots` 和空的 `pickerFor`

### 为什么之前一直没用
1. `paycard` vs `pay_card` 差一个下划线，代码里所有支付卡匹配都落空
2. 面板背景依赖的 `screenShotBgView` 根本不存在
3. UI 存的是 `card_0.png` / `card_1.png`，代码里没有任何地方读这两个名字

---

## 十三、点击框透明度：查到实锤 bug（第十三轮）

### 现场证据

读手机上的真实配置 `/data/bbkcore/modifyvivo/background/click_alpha.txt`：

```
61.951836
59.677105
```

是**浮点字符串**，因为 UI 里写的是 `"$level1\n$level2"`，而 level1/level2 是 Float。

但 `clickAlphaLevels()` 里用的是：

```kotlin
val a = lines[0].toIntOrNull()   // "61.951836" → null
```

→ `levels` 永远为 null → `applyClickAlpha` 第一行就 return
→ **点击框透明度从来没有生效过**。

### 修复

1. 解析改用 `toFloatOrNull()?.toInt()`
2. UI 写入改成 `"${level1.toInt()}\n${level2.toInt()}"`，落盘就是整数
3. 「一级 / 二三级」的判定重写：
   - 原来只看类名含 `Settings`，短信、拨号全都被当成二级
   - 现在二级判定为：`SubSettings` / `detail` / `conversation` / `compose` / `chatactivity` / `editor`
   - 其余（设置首页、短信列表、拨号盘、联系人列表）都算一级
4. `TextView` 分支漏了 `applyAlpha`，补上

### 另一个确认无误的

`ranges.txt` 内容是正确的 8 行，说明「背景覆盖范围」的写入链路本身是通的。
`alpha.txt` = `0`、`window_alpha.txt` = `255`，格式都对。

---

## 十四、八条反馈逐条修复（第十四轮）

### 1. 超级卡包误替换
- 原来是 `id.contains("card")` 之类宽泛匹配，会把按钮背景一起换掉。
- 改为**精确 id 集合**：
  - 面板：`cardBgView` / `cardPanel` / `cardPageContainer` / `backgroundView` / `img_bg` / `backImage`
  - 支付卡：`pay_card` / `pay_container`
  - 相机卡：`camera_card`
- 不再对每个带 card 的项逐一替换。

### 2. 卡片 A 蔓延方向 + 裁剪开关 + B 不显示
- 蔓延改成**向外**：`applyRadialSpread` 用 `PorterDuff.Mode.DST_OUT`，
  把边缘 alpha 擦掉，让下面的页面背景透上来；原来往边缘填采样色，看着像“向内收、又叠一张底图”。
- 新增「启用裁剪」开关：开=按 1242×1166 / 1242×1860 裁，关=原图直用。
- B 不显示的元凶：`clearContentBackground` 把 `android.R.id.content` 直接子层背景清空了，
  升级页的大卡片正好是直接子层 → 被清掉。现已限制只对 `com.android.mms` /
  `com.android.contacts` / `com.android.phone` 生效。

### 3. 透明度要“点一下才生效”
根因：`applyAlpha` 只在 View attach 时跑一次。
- 新增 `View.draw` Hook：每帧绘制前比对，值不一致才写回，一次性全页生效。
- `appliedAlpha`（WeakHashMap）记录已设置值，避免重复写。
- 读取加 500ms 节流，避免每帧做文件 stat。
- 重进设置后依然生效，不需要再点。

### 4. 拨号深色模式多层底图
- `dialpad_view` 与 `dialpad_list` 是父子，两边都设图会叠两层 → 只设 `dialpad_view`。
- 单独数字键只在存在 `key_<字符>.png` 时才动。
- 整块键区/底部**不再加圆角**，圆角只给单个键，避免“上下半圆被裁”。
- 跳过 id 含 `night` / `dark` 的控件。
- 预览改为一张完整 `bg.png`（1440×1170），不再上下拆分显示。

### 5. 恢复默认
- `modApplyBar` 新增 `doReset`：恢复默认后同样执行 `restartApps`，会重启设置。
- 背景页恢复默认会删除 `src.png` / `bg.png` / `alpha.txt` / `click_alpha.txt` /
  `ranges.txt` / `window_alpha.txt`。
- 卡片页删 `card_a.png` / `card_b.png`。
- 拨号页删 `keypad.png` / `bottom.png` / `bg.png` 并重置 `radius.txt`。

### 6. 头像入口位置
账号页的头像预览改为 `Row(horizontalArrangement = Arrangement.End)`，靠右显示。

### 7. 透明度作用域
- 新增 `alphaScopeAllowed()`：只对 `com.android.settings` / `com.android.contacts` /
  `com.android.phone` / `com.android.mms` / `com.bbk.updater` 生效。
- 桌面和其他应用不再受全局透明度影响。

### 8. 「待开发」页配色
- 去掉紫色 `scheme.primary`。
- 改为反转色：`scheme.background.luminance() < 0.5f` 时用白色，否则用黑色。

---

## 十五、代码检测与短信/拨号背景（第十五轮）

### 检测手段
直接读手机上的真实 LSPosed 作用域库：
`/data/adb/lspd/config/modules_config.db` 的 `scope` 表。

已勾选（节选）：
```
com.android.contacts    com.android.mms      com.android.phone
com.android.settings    com.android.systemui com.bbk.updater
com.vivo.upslide        com.vivo.card        com.vivo.fingerprintui
```
**未勾选：`com.vivo.cardstore`**（卡包卡片渲染），需要补勾。

配置目录核对：
- `allow.txt` 不存在 → 白名单不拦截
- `ranges.txt` 八个键齐全 → 覆盖范围全开
- `alpha.txt` = 0、`window_alpha.txt` = 255 → 窗口不透明

### 检测发现并修掉的 3 个问题

**a. 桌面被透明化（第 7 条的真凶）**
`applyAlpha()` 末尾还在调旧的 `applyClickAlpha()`，那条路径**没有** `alphaScopeAllowed()` 检查，
所以任何被注入的包（含桌面 `com.bbk.launcher2`）都会被设 alpha。
→ `applyAlpha` 改为走 `applyAlphaBeforeDraw`，并在开头加作用域判断；旧函数已删除。

**b. 短信/拨号内容层只清了一层**
原来只清 `android.R.id.content` 的直接子层，但短信是「content → 容器 → RecyclerView + 输入栏」，
列表和输入栏自己的底色还在，所以背景透不出来。
→ `clearContentBackground` 改为递归 3 层，跳过列表 item（id 含 item 且不含 list）。

**c. PhoneWindow 拦截绕过了覆盖范围**
`ExtraHooks` 里替换窗口背景时只判断了包名，没走 `allow.txt` / `ranges.txt`，
导致用户关掉某界面的开关也照样生效。
→ 新增 `WindowBg.allowFor(activity)`，PhoneWindow 拦截也走同一套判断。

### 短信/拨号背景现在的完整链路
1. LSPosed 注入 `com.android.mms` / `com.android.contacts` / `com.android.phone`
2. `BackgroundModule`（scopes=`*`）命中 → `windowBgEnabled = true`
3. `Activity.onResume/onCreate` → `WindowBg.apply()`
4. `allowFor()` 过白名单 + 覆盖范围（sms_list / sms_chat / dialer）
5. `buildDrawable()` 取 `background/bg.png`
6. `setBackgroundDrawable` + `decorView.setBackground` 双写
7. `clearContentBackground()` 递归清内容层，让背景透出来
8. `PhoneWindow.setBackgroundDrawable` Hook 兜底，防止页面自己重设

---

## 十六、二级设置界面背景失效的真凶（第十六轮）

### 后台实测记录

逐个进二级页面，用 `dumpsys window` 抓当前 Activity：

| 页面 | Activity |
|---|---|
| 更多连接 | `com.android.settings.Settings$ExtraNetworkConnectionActivity` |
| 显示、亮度与护眼 | `com.android.settings.Settings$DisplaySettingsActivity` |

规律：**二级界面全部是 `Settings$XxxActivity`，不是 SubSettings**。

`rangeKeyOf()` 里用 `cn.contains("$")` 判定二级，这条是对的。

### 截图证据

- 设置首页：背景图正常透出
- 更多连接 / 显示亮度护眼：**纯黑，完全没有背景**

### 真凶

`installMonitors` 挂的是：

```kotlin
XposedHelpers.findAndHookMethod(Activity::class.java, "onResume", activityCallback)
```

vivo 的 `Settings$XxxActivity` 重写了 `onResume` 且**不调用 super**，
所以这个 Hook 对二级界面完全收不到回调 → `WindowBg.apply()` 从没被调用过。

首页能生效是因为主 `Settings` Activity 正常调了 super。

### 修复

改挂框架层、子类绕不过的方法：

| 方法 | 说明 |
|---|---|
| `Activity.performCreate(Bundle)` | final，任何 Activity 创建都走 |
| `Activity.performResume()` | final，任何 Activity 恢复都走 |
| `Activity.onWindowFocusChanged(boolean)` | 兜底，覆盖 performResume 后 inflate 的页面 |

三个都指向同一个 `activityCallback`，任一个触发就会：
1. `WindowBg.apply()` 设窗口背景
2. 全量 `ViewKit.walk` 扫一遍控件
3. `Probe.logActivity` 记录

### 作用域已补齐
`scope.list` 补上 `com.vivo.cardstore`（卡包卡片渲染），现在 17 个包。

---

## 十七、逐个点完设置二级界面的实测记录（第十七轮）

### 方法
每个入口都点进去，用 `dumpsys window | mCurrentFocus` 抓当前 Activity。

### 结果

| 入口 | Activity | 所属包 |
|---|---|---|
| 账号区 | `AccountMainActivity` | **com.bbk.account** |
| WLAN | `Settings$VivoWifiSettingsActivity` | settings |
| 蓝牙 | `Settings$BluetoothSettingsActivity` | settings |
| 双卡与移动网络 | （列表页） | **com.android.phone** |
| 更多连接 | `Settings$ExtraNetworkConnectionActivity` | settings |
| 通知与状态栏 | `StatusbarSettingActivity` | **com.vivo.systemuiplugin** |
| 声音与振动 | `Settings$SoundSettingsActivity` | settings |
| 显示、亮度与护眼 | `Settings$DisplaySettingsActivity` | settings |
| 桌面、锁屏与壁纸 | `SettingEntranceActivity` | **com.bbk.theme** |
| 应用 | `Settings$ApplicationPermissionActivity` | settings |
| 指纹、面部与密码 | `Settings$FingerpintAndFaceSettingsActivity` | settings |
| 安全 | `Settings$VivoSecurityDemesticActivity` | settings |
| 隐私 | `Settings$VivoPrivacyDemesticActivity` | settings |
| 运存与存储 | `Settings$StorageDashboardActivity` | settings |
| 电池 | `PowerSavingManagerActivity` | **com.iqoo.powersaving** |
| 蓝心智能 | `Settings$JoviSettingsActivity` | settings |
| 游戏魔盒 | `GameCubeMainActivity` | **com.vivo.gamecube** |
| 健康使用设备 | `TimeManagerForSettingActivityDefault` | **com.vivo.familycare.local** |
| 钱包与支付 | `ToWalletPayTransActivity` | **com.vivo.pay**（被 pay 规则排除） |
| 快捷与辅助 | `Settings$ShortcutsAccessibilityActivity` | settings |
| 系统管理与升级 | `Settings$SystemManagementActivity` | settings |
| 用户与账号 | `Settings$AccountDashboardActivity` | settings |

**settings 包内共 283 个 `Settings$XxxActivity`**（用 dumpsys 全量列出确认）。

### 结论与修正

1. **八个入口跳到了别的包**，之前完全没覆盖：
   `com.vivo.systemuiplugin` / `com.bbk.theme` / `com.iqoo.powersaving` /
   `com.vivo.gamecube` / `com.vivo.familycare.local` / `com.vivo.pay` /
   `com.android.phone` / `com.bbk.account`
2. `scope.list` 补上 **`com.bbk.account`**（现在 18 个包）。
3. `rangeKeyOf` 里 `com.android.phone` 原来一律归 `dialer`，
   但「双卡与移动网络」也在这个包，会被误判。
   改为：类名含 dialer/incall/twelvekey 才算 `dialer`，其余归 `more_apps`。
4. `com.vivo.pay` 被 `pkg.contains("pay")` 排除，这是有意的（不污染支付页）。
5. 上述跨包页面在没有专属开关时统一走 `more_apps`，所以「更多系统应用」开关要打开。

---

## 十八、紧急修复：背景全失效 + 滑动残影（第十八轮）

### 事故原因：都是 `View.draw` Hook 造成的

上一轮为了做「透明度一次性批量生效」，加了：

```kotlin
XposedHelpers.findAndHookMethod(View::class.java, "draw", Canvas::class.java, drawCallback)
```

它同时引发两个致命问题：

**1. 残影**
`draw` 是绘制阶段，在 `beforeHookedMethod` 里改 `view.alpha`
会触发 invalidate，画面在同一个帧里被改动两次，形成拖影。
滑动时每一帧都在改，所以残影叠得很明显。

**2. 背景全没了**
`drawCallback` 里调 `Guard.protect {}`。
`Guard` 是 ThreadLocal 深度计数，上限 8。`draw` 每帧对几十个 View 调用，
一旦绘制周期里触发了 Activity 回调，深度被吃满，
`WindowBg.apply()` 外面的 `Guard.protect` 直接返回 null，
**背景替换整个被静默跳过**。

### 修复

1. **彻底删除 `View.draw` Hook**（连 installMonitors 里的注册一起删）。
2. 删掉依赖它的 `applyAlphaBeforeDraw`，改成 `applyClickAlphaNow`：
   在 `onView`（控件 attach / 页面刷新）时应用一次，不碰绘制。
3. 恢复 `monitorsInstalled = true` 的置位（删 draw 时误删了，会导致重复装 Hook）。
4. **修 `applyAlpha` 的前置 return**：
   原来是 `val resName = ViewKit.idName(view) ?: return`，
   没有 id 的控件（分组卡片、点击框都没有 id）直接返回，
   根本走不到 `click_alpha` 逻辑。现在改为：有 id 先查精确映射，没有 id 也继续走 click_alpha。
5. `onView` 的 `else` 分支去掉 `if (view.id != View.NO_ID)` 限制。
6. `clearContentBackground` 收窄为两层、跳过列表项，避免它反过来把背景清掉。

### 教训
在 `draw` 这种高频、且在渲染管线里的方法上做 Hook，一旦里面调用了带深度限制的保护器，
就会把整条链路的其他 Hook 一起饿死。透明度这类逻辑必须放在 attach / 数据绑定时机。

---

## 十九、修掉外部反馈的三个编译错误（第十九轮）

这三个都是我用 awk 批量改文件时切错范围造成的，已逐一确认并修复。

### 1. `AccountPageContent` 缺 `@Composable`
替换 `BackgroundPageContent` 尾部时，把注释和 `@Composable` 一起删掉了。
修复后顺序正确：

```kotlin
// ---------------------------------------------------------------- 账号区文字与头像
@Composable
fun AccountPageContent(moduleId: String) {
```

（中间还踩了一次坑：注释夹在 `@Composable` 和 `fun` 之间会让注解失效，已经调整回注释在上。）

### 2. `ModuleConfigScreen` 仍分发已删除的 `BackgroundEffectPageContent`
模块入口删了、页面函数删了，但 `when (moduleId)` 里的分发没删 → 编译不过。
已删除 `"bg_effect" -> BackgroundEffectPageContent(moduleId)` 这一行。

### 3. 指纹页 `onReset` 里误留 `reloadA()` / `reloadB()`
按 `onReset` 出现次数做替换时，计数错位，把卡片页的清理代码插进了指纹页。
而 `reloadA` / `reloadB` 只定义在 `SystemCardPageContent` 里，指纹页作用域没有 → 编译不过。

修复：
- 指纹页改成删自己的 `bg.png` + 重置 `radius.txt` + `reload()`
- 顺带发现卡片页 `onReset` 反而没有清理逻辑（被插到别处了），补上删 `card_a.png` / `card_b.png`

### 顺带做的全量核查

| 检查项 | 结果 |
|---|---|
| 17 个 kt 文件括号配对 | 全部平衡（`ShellHighlight.kt` 的 40/39 是字符串 `"{"` 造成的统计误差，文件本身没问题） |
| `reload*` 变量作用域 | 12 处定义、20 处使用，全部在各自函数内 |
| UI 调用的 14 个 `ModConfigRepo` 函数 | 全部存在 |
| UI 调用的 10 个 `mod*` 组件 | 全部存在 |
| `ModuleRegistry` 注册的 13 个模块 | 文件全部存在 |
| 所有 `@Composable` 页面函数 | 注解齐全 |

---

## 二十、逻辑层深度复查（第二十轮）

这轮不看括号，逐个函数看逻辑，找出 4 处真问题。

### 1. `ExtraHooks.matchedModule` 仍在模糊匹配（卡包误替换的真凶）

```kotlin
module.iconIds.any { key.contains(it, ignoreCase = true) }   // 旧
```

只要控件 id 里带 `card`，就会命中 `SuperCardModule`，
于是按钮、分割线、图标全被换成卡包底图。
我在 Engine 里改成了精确匹配，但**这个文件漏了**。

改为精确匹配：id 完全相同，或去掉末尾编号后相同（`bg_paycard00` → `bg_paycard`）。

### 2. `findBgAsset` 会回退到 `bg.png`（二次误替换）

```kotlin
for (fb in BG_FALLBACKS) AssetLocator.find(module, fb)   // 旧
```

任何匹配到模块的控件，素材不存在时都会退到 `bg.png`（整窗背景），
按钮被换成整窗背景就是这么来的。
已删除该回退，只保留「去编号」匹配。

### 3. 卡包面板 id 没有映射到 `bg.png`

精确匹配后，`cardBgView` 找不到对应素材。
在 `cardAlias` 里补：

| id | 素材 |
|---|---|
| `cardbgview` / `cardpanel` / `cardpagecontainer` / `backgroundview` / `img_bg` / `backimage` | `bg.png` |
| `pay_card` / `pay_container` | `bg_paycard.png` |
| `camera_card` | `bg_camera_card.png` |

### 4. `clickAlphaFor` 只看 background

很多设置行的点击框用的是 `foreground`（ripple），`background` 是 null，
所以被判定为「不需要透明度」直接跳过 —— 这就是「有的项没效果」。
改为 `background` 或 `foreground` 任一存在即可。

### 5. 点击框透明度页的「完成」什么都不写

`ClickAlphaPageContent` 的 `onApply` 只有一句 `status = "已保存（UI 预览阶段，未注入）"`，
根本没写 `click_alpha.txt`。
虽然该页入口已删，仍补上真实写入 + 重启逻辑，避免以后重新启用时又是坏的。

### 复查确认没问题的

- `onView` 的分支顺序与空值处理
- `applyAlpha` → `applyClickAlphaNow` 的缓存去重
- `applyClickAlphaNow` 的 `appliedAlpha` 比对
- 10 个页面的 `onReset` 都删对了文件
- `withoutHook` 泛型签名与两处调用
- `reload*` 变量作用域（12 定义 / 20 使用）
- 全部 kt 文件括号（`ShellHighlight.kt` 40/39 是字符串 `"{"` 的统计误差，原文件未改）

---

## 二十一、锁屏被替换 + 全量逻辑复查（第二十一轮）

### 锁屏（面部 / 指纹那块）为什么被换掉

`WindowBg` 里有这么一个判定：

```kotlin
private val excludedClasses = listOf(
    "finger", "biometric", "keyguard", "auth", "confirmdevice", "verify",
)
val isBiometric = excludedClasses.any { cn.contains(it) }
```

名字叫 `excludedClasses`，但代码是**当成包含判定用**的。
于是 `Keyguard`（锁屏）命中 `keyguard` → `isBiometric = true`
→ `moduleFor()` 返回 `fingerprint` → 把指纹那张图设到了**整个锁屏窗口**上。

锁屏底部的面部/指纹入口自然一起被换。

### 修复

拆成两份，语义各归各位：

```kotlin
// 锁屏：一律不碰
KEYGUARD_CLASSES = keyguard / lockscreen / bouncer / notificationpanelfragment

// 真正的生物识别窗口才换指纹背景
BIOMETRIC_CLASSES = finger / biometric / confirmdevice / verify / udfps
```

- `apply()` 开头先 `if (isKeyguard(cn)) return`
- `allowFor()` 也加同样判断（`ExtraHooks` 的 PhoneWindow 拦截走这里，之前完全没挡锁屏）
- `excludedClasses` 已彻底删除

### 复查时顺手修掉的

1. `apply()` 里还在引用已删除的 `excludedClasses` → 会编译失败，已重写该函数开头。
2. `apply()` 里重复解了一次 `moduleFor()`，产生无用的 `module` 变量和一段重复的 `?: return`，已清理。
3. `clearContentBackground` 在 `post` 块里缩进错乱、并且被调用了两次，已改成一个清晰的块。
4. `ExtraHooks` 里 `BG_FALLBACKS` 已无任何引用（上一轮删掉了回退逻辑），删除。

### 复查结论

| 检查项 | 结果 |
|---|---|
| 全部 kt 文件括号 | 平衡（`ShellHighlight.kt` 是字符串 `"{"` 统计误差） |
| 已删除符号（`excludedClasses` / `applyAlphaBeforeDraw` / `BG_FALLBACKS`） | 无残留 |
| `moduleFor` 分支 | 无 `dialpad` 遗留分支，phone/contacts 正确走 `background` |
| `isKeyguard` / `isBiometricWindow` | 均已定义且被 `apply` 与 `allowFor` 使用 |
| `clearContentBackground` 作用域 | 仅 mms / contacts / phone，锁屏不受影响 |

---

## 二十二、滑动发白 / 残影的真凶（第二十二轮）

### 后台实测

在 agent 屏幕打开设置并截图，画面是这样的：
整页白蒙蒙，分组卡片几乎全透明，文字和图标都被压淡，
像蒙了一层白雾，背景图反而比内容更清楚。

### 原因

`applyClickAlphaNow` 用的是：

```kotlin
view.alpha = target      // 旧
```

`view.alpha` 是**整个控件（含所有子控件）的不透明度**。
设置页的结构是「外层卡片 → 内层条目 → 文字/图标」，三层都有 background/foreground，
于是每一层都被乘了一次 0.6：

```
0.6 × 0.6 × 0.6 ≈ 0.22
```

实际不透明度掉到两成左右，所以整页发白、文字几乎看不见。
滚动时各行重绘时机不同，叠加层数不一致，就出现了残影和明暗跳动。

### 修复

**只调背景 Drawable 的 alpha，不碰 `view.alpha`：**

```kotlin
view.background?.mutate()?.alpha = a
view.foreground?.mutate()?.alpha = a
```

这样背景变透明、露出窗口背景图，而文字和图标保持 100% 不透明，也不会层层相乘。

同时把作用范围收窄：

| 条件 | 说明 |
|---|---|
| 必须是 `ViewGroup` | 不对 TextView / ImageView 动手 |
| 必须有 background 或 foreground | 没背景的容器不动 |
| 宽度 ≥ 屏幕一半 | 排除按钮、小图标 |
| 高度 ≥ 40dp | 排除分割线 |

### 预期效果

- 分组卡片变半透明，背景图透出来
- 文字、图标清晰不变
- 滑动不再发白、不再残影

---

## 二十三、文字叠影 + 全路径防重入（第二十三轮）

### 文字叠影的原因

`WindowBg.apply()` 里设了**两层背景**：

```kotlin
activity.window.setBackgroundDrawable(drawable)          // 窗口层
activity.window.decorView.post {
    activity.window.setBackgroundDrawable(drawable)      // 又设一次
    activity.window.decorView.setBackground(drawable)    // decorView 再设一层
}
```

`window` 和 `decorView` 是两层，同一张图叠在一起。
静态时看不出来，滚动时两层重绘不同步，文字位置就会错开一点，形成叠影。

**修复：只留窗口这一层。**

### 同时把所有「改背景」的路径都加上防重入

`ExtraHooks` 拦截了 `View.setBackground`，所以 Engine 里每一次 `view.background = x`
都会被它接住，可能被二次替换、二次解码。逐个加上 `ExtraHooks.withoutHook {}`：

| 位置 | 原来 | 现在 |
|---|---|---|
| `WindowBg.apply` 设窗口背景 | 直接设 | `withoutHook` 包裹 |
| `clearContentBackground` 设 null | 直接设 | `withoutHook` 包裹 |
| `applyImage` 的 set 回调 | 直接设 | `withoutHook` 包裹 |
| `applyFingerprintRadius` 重设圆角背景 | 直接设 | `withoutHook` 包裹 |
| `applyDialpadKey` 单键背景 | 直接设 | `withoutHook` 包裹 |

### 最终视觉链路（只有三层，互不叠加）

1. **窗口背景**：`window.setBackgroundDrawable(bg.png)` —— 一层
2. **卡片背景**：`background?.mutate()?.alpha = 30%` —— 只调 Drawable 的 alpha，不动 `view.alpha`
3. **文字**：`text_alpha.txt` = 100，保持不透明

### 掉进坑里的教训（累积）

| 轮次 | 错误 | 后果 |
|---|---|---|
| 第 11 轮 | 用 `View.draw` Hook 改 alpha | 残影 + Guard 深度耗尽导致背景全失效 |
| 第 22 轮 | 用 `view.alpha` 做点击框透明度 | 父子层层相乘，整页发白 |
| 第 23 轮 | 窗口背景设了两层 | 滚动时文字叠影 |

三次都同一个性质：**在渲染链路上重复施加视觉效果**。
现在的原则是——每类效果只允许施加一次，且只作用于最底层的 Drawable。

---

## 二十四、短信输入栏透明化（第二十四轮）

### 后台实测（agent 屏幕进短信会话页）

会话页控件：

| id | 说明 |
|---|---|
| `composeMessageLinearLayout` | 会话页根布局（**不能动**，动了聊天区一起透明） |
| `composeBottomFragment` | 底部输入区 |
| `bottom_menu_toolbar` | 左下角那排按钮（附件 / 表情 / 语音 / 切换键盘） |
| `edit_text_input` | 输入框容器 |
| `embedded_text_editor` | 输入框本体 |
| `send_button` | 发送键 |

### 做法

1. 新增 `makeSmsInputBarTransparent(activity)`：
   按上面这些 id 精确定位，把 `background` 设为 null（带 `withoutHook` 保护）。
2. `clearContentBackground` **排除 `com.android.mms`**：
   原来它会从 `android.R.id.content` 往下清两层，
   连 `composeMessageLinearLayout` 也会被清掉，导致聊天区一起透明。
   现在只对 `com.android.contacts` / `com.android.phone` 生效。

### 结果

- 短信会话页：底部输入栏、左下角按钮排、输入框、底部功能面板 → 透明，露出背景图
- 聊天消息区 → 保持原样，不透明
- 短信列表页 → 仍走原来的内容层清理
# ModifyVIVO 改造交接文档

> 给下一个接手的人或 AI。本文档不写"改了什么"，而写**为什么这么做**、**坑在哪**、**下一步怎么走**。
> 最后更新：2026-12-05

## 一、这个项目是什么

`ModifyVIVO` 是一个 LSPosed 模块 + KernelSU 管理器，用来改 vivo/iQOO 手机上的：

- 系统设置页的背景图、文字、图标、卡片
- 短信、拨号、联系人的背景
- 超级卡包、指纹弹窗的背景
- 系统升级的提示与红点

**它不是从零写的**。是别人用 AI 生成的一个有大量 bug 的版本，我们要把它修到能用。

- 原始目录（**不要动**）：`/storage/emulated/0/Download/ModifyVIVO`
- 工作副本：`/storage/emulated/0/Download/ModifyVIVO-fix`
- 当前基线：原目录 v94 源码 + 24 轮修改

## 二、架构

```
com.modify.vivo
├── hook/ModifyVivoHook       LSPosed 入口，收到包名后交给 ModuleRegistry
├── mod/
│   ├── ModuleBase.kt         FeatureModule 接口 + ModuleRegistry（13 个模块）
│   ├── ModCore.kt            ModFiles（读写配置）、ModImages（带 mtime 缓存的图片加载）
│   ├── modules/*.kt          13 个模块，只声明 scopes / textIds / iconIds / alphaIds
│   ├── engine/
│   │   ├── Engine.kt         核心：Hook 安装、控件遍历、文本/图标/透明度/背景替换
│   │   ├── ExtraHooks.kt     补充 Hook：setBackground / setBackgroundResource / ImageView / PhoneWindow
│   │   ├── RedDotHooks.kt    只负责红点
│   │   ├── UpdateFakeState.kt 原值记录与还原
│   │   └── RuntimeBootstrap.kt 首次注入建配置目录
│   └── config/
│       ├── ModConfigRepo.kt  App 侧写配置
│       └── ImageProcessor.kt 裁切与效果（顶部渐变 / 径向蔓延 / 整体透明）
└── ui/                        Compose 界面（Miuix / Material 两套皮肤）
```

### 地基：配置在文件里，不在 SharedPreferences

App 进程和目标进程是两个进程，App 写的 SharedPreferences 目标进程读不到。

所以所有配置落在 `/data/bbkcore/modifyvivo/<模块>/`：

| 文件 | 含义 |
|---|---|
| `bg.png` / `light.png` / `dark.png` | 窗口背景图 |
| `texts.txt` | 文本映射 `原文==>新文` |
| `icons.txt` | 图标/背景映射 |
| `alpha_map.txt` | 精确透明度 0-255 |
| `scope.txt` | 额外包名 |
| `window_alpha.txt` | 窗口不透明度 0-255 |
| `alpha.txt` | UI 写的整体透明度 0-100 |
| `click_alpha.txt` | 点击框透明度，两行：一级 / 二三级，0-100 |
| `ranges.txt` | 覆盖范围，一行一个键 |

`/data/bbkcore` 是 777，目标进程可写；`/data/adb` 权限太严不行。

## 三、12 条铁律（每一条都是真机上炸出来的）

### 1. 不要在 View.draw 上加 Hook
第 11 轮试过用它做"透明度实时生效"，结果：
- draw 每帧对几十个 View 调用，里面改 alpha 触发 invalidate → **残影**
- 里面的 Guard.protect 把 ThreadLocal 深度吃满（上限 8），
  WindowBg.apply() 外的 Guard 直接返回 null → **背景全部静默失效**

已回滚。透明度只在 onView（控件 attach / 页面刷新）时应用一次。

### 2. 不要用 view.alpha 做"点击框透明度"
第 22 轮试过，整页发白。设置页结构是「卡片 → 条目 → 文字」三层，
每层都有 background/foreground，view.alpha 会**层层相乘**：0.6³ ≈ 0.22。

正确做法：只调背景 Drawable 的 alpha。
```kotlin
view.background?.mutate()?.alpha = a
view.foreground?.mutate()?.alpha = a
```

### 3. 窗口背景只能设一层
第 23 轮同时设了 window.setBackgroundDrawable() 和 decorView.setBackground()，
两层同图叠加，滚动时重绘不同步 → **文字叠影**。

只设 window.setBackgroundDrawable()。

### 4. Hook 要挂 performResume，不能只挂 onResume
vivo 的 Settings$XxxActivity 重写了 onResume 且**不调 super**，
只挂 onResume 的话二级界面完全收不到回调，背景出不来。

现在挂三个：performCreate / performResume / onWindowFocusChanged。

### 5. 所有 view.background = x 都要包在 ExtraHooks.withoutHook {} 里
ExtraHooks 拦截了 View.setBackground，Engine 里每次设背景都会被它接住，
可能被二次替换、二次解码、甚至死循环。

### 6. 模块匹配必须精确，不能用 contains
原来用 key.contains(it)，只要 id 里带 card 就命中 SuperCardModule，
按钮、分割线、图标全被换成卡包底图。

现在：id 完全相同，或去掉末尾编号后相同（bg_paycard00 → bg_paycard）。

### 7. 背景素材不要通配回退到 bg.png
任何匹配到模块的控件，素材缺失时都退到 bg.png（整窗背景），
按钮被换成整窗背景就是这么来的。已删除该回退。

### 8. keyguard 是排除项，不是生物识别
原来把 keyguard 放进 excludedClasses 却拿去做"包含判定"，
结果锁屏被当成指纹窗口，整个锁屏都被换掉。

现在拆开：KEYGUARD_CLASSES 遇到就 return，BIOMETRIC_CLASSES 才换指纹图。

### 9. 透明度值可能是浮点字符串
UI 用 Float.toString() 写进 click_alpha.txt，得到 "61.951836"。
用 toIntOrNull() 永远返回 null → 功能完全失效。

必须用 toFloatOrNull()?.toInt()。

### 10. 无 id 的控件也要处理
账号区头像、设置分组卡片都**没有 id**。
任何 `ViewKit.idName(v) ?: return` 的前置判断都会让它们被永久跳过。

### 11. 短信会话页不能整体清背景
clearContentBackground 从 android.R.id.content 往下清两层，
会把 composeMessageLinearLayout（会话页根布局）一起清掉，聊天区就透明了。

短信走单独的 makeSmsInputBarTransparent()，按 id 精确清输入栏。

### 12. 不要用 awk 按行号批量改 Kotlin
我在这上面栽了至少 6 次：行号偏移、计数错位、切错范围，
产生过"函数缺 @Composable""引用了不存在的 reloadA()""注释未闭合吞掉四个 object"这类错误。

改完必须跑第五节的检查清单。

## 四、真机控件清单（本机实测，非文档抄来）

### 设置（com.android.settings）

| 位置 | id |
|---|---|
| 首页根列表 | `#dashboard_container` |
| 账号区容器 | `#account_category`（头像 ImageView **无 id**） |
| 账号标题 / 副标题 | `#account_title` / `#summary_ex` |
| 条目文本 | `#title` / `#summary` / `#subtitle` |
| 行容器 | `#vlist_content`（desc 里带 `,N` 就是红点计数） |
| 关于手机 · 卡片 A | `#vv_origin_ocean_card_view` |
| 关于手机 · logo | `#origin_logo_image`（desc="ORIGIN OS7"） |
| 关于手机 · 机型 | `#product_model` |
| 关于手机 · 参数 | `#device_info_cpu` / `_storage` / `_ram` / `_chip` / `_battery` |
| 设备名称行 | `#ll_device_name` |

二级/三级界面共 283 个，全部是 `Settings$XxxActivity`（含 `$`）。
用 `dumpsys package com.android.settings | awk '/Settings\$/{print $2}'` 可全量列出。

### 跨包的二级入口（重点）

| 入口 | Activity | 包 |
|---|---|---|
| 账号区 | AccountMainActivity | com.bbk.account |
| 通知与状态栏 | StatusbarSettingActivity | com.vivo.systemuiplugin |
| 桌面、锁屏与壁纸 | SettingEntranceActivity | com.bbk.theme |
| 电池 | PowerSavingManagerActivity | com.iqoo.powersaving |
| 游戏魔盒 | GameCubeMainActivity | com.vivo.gamecube |
| 健康使用设备 | TimeManagerForSettingActivityDefault | com.vivo.familycare.local |
| 钱包与支付 | ToWalletPayTransActivity | com.vivo.pay（被 pay 规则排除） |
| 双卡与移动网络 | 列表页 | com.android.phone |

### 系统升级（com.bbk.updater）

| 控件 | id |
|---|---|
| 版本卡片容器 | `#version_info_layout`（也可能无 id，只有 desc） |
| 版本号 | `#card_version` |
| 包大小 | `#card_subtitle` |
| 下载按钮 | `#download_controller_view` / `#progress_button` / `#vbutton_title` |
| 已是最新 | `#already_newest` |
| 网络异常提示 | `#checking_hint` |
| 升级页大卡片 B | `#wallpaper_layout_parent`（子 `#product_market_name`） |

### 拨号（com.android.contacts / BBKTwelveKeyDialer）

| 控件 | id |
|---|---|
| 键区外层 / GridView | `#dialpad_view` / `#dialpad_list` |
| 数字键 | **无 id 的 LinearLayout**，子 `#text_1` 是字符、`#text_2` 是字母 |
| 底部栏 | `#dialpad_bottom_layout` / `#BottomRl` / `#dialpad_bottom_space` |
| 呼叫 / 删除 | `#dialButtonSim1` / `#dialButtonSim2` / `#deleteButton` |

### 短信（com.android.mms）

| 控件 | id |
|---|---|
| 列表 | `#recycler_list` |
| 会话页根 | `#composeMessageLinearLayout`（**不能清**） |
| 输入区 | `#composeBottomFragment` |
| 左下角按钮排 | `#bottom_menu_toolbar` |
| 输入框容器 / 本体 | `#edit_text_input` / `#embedded_text_editor` |
| 发送键 | `#send_button` |
| 底部功能面板 | `#bottom_panel` / `#bottom_sheet_function` |

### 卡包（SuperCard.apk）

| 控件 | id |
|---|---|
| 面板背景 | `cardBgView` / `cardPanel` / `cardPageContainer` / `backgroundView` / `img_bg` / `backImage` |
| 支付卡 | `pay_card` / `pay_container`（**下划线，不是 paycard**） |
| 相机卡 | `camera_card` |
| 记忆卡列表 | `card_manager_recycler`（只在管理页显示，不用管） |

旧文档里的 `screenShotBgView` **根本不存在**，是错误信息。

## 五、改完必跑的检查清单

```sh
W=/storage/emulated/0/Download/ModifyVIVO-fix/manager/app/src/main/java/com/modify/vivo

# 1. 括号（ShellHighlight.kt 会因字符串 "{" 误报，忽略）
for f in $(find $W -name '*.kt'); do
  o=$(grep -o '{' $f|wc -l); c=$(grep -o '}' $f|wc -l)
  [ "$o" = "$c" ] || echo "BAD $(basename $f) $o/$c"
done

# 2. 已删除符号的残留
grep -rn 'excludedClasses\|applyAlphaBeforeDraw\|BG_FALLBACKS' $W

# 3. 每个用到 scope.launch 的 Composable 是否声明了 scope
grep -c 'val scope = rememberCoroutineScope' $W/ui/screen/module/ModulePages.kt
grep -c 'scope.launch' $W/ui/screen/module/ModulePages.kt

# 4. 所有 view.background = 是否都有 withoutHook 保护
grep -n '\.background = ' $W/mod/engine/Engine.kt

# 5. 检查有没有孤立块注释（/** 下一行直接是 fun）
awk '/^    \/\*\*$/{getline nx; if(nx ~ /^    (private )?fun /) print NR": 孤立 -> "nx}' $W/mod/engine/Engine.kt
```

**最重要的原则：改完要看"这个变量在这个函数作用域里存不存在"。**
括号平衡、注释闭合这类机械检查查不出"引用了不存在的 reloadA()"。

---

## 六、当前状态

### 已在真机验证

- 系统升级：禁止联网（iptables 按 UID DROP + /data/adb/service.d 持久化）
- 锁屏不再被换成指纹图

### 已实现，**未在真机验证**（需编译安装后确认）

- 二级界面背景（performResume 修复后逻辑已通）
- 卡片 A/B 真实尺寸与径向蔓延
- 账号头像（按容器找，不依赖 id）
- 拨号键区 + 底部自动切两块
- 短信输入栏透明化
- 超级卡包面板 / 支付卡 / 相机卡

### 明确未实现

主题商店、图标包、字体替换、电池图标、状态栏图标、控制中心、锁屏样式、
原子岛、日志导出、备份与恢复；游戏侧边栏已改「待开发」占位页。

---

## 七、编译与部署

**不能本地编译。** Termux 缺 NDK 29 / CMake，protobuf 的 protoc 是 x86_64 二进制跑不了。

```
cd ModifyVIVO-fix/manager && ./gradlew assembleRelease
```

云端编译三个注意点（已修，换仓库时要确认）：
1. build.yml 的 working-directory 应为 source/manager
2. actions/checkout 需要 fetch-depth: 0（否则 versionCode 恒为 30001）
3. sign.properties 必须进 .gitignore（里面有明文密码）

推荐作用域在 manager/app/src/main/assets/xposed/scope.list（18 个包）。

---

## 八、调试手段

**Shizuku 重启后会停。** 用 root 拉起：

```sh
A=$(pm path moe.shizuku.privileged.api | cut -d: -f2)
setsid /system/bin/app_process -Djava.class.path="$A" /system/bin \
  --nice-name=shizuku_server moe.shizuku.server.ShizukuService --debug=false &
```

**抓控件**：只能用 `screen_read` 的控件树。
- `screen_capture` 在虚拟屏上报 `No frame from the agent screen yet`
- `screencap -d 3` 报 `Display Id 3 is not valid`
- `uiautomator dump` 写不了虚拟屏

必要时解析目标 APK 资源：
```sh
/data/data/com.termux/files/usr/bin/aapt2 dump resources <apk> | awk '$3 ~ /^id\//{print $3}'
```

**查当前 Activity**：
```sh
dumpsys window | awk '/mCurrentFocus/{print; exit}'
```

**查 LSPosed 作用域**：
```sh
sqlite3 /data/adb/lspd/config/modules_config.db \
  "select app_pkg_name from scope where module_pkg_name='com.modify.vivo';"
```

**看实机配置**：
```sh
ls -la /data/bbkcore/modifyvivo/<模块>/
```

---

## 九、给下一个 AI 的建议

1. **先读第二、三节**。12 条铁律每条都是真机上炸出来的。
2. **不要相信旧文档里的控件名**。`screenShotBgView` 就是编出来的。要用 aapt2 或 screen_read 实测。
3. **一次只改一个功能点**，改完立刻跑检查清单。批量 awk 是这个项目最大的 bug 来源。
4. **用户说"没效果"要区分三种情况**：
   - 配置没写进去 → 查文件
   - 写了但没读到 → 查解析（浮点/整数、文件名对不上）
   - 读到了但被别的 Hook 覆盖 → 查 withoutHook 保护
5. **用户很在意"不要误伤"**：卡包不能换按钮、锁屏不能换、透明不能压文字。
   任何"看起来顺手"的宽泛匹配都要先问自己会不会误伤。
6. **不要在 draw 链路做任何事**，这是第三次踩同一个坑了。
# 推荐作用域（LSPosed 勾选）

已写入 `manager/app/src/main/assets/xposed/scope.list`（17 个包）。

| 包名 | 用途 |
|---|---|
| com.modify.vivo | 自身，写注入标记 |
| com.android.settings | 背景、账号区、菜单文字、状态小字、关于本机、系统卡片、点击框透明度 |
| com.android.systemui | 指纹弹窗背景、控制中心/通知面板 |
| com.vivo.systemuiplugin | SystemUI 插件进程 |
| com.bbk.updater | 系统升级页 |
| com.android.contacts | 拨号盘（BBKTwelveKeyDialer）、联系人 |
| com.android.phone | 通话界面、拨号补充 |
| com.android.mms | 短信列表与会话（含输入栏） |
| com.android.messaging | 部分机型短信实现 |
| com.vivo.upslide | 桌面右下角划出的卡包面板 |
| com.vivo.card | 卡包应用（SuperCard.apk） |
| com.vivo.cardstore | **卡包卡片渲染，之前漏了，不勾卡片底图换不了** |
| com.vivo.fingerprintui | 指纹 UI |
| com.vivo.fingerprint | 指纹服务 |
| com.vivo.fingerprintvit | 指纹设置 |
| com.vivo.gamecube | 游戏魔盒 |
| com.bbk.launcher2 | 桌面（仅卡包面板放行） |

## 注意

1. 要换背景的第三方应用也要单独勾选。
2. 勾完必须**强制停止**目标应用再打开，Hook 只在进程启动时装。
3. 系统升级不想被检查，打开设置页「禁止系统升级联网」。
