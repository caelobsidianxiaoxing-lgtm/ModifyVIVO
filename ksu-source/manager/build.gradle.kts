plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.kotlin) apply false
    alias(libs.plugins.compose.compiler) apply false
}

extra["androidMinSdkVersion"] = 31
extra["androidTargetSdkVersion"] = 36
extra["androidCompileSdkVersion"] = 36
extra["androidCompileSdkVersionMinor"] = 0
extra["androidBuildToolsVersion"] = "36.0.0"
extra["androidCompileNdkVersion"] = libs.versions.ndk.get()
extra["androidSourceCompatibility"] = JavaVersion.VERSION_21
extra["androidTargetCompatibility"] = JavaVersion.VERSION_21
extra["managerVersionCode"] = getVersionCode()
extra["managerVersionName"] = getVersionName()

fun getGitCommitCount(): Int {
    return try {
        val process = Runtime.getRuntime().exec(arrayOf("git", "rev-list", "--count", "HEAD"))
        process.waitFor()
        val result = process.inputStream.bufferedReader().use { it.readText().trim() }
        if (result.isEmpty()) 2741 else result.toInt()
    } catch (e: Exception) {
        2741  // Default fallback
    }
}

fun getGitDescribe(): String {
    return try {
        val process = Runtime.getRuntime().exec(arrayOf("git", "describe", "--tags", "--always"))
        process.waitFor()
        val result = process.inputStream.bufferedReader().use { it.readText().trim() }
        if (result.isEmpty()) "v3.3.1-modified" else result
    } catch (e: Exception) {
        "v3.3.1-modified"  // Default fallback
    }
}

fun getVersionCode(): Int {
    val commitCount = getGitCommitCount()
    return 30000 + commitCount
}

fun getVersionName(): String {
    return getGitDescribe()
}
