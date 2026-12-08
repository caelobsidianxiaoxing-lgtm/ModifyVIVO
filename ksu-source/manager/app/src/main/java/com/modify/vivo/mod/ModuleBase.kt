package com.modify.vivo.mod

/**
 * 功能模块接口与注册表。
 *
 * 每个 FeatureModule 只声明：
 *  - id：配置目录名
 *  - scopes：生效的包名（"*" 表示全部）
 *  - textIds / iconIds / alphaIds：要接管的资源名
 *  - windowBackground：是否接管窗口背景
 *  - needsMonitors：是否需要通用监视器
 *
 * 具体 Hook 由 Engine 统一安装，模块之间互不影响。
 */

import com.modify.vivo.mod.engine.Engine

/**
 * 每个功能一个模块：声明作用域 + 需要接管的控件资源名，
 * 具体 Hook 由 engine 统一安装，模块之间互不影响。
 */
interface FeatureModule {
    val id: String
    val scopes: Set<String>

    /** 需要做文本替换的资源名（id 名，支持包含匹配） */
    val textIds: Set<String> get() = emptySet()

    /** 需要做图片替换的资源名 */
    val iconIds: Set<String> get() = emptySet()

    /** 需要做透明度调整的资源名 */
    val alphaIds: Set<String> get() = emptySet()

    /** 是否需要接管窗口背景 */
    val windowBackground: Boolean get() = false

    /** 是否需要安装通用监视器（纯窗口类功能可关掉，减轻负担） */
    val needsMonitors: Boolean get() = true

    fun install() {}
}

object ModuleRegistry {
    val modules: List<FeatureModule> by lazy {
        listOf(
            com.modify.vivo.mod.modules.BackgroundModule,
            com.modify.vivo.mod.modules.BackgroundEffectModule,
            com.modify.vivo.mod.modules.AccountModule,
            com.modify.vivo.mod.modules.MenuTextModule,
            com.modify.vivo.mod.modules.DeviceInfoModule,
            com.modify.vivo.mod.modules.SystemCardModule,
            com.modify.vivo.mod.modules.ClickAlphaModule,
            com.modify.vivo.mod.modules.SuperCardModule,
            com.modify.vivo.mod.modules.FingerprintModule,
            com.modify.vivo.mod.modules.DialpadModule,
            com.modify.vivo.mod.modules.NoShotModule,
            com.modify.vivo.mod.modules.UpdateFakeModule,
            com.modify.vivo.mod.modules.StatusTextModule,
            com.modify.vivo.mod.modules.RecentsModule,
        )
    }

    fun scopesOf(module: FeatureModule): Set<String> =
        module.scopes + ModFiles.readList(module.id, "scope.txt")

    fun installFor(packageName: String, processName: String, classLoader: ClassLoader?) {
        // 全局暂停：/data/bbkcore/modifyvivo/disable 存在时不装任何 Hook
        if (ModFiles.find("", "disable") != null) {
            ModLog.i("全局暂停中，跳过 $packageName")
            return
        }
        runCatching { com.modify.vivo.mod.engine.RuntimeBootstrap.ensure() }

        // 同一进程可能回调多次（SystemUI/plugin、桌面/卡片插件共用进程）：
        // 先把包名登记进去，Engine 里的作用域判断（isPkg）才能认全。
        Engine.registerPackage(packageName)
        Engine.processName = processName
        Engine.classLoader = classLoader

        val matched = modules.filter { module ->
            val scopes = scopesOf(module)
            "*" in scopes || packageName in scopes
        }
        if (matched.isEmpty()) return

        Engine.windowBgEnabled = matched.any { it.windowBackground }

        if (matched.any { it.needsMonitors }) {
            runCatching { Engine.installMonitors(classLoader) }
                .onFailure { ModLog.e("monitors install failed: $packageName", it) }
            runCatching { com.modify.vivo.mod.engine.ExtraHooks.install() }
                .onFailure { ModLog.e("extra hooks failed: $packageName", it) }
        }

        matched.forEach { module ->
            runCatching {
                module.textIds.forEach { Engine.registerText(it, module.id) }
                module.iconIds.forEach { Engine.registerIcon(it, module.id) }
                module.alphaIds.forEach { Engine.registerAlpha(it, module.id) }
                module.install()
            }.onSuccess {
                ModLog.i("${module.id} -> $packageName 已启用")
            }.onFailure {
                ModLog.e("${module.id} -> $packageName 启用失败", it)
            }
        }
    }
}
