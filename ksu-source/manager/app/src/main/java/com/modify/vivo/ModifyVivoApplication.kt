package com.modify.vivo

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Build
import com.modify.vivo.data.repository.SettingsRepositoryImpl
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * 全局 Application 单例（[appCtx]）。
 *
 * 只做两件事：
 *   1. 把 Application 存进 [appCtx]，给仓库层读 SharedPreferences 用；
 *   2. 打开「预测性返回」的隐藏开关（需要隐藏 API 豁免）。
 *
 * 没有任何 daemon / 模块 / superuser 初始化。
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
