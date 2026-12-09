plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.kotlin) apply false
    alias(libs.plugins.compose.compiler) apply false
}

extra["androidMinSdkVersion"] = 31
extra["androidTargetSdkVersion"] = 36
extra["androidCompileSdkVersion"] = 37
extra["androidCompileSdkVersionMinor"] = 0
extra["androidBuildToolsVersion"] = "35.0.0"
extra["androidSourceCompatibility"] = JavaVersion.VERSION_21
extra["androidTargetCompatibility"] = JavaVersion.VERSION_21

// 版本号：有 git 就用 git describe（方便和线上包对照），没有就用固定值
fun getGitDescribe(): String = try {
    val process = Runtime.getRuntime().exec(arrayOf("git", "describe", "--tags", "--always"))
    process.waitFor()
    process.inputStream.bufferedReader().use { it.readText().trim() }.ifEmpty { "v1.0.0-modifyvivo" }
} catch (e: Exception) {
    "v1.0.0-modifyvivo"
}

fun getGitCommitCount(): Int = try {
    val process = Runtime.getRuntime().exec(arrayOf("git", "rev-list", "--count", "HEAD"))
    process.waitFor()
    process.inputStream.bufferedReader().use { it.readText().trim() }.toIntOrNull() ?: 1
} catch (e: Exception) {
    1
}

extra["managerVersionCode"] = 1000 + getGitCommitCount()
extra["managerVersionName"] = getGitDescribe()
