package io.xpatch.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "只做资产自检，没有可缓存的输出")
abstract class CheckReleaseAssetsTask : DefaultTask() {

    @get:Internal
    abstract val assetsDir: DirectoryProperty

    @get:InputDirectory
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val runtimeSourceDir: DirectoryProperty

    @get:Internal
    abstract val runtimeDex: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = mutableListOf<String>()
        val assets = assetsDir.get().asFile
        if (!assets.isDirectory) {
            throw GradleException("发布资产目录不存在：${assets.absolutePath}")
        }

        val residues = assets.walkTopDown()
            .filter { it.isFile && (it.name.endsWith(".dex") || it.name.endsWith(".so")) }
            .sortedBy { it.path }
            .toList()
        if (residues.isNotEmpty()) {
            problems += "生成资产不得残留在入库目录 ${assets.absolutePath}：" +
                residues.joinToString(", ") { it.relativeTo(assets).invariantSeparatorsPath }
        }

        val dex = runtimeDex.get().asFile
        if (!dex.isFile) {
            problems += "缺少发布资产 runtime.dex：${dex.absolutePath}"
        } else {
            val classes = XpNativeGate.readDexClassDescriptors(dex)
            val sourcesRoot = runtimeSourceDir.orNull?.asFile
            if (sourcesRoot == null || !sourcesRoot.isDirectory) {
                problems += "找不到内核源码目录 runtime/java，无法校验 runtime.dex 类集合"
            } else {
                val expected = XpNativeGate.expectedDescriptors(sourcesRoot)
                val missing = expected.filter { it !in classes }
                if (missing.isNotEmpty()) {
                    problems += "runtime.dex 缺少当前源码类（${missing.size} 个）：" +
                        missing.take(20).joinToString(", ") +
                        if (missing.size > 20) " …" else ""
                }
                logger.lifecycle(
                    "checkReleaseAssets: runtime.dex ${classes.size} 个 class_defs，源码类 ${expected.size} 个"
                )
            }
        }

        if (problems.isNotEmpty()) {
            throw GradleException(
                "checkReleaseAssets 校验失败（${problems.size} 项）：\n" + problems.joinToString("\n")
            )
        }
        logger.lifecycle("checkReleaseAssets: 资产目录与 runtime.dex 自检通过")
    }
}
