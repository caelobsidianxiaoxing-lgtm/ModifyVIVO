package com.modify.vivo.mod

/**
 * 每个功能一个模块，各自声明作用域、各自安装 Hook。
 * 一个模块挂掉不会影响其他模块。
 */
interface FeatureModule {
    val id: String
    val scopes: Set<String>
    fun install()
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
        )
    }

    fun scopesOf(module: FeatureModule): Set<String> =
        module.scopes + ModFiles.readList(module.id, "scope.txt")

    fun installFor(packageName: String) {
        modules.forEach { module ->
            if (packageName !in scopesOf(module)) return@forEach
            runCatching { module.install() }
                .onSuccess { ModLog.i("${module.id} -> $packageName 已安装") }
                .onFailure { ModLog.e("${module.id} -> $packageName 安装失败", it) }
        }
    }
}
