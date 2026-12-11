package io.xpatch.gradle

import java.io.File
import java.util.Properties

object XpBuildTools {

    private val versionPattern = Regex("""(\d+(?:\.\d+)*)""")

    fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("windows")

    fun versionKey(name: String): List<Int> =
        versionPattern.find(name)?.value
            ?.split('.')
            ?.mapNotNull { it.toIntOrNull() }
            ?: emptyList()

    fun compareVersion(a: String, b: String): Int {
        val left = versionKey(a)
        val right = versionKey(b)
        for (index in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    fun localProperty(file: File, key: String): String? {
        if (!file.isFile) return null
        return try {
            val properties = Properties()
            file.inputStream().use { properties.load(it) }
            properties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        } catch (error: Exception) {
            null
        }
    }

    private fun candidates(dir: File, tool: String): Sequence<File> =
        if (isWindows()) {
            sequenceOf("$tool.exe", "$tool.bat", "$tool.cmd", tool).map { File(dir, it) }
        } else {
            sequenceOf(File(dir, tool))
        }

    private fun pick(dir: File, tool: String): File? =
        candidates(dir, tool).firstOrNull { it.isFile }

    fun resolveBuildTool(sdkDir: File?, buildToolsVersion: String, tool: String): File? {
        if (sdkDir == null) return null
        val root = File(sdkDir, "build-tools")
        if (!root.isDirectory) return null
        pick(File(root, buildToolsVersion), tool)?.let { return it }
        return root.listFiles { file -> file.isDirectory }
            ?.sortedWith(Comparator { a, b -> compareVersion(b.name, a.name) })
            ?.asSequence()
            ?.mapNotNull { pick(it, tool) }
            ?.firstOrNull()
    }

    fun resolveAndroidJar(sdkDir: File?, compileSdk: Int): File? {
        if (sdkDir == null) return null
        val platforms = File(sdkDir, "platforms")
        if (!platforms.isDirectory) return null
        val jars = platforms.listFiles { file -> file.isDirectory }
            ?.sortedWith(Comparator { a, b -> compareVersion(b.name, a.name) })
            ?.map { File(it, "android.jar") }
            ?.filter { it.isFile }
            .orEmpty()
        return jars.firstOrNull { versionKey(it.parentFile.name).firstOrNull() == compileSdk }
            ?: jars.firstOrNull()
    }

    fun resolveJdkTool(tool: String): File? {
        val executable = if (isWindows()) "$tool.exe" else tool
        val candidates = mutableListOf<File>()
        System.getProperty("java.home")?.takeIf { it.isNotBlank() }?.let { javaHome ->
            candidates += File(javaHome, "bin/$executable")
            File(javaHome).parentFile?.let { candidates += File(it, "bin/$executable") }
        }
        System.getenv("JAVA_HOME")?.takeIf { it.isNotBlank() }
            ?.let { candidates += File(it, "bin/$executable") }
        return candidates.firstOrNull { it.isFile }
    }
}
