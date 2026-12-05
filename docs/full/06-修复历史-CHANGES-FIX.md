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
