package com.modify.vivo

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import com.modify.vivo.data.repository.SettingsRepositoryImpl
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * 全局 Application 单例。
 *
 * 注意：本工程已经彻底去掉 KernelSU，只保留「管理器 UI + 配置落盘 + LSP 注入」三件事，
 * 所以这里不再有任何 ksu daemon / 模块 / superuser 相关初始化。
 */
lateinit var appCtx: ModifyVivoApplication
    private set

class ModifyVivoApplication : Application() {

    companion object {
        /** 安卓 14 起预测性返回要在 ApplicationInfo 上打开隐藏开关 */
        fun setEnableOnBackInvokedCallback(appInfo: ApplicationInfo, enable: Boolean) {
            runCatching {
                val method = ApplicationInfo::class.java
                    .getDeclaredMethod("setEnableOnBackInvokedCallback", Boolean::class.javaPrimitiveType)
                method.isAccessible = true
                method.invoke(appInfo, enable)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appCtx = this

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val enable = SettingsRepositoryImpl().enablePredictiveBack
                HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/content/pm/ApplicationInfo;->setEnableOnBackInvokedCallback"
                )
                setEnableOnBackInvokedCallback(applicationInfo, enable)
            }
        }
    }
}
