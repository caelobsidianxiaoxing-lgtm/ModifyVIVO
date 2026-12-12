package com.modify.vivo.util

import android.util.Log
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 唯一允许执行 root 命令的入口（libsu）。
 *
 * 本版只用来「读」：判断有没有 su、跑 getenforce、读 LSPosed 配置库。
 * 不写任何文件、不改系统设置、不碰系统分区。
 */
object RootShell {

    private const val TAG = "ModifyVIVO-Root"

    /** libsu 单例 shell；首次调用会触发 root 授权弹窗（Magisk / APatch / KSU 系都行） */
    fun get(): Shell = runCatching { Shell.getShell() }.getOrElse {
        Log.w(TAG, "getShell failed, fallback to sh", it)
        Shell.Builder.create().setTimeout(20).build()
    }

    val isRooted: Boolean
        get() = runCatching { get().isRoot }.getOrDefault(false)

    /** 跑一条命令，返回 stdout（失败返回空串，绝不抛） */
    fun exec(cmd: String): String =
        runCatching { ShellUtils.fastCmd(get(), cmd) }.getOrElse {
            Log.w(TAG, "exec failed: $cmd", it)
            ""
        }

    /** 跑一条命令，只看退出码 */
    fun execOk(cmd: String): Boolean =
        runCatching { ShellUtils.fastCmdResult(get(), cmd) }.getOrDefault(false)

    /**
     * 跑一条可能耗时较久的命令：**等它真的结束**，收集全部输出行。
     *
     * [exec] 用的 `fastCmd` 只拿第一行，而清角标 / 刷模块这类脚本要看完整输出
     * 和「有没有 MVIVO_OK」，所以单开一个入口。
     * libsu 的 Job 会阻塞到命令结束 —— 调用方负责放到 IO 线程（别在主线程调）。
     *
     * @return (退出码是否 0, 标准输出 + 标准错误的全部行)
     */
    fun execAll(cmd: String): Pair<Boolean, List<String>> = runCatching {
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        // libsu 各版本 exec() 的返回类型不一样（Boolean / Int），这里统一收成 Any? 再判
        val rc: Any? = get().newJob().add(cmd).to(out, err).exec()
        val ok = when (rc) {
            is Boolean -> rc
            is Int -> rc == 0
            is Long -> rc == 0L
            else -> true
        }
        ok to (out + err)
    }.getOrElse {
        Log.w(TAG, "execAll failed: $cmd", it)
        false to emptyList()
    }

    /** 跑一条命令，返回非空行列表 */
    fun execLines(cmd: String): List<String> = exec(cmd)
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()

    suspend fun execIO(cmd: String): String = withContext(Dispatchers.IO) { exec(cmd) }

    /** 异步确认有没有 root（界面显示用） */
    suspend fun isRootedIO(): Boolean = withContext(Dispatchers.IO) { isRooted }
}
