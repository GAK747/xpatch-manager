plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val appBaseVersionName = "0.1.8-rc.2"

fun git(vararg args: String): String {
    val result = providers.exec {
        commandLine(listOf("git") + args)
        workingDir = rootDir
        isIgnoreExitValue = true
    }
    val output = result.standardOutput.asText.get().trim()
    if (result.result.get().exitValue != 0) {
        throw GradleException("git ${args.joinToString(" ")} 失败：${output.ifBlank { "无输出" }}")
    }
    return output
}

val versionCount = git("rev-list", "--count", "HEAD")
val appVersionCode = versionCount.toIntOrNull()
    ?: throw GradleException("git rev-list --count HEAD 返回非法版本号：$versionCount")

val shortHash = git("rev-parse", "--short=7", "HEAD").ifBlank {
    throw GradleException("git rev-parse --short=7 HEAD 返回空值")
}

val headTag = git("tag", "--points-at", "HEAD")
    .lineSequence()
    .map(String::trim)
    .firstOrNull { it.isNotEmpty() }
    .orEmpty()

val appVersionName = headTag
    .removePrefix("v")
    .removePrefix("V")
    .ifBlank { "$appBaseVersionName.r$appVersionCode.$shortHash" }

extra.set("appVersionCode", appVersionCode)
extra.set("appVersionName", appVersionName)

allprojects {
    layout.buildDirectory.set(File(rootDir, "build-" + project.name))
}
