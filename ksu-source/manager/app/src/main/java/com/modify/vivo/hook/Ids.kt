package com.modify.vivo.hook

/**
 * 所有「靠 id / 类名」命中的地方集中在这里。
 *
 * ⚠️ 标注 [待抓] 的条目还没在真机上用控件树确认过，
 *    后面拿到真实 id 只需要改这个文件，不用动引擎逻辑。
 */
object Ids {

    // ------------------------------------------------------------ 设置首页 / 账号区

    /** 账号卡容器（实测存在） */
    val ACCOUNT_CONTAINER = listOf("account_category")

    /** 账号名 TextView（实测存在） */
    val ACCOUNT_TITLE = listOf("account_title")

    /** 账号副标题（实测 summary_ex，另一个备选待抓） */
    val ACCOUNT_SUMMARY = listOf("summary_ex", "account_summary")

    /** 设置里「一行」的背景（点击框透明度主要作用对象，实测存在） */
    val ROW_BACKGROUND = listOf("vlist_content", "row_content", "item_container")

    /** 整页级容器（宽度 ≥ 屏宽 80% 且高度 ≥ 屏高 55% 的才清背景）——这里只是提示，判断在引擎里 */
    val PAGE_CONTAINERS = listOf("content", "vlist_layout", "main_content")

    // ------------------------------------------------------------ 关于本机（设备信息）

    /** 关于本机顶部大字（型号） */
    val DEVICE_MODEL_TITLE = listOf("device_name", "model_name")

    /** 关于本机每一行的左侧标签（处理器/运行内存…），值按 texts 替换 */
    val DEVICE_INFO_LABELS = listOf(
        "处理器", "运行内存", "手机存储", "屏幕尺寸", "电池容量",
        "分辨率", "前置摄像头", "后置摄像头", "系统版本", "型号名称",
    )

    /** 关于本机上的品牌标识（真机抓的）：大 wordmark 图 + 型号那行左边的小 logo */
    val DEVICE_BRAND_LOGO = listOf("origin_logo_image", "product_model_img")   // 真机抓的：大 wordmark + 型号旁小 logo

    // ------------------------------------------------------------ 系统卡片 / 关于本机

    /**
     * origin_logo_image            = 关于本机顶部那张图（**被替换的对象**）
     * vv_origin_ocean_card_view    = 卡片本体（**蔓延的基准**，实测约 1.71:1）
     */
    val CARD_IMAGE = listOf("origin_logo_image")

    /** 卡片里那张图后面的整卡底图，一起换才不会露出原底 */
    val CARD_IMAGE_BG = listOf("origin_logo_image_bg")

    val CARD_SPREAD_ANCHOR = listOf("vv_origin_ocean_card_view")

    /** 升级页卡片 B： [待抓] */
    val SYSTEM_CARD_B = listOf("card_b", "update_card", "banner_b")

    // ------------------------------------------------------------ 超级卡包（com.vivo.card）

    /** 面板背景容器（实测存在） */
    val CARD_PANEL = listOf(
        "rel_bg", "card_container", "frm_card", "keep_background",
        "shadow_bg_view", "sidedock_allbox_bg",
    )

    /** 这些**不能**当卡片本体替换（模糊/截图底） */
    val CARD_EXCLUDE = listOf(
        "screenShotBgView", "fake_blur_container", "fake_blur_base_image", "blur_alpha_view",
    )

    /** 卡片内部的图片（卡面图） */
    val CARD_IMAGES = listOf("img_card", "img_bg", "bill_card_view")

    /** 卡片上的小图标（不要当卡面替换） */
    val CARD_SMALL_ICONS = listOf("img_logo", "img_set", "img_skin")

    /** 相机卡（自绘 View） */
    val CAMERA_CARD = listOf("camera_card", "camera_card_container")

    /** 小V记忆卡：没有 View id，只能认资源名 */
    val MEMORY_CARD_DRAWABLE = listOf("bg_memory_card_holder_cn", "bg_memory_card")

    /** 圆角容器（自带 SVG 圆角，贴 background 无效，必须换 ImageView 的 src） */
    val CARD_ROUND_CONTAINERS = listOf("rel_card")

    // ------------------------------------------------------------ 拨号

    /** 键区容器 / 键区底图 */
    val DIALPAD_KEYPAD = listOf("dialpad", "dialpad_layout", "keypad_container", "dial_pad", "dialpad_view")

