package com.modify.vivo.hook

import android.app.Application
import com.modify.vivo.hook.core.FeatureRegistry
import com.modify.vivo.hook.core.HookFeature
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * LSPosed 模块入口。
 *
 * 只做两件事：
 *   1. 往 [PingProvider] 写一条「自己被加载了」的回执（管理器首页靠它判断注入生效）；
 *   2. 按 [FeatureRegistry] 里的字符串清单，反射加载各个功能，**一个功能挂了不影响其它功能**。
 *
 * 入口里不允许出现任何功能类的 import —— 这样删掉某个功能目录，其它功能照编照跑。
 */
class HookEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        runCatching { installPing(lpparam) }
            .onFailure { XposedBridge.log("[ModifyVIVO] 回执安装失败：$it") }

        dispatch(lpparam)
    }

    /** 回执：只挂 Application.onCreate 拿一个合法 Context，用完立刻不做事。 */
    private fun installPing(lpparam: XC_LoadPackage.LoadPackageParam) {
        XposedBridge.log("[ModifyVIVO] 已加载到 " + lpparam.packageName)
        XposedHelpers.findAndHookMethod(
            Application::class.java,
            "onCreate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val app = param.thisObject as? Application ?: return
                    runCatching {
                        app.contentResolver.insert(PingProvider.uri(app.packageName), null)
                    }
                }
            },
        )
    }

    /** 反射分发：类名对不上、构造失败、hook 里抛异常，都只影响那一个功能。 */
    private fun dispatch(lpparam: XC_LoadPackage.LoadPackageParam) {
        val loader = javaClass.classLoader
        for (className in FeatureRegistry.FEATURES) {
            try {
                val feature = Class.forName(className, true, loader)
                    .getDeclaredConstructor()
                    .newInstance() as HookFeature
                feature.hook(lpparam)
            } catch (t: Throwable) {
                XposedBridge.log("[ModifyVIVO] 功能未加载：" + className + " -> " + t)
            }
        }
    }
}
