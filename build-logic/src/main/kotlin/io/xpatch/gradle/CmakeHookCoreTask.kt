package io.xpatch.gradle

import java.io.ByteArrayOutputStream
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

@CacheableTask
abstract class CmakeHookCoreTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val cmakeLists: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val thirdPartyDir: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val crashLib: RegularFileProperty

    @get:Input
    abstract val androidAbi: Property<String>

    @get:Input
    abstract val androidPlatform: Property<String>

    @get:Internal
    abstract val nativeCoreDir: DirectoryProperty

    @get:Internal
    abstract val workDir: DirectoryProperty

    @get:Internal
    abstract val cmakeExe: RegularFileProperty

    @get:Internal
    abstract val ninjaExe: RegularFileProperty

    @get:Internal
    abstract val ndkDir: DirectoryProperty

    @get:Internal
    abstract val tempDir: DirectoryProperty
    @get:OutputFile
    abstract val libHookCore: RegularFileProperty

    @get:Inject
    abstract val execOps: ExecOperations

    @TaskAction
    fun buildHookCore() {
        val abi = androidAbi.get()
        val nativeCore = nativeCoreDir.get().asFile
        val work = workDir.get().asFile
        val cmake = cmakeExe.orNull?.asFile
            ?: throw GradleException("$name: 找不到 cmake，检查 local.properties 的 sdk.dir 或 -Pxp.cmake=<cmake bin 目录>")
        val ninja = ninjaExe.orNull?.asFile
            ?: throw GradleException("$name: 找不到 ninja，检查 SDK 的 cmake 目录")
        val ndk = ndkDir.orNull?.asFile
            ?: throw GradleException("$name: 找不到 Android NDK，设置 local.properties 的 sdk.dir 或 -Pxp.ndk=<NDK 目录>")
        val lib = libHookCore.get().asFile

        work.mkdirs()
        val temp = tempDir.get().asFile
        temp.mkdirs()
        val environment = mapOf(
            "TMP" to temp.absolutePath,
            "TEMP" to temp.absolutePath,
            "TMPDIR" to temp.absolutePath,
        )
        val configure = listOf(
            cmake.absolutePath,
            "-S", nativeCore.absolutePath,
            "-B", work.absolutePath,
            "-G", "Ninja",
            "-DCMAKE_MAKE_PROGRAM=${ninja.absolutePath}",
            "-DCMAKE_TOOLCHAIN_FILE=${XpNativeTools.toolchainFile(ndk).absolutePath}",
            "-DANDROID_ABI=$abi",
            "-DANDROID_PLATFORM=${androidPlatform.get()}",
            "-DCMAKE_BUILD_TYPE=Release",
            "-DCMAKE_C_COMPILER_WORKS=1",
            "-DCMAKE_CXX_COMPILER_WORKS=1",
            "-DCMAKE_ASM_COMPILER_WORKS=1",
            "-DCMAKE_C_ABI_COMPILED=1",
            "-DCMAKE_CXX_ABI_COMPILED=1",
            "-DCMAKE_ASM_ABI_COMPILED=1",
            "-DCRASH_CORE_LIB=" + crashLib.get().asFile.absolutePath,
        )
        runTool(configure, nativeCore, environment, "cmake(configure, $abi)")

        val build = listOf(cmake.absolutePath, "--build", work.absolutePath, "--target", "xpCore")
        runTool(build, nativeCore, environment, "cmake(--build xpCore, $abi)")

        if (!lib.isFile || lib.length() == 0L) {
            throw GradleException("$name: 构建结束但没有产物：${lib.absolutePath}")
        }

        logger.lifecycle(
            "$name: ${lib.name} ${lib.length()} 字节 sha256=${XpStubDex.sha256(lib)}（$abi）"
        )
    }

    private fun runTool(command: List<String>, workingDirectory: File, environment: Map<String, String>, step: String) {
        val output = ByteArrayOutputStream()
        val startedAt = System.nanoTime()
        val result = execOps.exec { spec ->
            spec.isIgnoreExitValue = true
            spec.commandLine(*command.toTypedArray())
            spec.workingDir = workingDirectory
            spec.environment(environment)
            spec.standardOutput = output
            spec.errorOutput = output
        }
        val elapsed = (System.nanoTime() - startedAt) / 1_000_000_000.0
        if (result.exitValue != 0) {
            throw GradleException(
                "$name: $step 退出码 ${result.exitValue}\n${XpStubDex.tail(output.toString(Charsets.UTF_8.name()))}"
            )
        }
        logger.lifecycle("$name: $step 完成，用时 %.1fs".format(elapsed))
        logger.info(output.toString(Charsets.UTF_8.name()))
    }
}
