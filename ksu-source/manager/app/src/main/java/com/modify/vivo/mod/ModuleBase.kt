package com.modify.vivo.mod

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
            com.modify.vivo.mod.modules.GameSidebarModule,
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
        val matched = modules.filter { module ->
            val scopes = scopesOf(module)
            "*" in scopes || packageName in scopes
        }
        if (matched.isEmpty()) return

        Engine.packageName = packageName
        Engine.processName = processName
        Engine.classLoader = classLoader
        Engine.windowBgEnabled = matched.any { it.windowBackground }

        if (matched.any { it.needsMonitors }) {
            runCatching { Engine.installMonitors(classLoader) }
                .onFailure { ModLog.e("monitors install failed: $packageName", it) }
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
