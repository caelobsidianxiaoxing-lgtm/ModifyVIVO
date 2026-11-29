package com.modify.vivo.detection

import android.os.Build
import java.io.File

/**
 * LSP 框架检测工具类
 * 检测 LSPosed 或其他 Xposed 框架是否已安装和激活
 */
object LspDetector {
    
    /**
     * 检查 LSPosed 文件是否存在（已安装）
     */
    fun isLspFrameworkInstalled(): Boolean {
        return try {
            // 检查 LSPosed 标准安装目录
            val lsposedDir = File("/data/adb/lsposed")
            lsposedDir.exists() && lsposedDir.isDirectory
        } catch (e: Exception) {
            false
        }
    }
    
    /**
     * 检查 LSPosed 进程是否正在运行（已激活）
     */
    fun isLspFrameworkActive(): Boolean {
        return try {
            val runtime = Runtime.getRuntime()
            val process = runtime.exec("ps")
            val reader = process.inputStream.bufferedReader()
            val output = reader.use { it.readText() }
            
            // 检查关键进程
            output.contains("lspd") || output.contains("zygote") && 
            output.contains("xposed")
        } catch (e: Exception) {
            false
        }
    }
    
    /**
     * 检查 Xposed API 是否可用
     * 注意：这个检查会尝试加载 Xposed API，可能导致异常
     */
    fun isXposedApiAvailable(): Boolean {
        return try {
            Class.forName("de.robv.android.xposed.XposedBridge")
            true
        } catch (e: Exception) {
            false
        }
    }
    
    /**
     * 综合判断 LSP 框架是否可用
     * 返回值：
     * - true: LSP 框架已安装且正在运行
     * - false: LSP 框架未安装或未激活
     */
    fun isLspAvailable(): Boolean {
        return isLspFrameworkInstalled() && isLspFrameworkActive()
    }
}
