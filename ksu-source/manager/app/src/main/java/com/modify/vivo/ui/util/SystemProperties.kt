package com.modify.vivo.ui.util

import android.annotation.SuppressLint

/** 读系统属性（反射 android.os.SystemProperties，读不到就给空串）。 */
@SuppressLint("PrivateApi")
internal fun getSystemProperty(key: String): String {
    return try {
        val props = Class.forName("android.os.SystemProperties")
        props.getMethod("get", String::class.java).invoke(null, key) as? String ?: ""
    } catch (_: Throwable) {
        ""
    }
}
