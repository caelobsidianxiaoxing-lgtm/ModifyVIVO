package com.modify.vivo.hook.core

import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * 一个注入功能的契约。
 *
 * 约定：
 *  - **一个功能 = 一个独立实现类 + 一个独立包**，功能之间不 import、不共享可变状态；
 *  - [hook] 只在目标进程里被调用一次，内部必须自己兜住所有异常（调用方也会兜一层）；
 *  - 功能不许碰系统分区/系统文件，只允许改内存里的 View / 方法。
 */
interface HookFeature {

    /** 在目标进程里初始化这个功能。不允许抛异常出来。 */
    fun hook(lpparam: XC_LoadPackage.LoadPackageParam)
}
