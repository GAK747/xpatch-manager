package io.xpatch.gradle

import java.io.File
import org.gradle.api.Project

object XpNativeTools {

    const val DEFAULT_CMAKE_VERSION = "3.30.3"

    fun executableName(name: String): String = if (XpBuildTools.isWindows()) "$name.exe" else name

    fun toolchainFile(ndkDir: File): File = File(ndkDir, "build/cmake/android.toolchain.cmake")

    fun property(project: Project, name: String): String? =
        project.providers.gradleProperty(name).orNull?.trim()?.takeIf { it.isNotEmpty() }

    fun highestVersionDir(root: File?): File? {
        if (root == null || !root.isDirectory) return null
        return root.listFiles { file -> file.isDirectory }
            ?.sortedWith(Comparator { a, b -> XpBuildTools.compareVersion(b.name, a.name) })
            ?.firstOrNull()
    }

    fun resolveNdk(project: Project, agpNdkDir: File?, sdkDir: File?): File? {
        property(project, "xp.ndk")?.let { configured ->
            val dir = File(configured)
            if (dir.isDirectory) return dir
        }
        if (agpNdkDir != null && toolchainFile(agpNdkDir).isFile) return agpNdkDir
        highestVersionDir(sdkDir?.let { File(it, "ndk") })?.let { if (toolchainFile(it).isFile) return it }
        return null
    }

    fun resolveCmakeDir(project: Project, sdkDir: File?): File? {
        property(project, "xp.cmake")?.let { configured ->
            val dir = File(configured)
            if (File(dir, executableName("cmake")).isFile) return dir
        }
        val root = sdkDir?.let { File(it, "cmake") }
        File(File(root, DEFAULT_CMAKE_VERSION), "bin").let { preferred ->
            if (File(preferred, executableName("ninja")).isFile && File(preferred, executableName("cmake")).isFile) {
                return preferred
            }
        }
        return highestVersionDir(root)?.let { File(it, "bin") }?.takeIf {
            File(it, executableName("ninja")).isFile && File(it, executableName("cmake")).isFile
        }
    }
}
