plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val appBaseVersionName = "0.1.8-rc.2"

fun git(vararg args: String): String = runCatching {
    providers.exec {
        commandLine(listOf("git") + args)
        workingDir = rootDir
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrDefault("")

val appVersionCode = git("rev-list", "--count", "HEAD").toIntOrNull() ?: 1

val shortHash = git("rev-parse", "--short=7", "HEAD").ifBlank { "unknown" }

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