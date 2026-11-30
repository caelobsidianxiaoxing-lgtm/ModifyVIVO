package de.robv.android.xposed

import android.content.pm.ApplicationInfo
import java.lang.reflect.Member

/**
 * Xposed API 编译桩（compileOnly，绝不打包进 APK）。
 * 签名必须与真实 Xposed API 完全一致，运行时由框架提供实现。
 */

open class XC_MethodHook {

    class MethodHookParam {
        /** 被 Hook 方法的 this 对象（静态方法为 null） */
        var thisObject: Any? = null
        /** 方法参数 */
        var args: Array<Any?>? = null
        private var result: Any? = null
        /** beforeHook 中抛出的异常对象 */
        var throwable: Throwable? = null

        fun getResult(): Any? = result
        fun setResult(result: Any?) {
            this.result = result
        }
    }

    protected open fun beforeHookedMethod(param: MethodHookParam) {}

    protected open fun afterHookedMethod(param: MethodHookParam) {}

    class Unhook internal constructor(private val member: Member?) {
        fun getHookedMethod(): Member? = member
    }
}

object XposedBridge {

    fun log(text: String) {}
    fun log(t: Throwable) {}

    fun hookAllMethods(
        clazz: Class<*>,
        methodName: String,
        callback: XC_MethodHook
    ): Set<XC_MethodHook.Unhook> = emptySet()

    fun hookAllConstructors(
        clazz: Class<*>,
        callback: XC_MethodHook
    ): Set<XC_MethodHook.Unhook> = emptySet()
}

object XposedHelpers {

    fun findClass(className: String, classLoader: ClassLoader?): Class<*> =
        Class.forName(className, false, classLoader ?: ClassLoader.getSystemClassLoader())

    fun getObjectField(obj: Any, fieldName: String): Any? {
        val f = obj.javaClass.getDeclaredField(fieldName)
        f.isAccessible = true
        return f.get(obj)
    }

    fun setObjectField(obj: Any, fieldName: String, value: Any?) {
        val f = obj.javaClass.getDeclaredField(fieldName)
        f.isAccessible = true
        f.set(obj, value)
    }

    fun callMethod(obj: Any, methodName: String, vararg args: Any?): Any? {
        val types = args.map { it?.javaClass ?: Any::class.java }.toTypedArray()
        val m = obj.javaClass.getDeclaredMethod(methodName, *types)
        m.isAccessible = true
        return m.invoke(obj, *args)
    }
}

interface IXposedHookLoadPackage {
    fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam)
}

open class XC_LoadPackage {
    open class LoadPackageParam {
        var packageName: String? = null
        var processName: String? = null
        var classLoader: ClassLoader? = null
        var appInfo: ApplicationInfo? = null
    }
}