    /** 键区底部那一块（底部拨号栏） */
    val DIALPAD_BOTTOM = listOf("call_button_container", "dialpad_bottom", "bottom_bar", "dial_button_container")

    // ------------------------------------------------------------ 指纹弹窗（com.vivo.fingerprintui）

    /** 指纹 / 支付弹窗根容器 */
    val FINGERPRINT_ROOT = listOf("fingerprint_layout", "fp_root", "dialog_root", "pay_container")

    // ------------------------------------------------------------ 后台任务卡片（com.vivo.recents）

    /** 卡片上的应用名 */
    val RECENTS_APP_NAME_CLASSES = listOf(
        "com.vivo.recents.views.TaskLabelView",
    )

    /** 卡片上的小锁 */
    val RECENTS_LOCK_CLASSES = listOf(
        "com.vivo.recents.views.TaskLockView",
    )

    /** 底部「清除全部」栏（字段名，反射拿） */
    val RECENTS_CLEAR_FIELDS = listOf("mCleanTaskContainer", "mCleanTasksBtn")

    /** 圆角入口：com.vivo.recents.util.TaskCornerRadius#getRadius */
    const val RECENTS_CORNER_CLASS = "com.vivo.recents.util.TaskCornerRadius"
    const val RECENTS_CORNER_METHOD = "getRadius"

    // ------------------------------------------------------------ 模糊 / 截图底（一律跳过）

    val BLUR_SKIP_IDS = CARD_EXCLUDE + listOf(
        "fake_blur_view", "blur_view", "screenshot_bg", "screen_shot_bg",
    )
}

/**
 * ------------------------------------------------------------
 * 页面级背景容器（2026-12-09 真机 dumpsys activity top 逐页抓的）
 *
 * 这些是「整页大小、带不透明底色」的容器，壁纸要透上来必须把它们清掉。
 * 比按尺寸猜可靠得多，尤其是二级页 commonlayout 那一套。
 * ------------------------------------------------------------
 */
object PageIds {

    /** 设置首页：content → homepage_container → main_content → home_dashboard_rootview → dashboard_container */
    val SETTINGS_HOME = listOf(
        "homepage_container",
        "main_content",
        "home_dashboard_rootview",
        "dashboard_container",
        "parent_search_nested_layout",
    )

    /**
     * 设置二级页通用链路（WLAN / 蓝牙 / 声音 / 显示 / 应用 / 安全 / 隐私 / 运存存储 /
     * 蓝心智能 / 快捷辅助 / 系统管理 / 用户账号 … 全部一样）：
     * content_parent → content_frame → bbk_zonelist_bottom → list_container → nestedlayout → recycler_view
     */
    val SETTINGS_SUB = listOf(
        "content_parent",
        "content_frame",
        "bbk_zonelist_bottom",
        "list_container",
        "nestedlayout",
        "recycler_view",
        "preferenceContent",
        "recycler_view_nested_layout",
    )

    /** 关于手机（OriginDeviceSettingsActivity）：多一层 device_setting_main + scrollView */
    val SETTINGS_ABOUT = listOf(
        "content_parent",
        "content_frame",
        "device_setting_main",
        "scrollView",
    )

    /** 通知与状态栏（com.vivo.systemuiplugin.StatusbarSettingActivity） */
    val SYSTEMUI_PLUGIN = listOf(
        "ceil",
        "nested_scroll_layout",
        "main_content",
        "notification_settings",
        "notification_settings_layout",
        "nested_layout",
        "vivo_status_bar_setting",
    )

    /** 桌面、锁屏与壁纸（com.bbk.theme.SettingEntranceActivity） */
    val THEME = listOf(
        "rootView",
        "nested_layout",
        "settingViewNSc",
        "settingViewLl",
        "wallpaperViewLinearLayout",
    )

    /** 电池（com.iqoo.powersaving.PowerSavingManagerActivity） */
    val POWERSAVING = listOf(
        "activity_root_view",
        "fragment_scroll_view",
        "fragment_container",
        "battery_main_layout",
    )

    /** 游戏魔盒（com.vivo.gamecube.GameCubeMainActivity） */
    val GAMECUBE = listOf("main_activity_root", "container")

    /** 健康使用设备（com.vivo.familycare.local.TimeManagerForSettingActivityDefault） */
    val FAMILYCARE = listOf("home_nest_scroll", "sv_time_manage", "linear_content")

    /** 钱包与支付（com.vivo.pay.ToWalletPayTransActivity） */
    val WALLET = listOf("total_layout", "nested_scroll_layout")
}
