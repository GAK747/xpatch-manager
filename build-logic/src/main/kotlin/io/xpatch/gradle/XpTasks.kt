package io.xpatch.gradle

import java.io.File
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider

private fun Project.wireGeneratedAsset(task: TaskProvider<*>) {
    tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }
        .configureEach { it.dependsOn(task) }
    tasks.matching { it.name.contains("Lint", ignoreCase = true) }
        .configureEach { it.mustRunAfter(task) }
}

fun Project.registerXpTasks(compileSdk: Int, buildToolsVersion: String, ndkDirectory: Provider<File>? = null) {
    val xpRepoRoot: File = rootProject.projectDir
    val xpStubSdkDir: File? = run {
        val candidates = listOfNotNull(
            providers.gradleProperty("xp.stub.sdkDir").orNull,
            XpBuildTools.localProperty(rootProject.file("local.properties"), "sdk.dir"),
            System.getenv("ANDROID_SDK_ROOT"),
            System.getenv("ANDROID_HOME"),
        )
        candidates.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { File(it) }
            .firstOrNull { it.isDirectory }
    }

    val xpStubAndroidJar: File? = XpBuildTools.resolveAndroidJar(xpStubSdkDir, compileSdk)
    val xpStubD8: File? = XpBuildTools.resolveBuildTool(xpStubSdkDir, buildToolsVersion, "d8")
    val xpStubJavac: File? = XpBuildTools.resolveJdkTool("javac")

    val xpStubJavaVersion: String = providers.gradleProperty("xp.stub.javaVersion").orNull
        ?.trim()?.takeIf { it.isNotEmpty() }
        ?: "11"

    val xpStubMinApi: Int = providers.gradleProperty("xp.stub.minApi").orNull
        ?.trim()?.toIntOrNull()
        ?: 29

    val xpStubSourceDir: File = File(xpRepoRoot, "stub")
    val xpStubDexFile = layout.buildDirectory.file("generated/xp-assets/xp/stub.dex")

    val buildStubDexTask = tasks.register("buildStubDex", BuildStubDexTask::class.java) { task ->
        task.group = "xp"
        task.description = "编译 manager/stub 的引导桩源码并用 d8 生成 build/generated/xp-assets/xp/stub.dex"
        if (xpStubSourceDir.isDirectory) task.sourceDir.fileValue(xpStubSourceDir)
        task.dexFile.set(xpStubDexFile)
        task.workDir.set(layout.buildDirectory.dir("stub-dex"))
        task.javaVersion.set(xpStubJavaVersion)
        task.minApi.set(xpStubMinApi)
        task.javaHome.set(System.getProperty("java.home") ?: "")
        xpStubJavac?.let { task.javacPath.set(it.absolutePath) }
        xpStubD8?.let { task.d8Path.set(it.absolutePath) }
        xpStubAndroidJar?.let { task.androidJar.set(it) }
    }

    wireGeneratedAsset(buildStubDexTask)

    val xpHookCoreStubDir: File = File(xpRepoRoot, "wrapper/stub/src/main/java")
    val xpHookCoreSourceDir: File = File(xpRepoRoot, "wrapper/hook-core/src/main/java")
    val xpHookCoreDexFile: File = layout.buildDirectory.file("generated/xp-assets/xp/hook_core.dex").get().asFile

    val buildHookCoreDexTask = tasks.register("buildHookCoreDex", BuildHookCoreDexTask::class.java) { task ->
        task.group = "xp"
        task.description = "编译 wrapper/hook-core 源码并用 d8 生成 build/generated/xp-assets/xp/hook_core.dex"
        task.stubSourceDir.set(xpHookCoreStubDir)
        task.hookCoreSourceDir.set(xpHookCoreSourceDir)
        task.androidJar.set(xpStubAndroidJar ?: rootProject.file("missing-android.jar"))
        task.dexFile.set(xpHookCoreDexFile)
        task.workDir.set(layout.buildDirectory.dir("hook-core-dex"))
        task.javaVersion.set("17")
        task.minApi.set(xpStubMinApi)
        task.javaHome.set(System.getProperty("java.home") ?: "")
        xpStubJavac?.let { task.javacPath.set(it.absolutePath) }
        xpStubD8?.let { task.d8Path.set(it.absolutePath) }
    }

    wireGeneratedAsset(buildHookCoreDexTask)

    val xpWrapperStubDir: File = File(xpRepoRoot, "wrapper/stub/src/main/java")
    val xpWrapperBuildTools: String = providers.gradleProperty("xp.wrapper.buildTools").orNull
        ?.trim()?.takeIf { it.isNotEmpty() }
        ?: buildToolsVersion
    val xpWrapperD8: File? = XpBuildTools.resolveBuildTool(xpStubSdkDir, xpWrapperBuildTools, "d8") ?: xpStubD8

    val buildXp89DexTask = tasks.register("buildXp89Dex", BuildWrapperDexTask::class.java) { task ->
        task.group = "xp"
        task.description = "编译 wrapper/xp89 源码并用 d8 生成 build/generated/xp-assets/xp/xp89.dex"
        task.stubSourceDir.set(xpWrapperStubDir)
        task.wrapperSourceDir.set(File(xpRepoRoot, "wrapper/xp89/src/main/java"))
        task.compileOnlyStubSourceDir.set(File(xpRepoRoot, "core/runtime/stub"))
        task.extraSourceDirs.from(File(xpRepoRoot, "core/runtime/java/io/xpatch/bridge"))
        task.androidJar.set(xpStubAndroidJar ?: rootProject.file("missing-android.jar"))
        task.dexFile.set(layout.buildDirectory.file("generated/xp-assets/xp/xp89.dex"))
        task.workDir.set(layout.buildDirectory.dir("wrapper-dex/xp89"))
        task.javaVersion.set("17")
        task.minApi.set(xpStubMinApi)
        task.javaHome.set(System.getProperty("java.home") ?: "")
        xpStubJavac?.let { task.javacPath.set(it.absolutePath) }
        xpWrapperD8?.let { task.d8Path.set(it.absolutePath) }
    }

    wireGeneratedAsset(buildXp89DexTask)

    for (xpWrapperModule in listOf("xp100", "xp101", "xp102")) {
        val xpWrapperVersion = xpWrapperModule.removePrefix("xp")
        val buildXpWrapperDexTask = tasks.register("buildXp${xpWrapperVersion}Dex", BuildWrapperDexTask::class.java) { task ->
            task.group = "xp"
            task.description = "编译 wrapper/$xpWrapperModule 源码并用 d8 生成 build/generated/xp-assets/xp/$xpWrapperModule.dex"
            task.stubSourceDir.set(xpWrapperStubDir)
            task.wrapperSourceDir.set(File(xpRepoRoot, "wrapper/$xpWrapperModule/src/main/java"))
            task.compileOnlyStubSourceDir.set(File(xpRepoRoot, "core/runtime/stub"))
            task.androidJar.set(xpStubAndroidJar ?: rootProject.file("missing-android.jar"))
            task.dexFile.set(layout.buildDirectory.file("generated/xp-assets/xp/$xpWrapperModule.dex"))
            task.workDir.set(layout.buildDirectory.dir("wrapper-dex/$xpWrapperModule"))
            task.javaVersion.set("17")
            task.minApi.set(xpStubMinApi)
            task.javaHome.set(System.getProperty("java.home") ?: "")
            xpStubJavac?.let { task.javacPath.set(it.absolutePath) }
            xpWrapperD8?.let { task.d8Path.set(it.absolutePath) }
        }
    wireGeneratedAsset(buildXpWrapperDexTask)
    }

    val xpRuntimeDexFile = layout.buildDirectory.file("generated/xp-assets/xp/runtime.dex")

    val buildRuntimeDexTask = tasks.register("buildRuntimeDex", BuildRuntimeDexTask::class.java) { task ->
        task.group = "xp"
        task.description = "编译 runtime 源码并用 d8 生成 build/generated/xp-assets/xp/runtime.dex"
        task.hiddenStubSourceDir.set(File(xpRepoRoot, "core/runtime/stub"))
        task.stubSourceDir.set(File(xpRepoRoot, "core/runtime/java/stubs"))
        task.mainSourceDir.set(File(xpRepoRoot, "core/runtime/java"))
        task.androidJar.set(xpStubAndroidJar ?: rootProject.file("missing-android.jar"))
        task.dexFile.set(xpRuntimeDexFile)
        task.workDir.set(layout.buildDirectory.dir("runtime-dex"))
        task.javaVersion.set("8")
        task.minApi.set(xpStubMinApi)
        task.javaHome.set(System.getProperty("java.home") ?: "")
        xpStubJavac?.let { task.javacPath.set(it.absolutePath) }
        xpStubD8?.let { task.d8Path.set(it.absolutePath) }
    }

    wireGeneratedAsset(buildRuntimeDexTask)

    val xpFileProviderDexFile = layout.buildDirectory.file("generated/xp-assets/xp/file_provider.dex")

    val buildFileProviderDexTask = tasks.register("buildFileProviderDex", BuildFileProviderDexTask::class.java) { task ->
        task.group = "xp"
        task.description = "编译 manager/file_provider 源码并用 d8 生成 build/generated/xp-assets/xp/file_provider.dex"
        task.sourceDir.set(File(xpRepoRoot, "core/file_provider/io"))
        task.androidJar.set(xpStubAndroidJar ?: rootProject.file("missing-android.jar"))
        task.dexFile.set(xpFileProviderDexFile)
        task.workDir.set(layout.buildDirectory.dir("file-provider-dex"))
        task.javaVersion.set("8")
        task.minApi.set(xpStubMinApi)
        task.javaHome.set(System.getProperty("java.home") ?: "")
        xpStubJavac?.let { task.javacPath.set(it.absolutePath) }
        xpStubD8?.let { task.d8Path.set(it.absolutePath) }
    }

    wireGeneratedAsset(buildFileProviderDexTask)

    val xpNativeCoreDir: File = File(xpRepoRoot, "hook/native-core")
    val xpGeneratedAssetsDir = layout.buildDirectory.dir("generated/xp-assets/xp")
    val xpNativeBuildRoot = layout.buildDirectory.dir("native")
    val xpNativeTempDir = layout.buildDirectory.dir("native/tmp")
    val xpAndroidPlatform: String = "android-29"

    val xpNdkDir: File? = XpNativeTools.resolveNdk(
        this,
        runCatching { ndkDirectory?.orNull }.getOrNull(),
        xpStubSdkDir,
    )
    val xpCmakeDir: File? = XpNativeTools.resolveCmakeDir(this, xpStubSdkDir)

    val xpCmakeArm64Task = tasks.register("cmakeHookCoreArm64", CmakeHookCoreTask::class.java) { task ->
        task.group = "xp"
        task.description = "配置并构建 arm64-v8a 的 hook_core.so"
        task.cmakeLists.set(File(xpNativeCoreDir, "CMakeLists.txt"))
        task.sourceDir.set(File(xpNativeCoreDir, "src"))
        task.thirdPartyDir.set(File(xpNativeCoreDir, "third_party"))
        task.androidAbi.set("arm64-v8a")
        task.androidPlatform.set(xpAndroidPlatform)
        task.nativeCoreDir.set(xpNativeCoreDir)
        task.workDir.set(xpNativeBuildRoot.map { it.dir("arm64-v8a") })
        task.tempDir.set(xpNativeTempDir)
        xpCmakeDir?.let { dir ->
            task.cmakeExe.set(File(dir, XpNativeTools.executableName("cmake")))
            task.ninjaExe.set(File(dir, XpNativeTools.executableName("ninja")))
        }
        xpNdkDir?.let { task.ndkDir.set(it) }
        task.libHookCore.set(task.workDir.file("libhook_core.so"))
    }

    val xpCmakeX86Task = tasks.register("cmakeHookCoreX86_64", CmakeHookCoreTask::class.java) { task ->
        task.group = "xp"
        task.description = "配置并构建 x86_64 的 hook_core.so"
        task.cmakeLists.set(File(xpNativeCoreDir, "CMakeLists.txt"))
        task.sourceDir.set(File(xpNativeCoreDir, "src"))
        task.thirdPartyDir.set(File(xpNativeCoreDir, "third_party"))
        task.androidAbi.set("x86_64")
        task.androidPlatform.set(xpAndroidPlatform)
        task.nativeCoreDir.set(xpNativeCoreDir)
        task.workDir.set(xpNativeBuildRoot.map { it.dir("x86_64") })
        task.tempDir.set(xpNativeTempDir)
        xpCmakeDir?.let { dir ->
            task.cmakeExe.set(File(dir, XpNativeTools.executableName("cmake")))
            task.ninjaExe.set(File(dir, XpNativeTools.executableName("ninja")))
        }
        xpNdkDir?.let { task.ndkDir.set(it) }
        task.libHookCore.set(task.workDir.file("libhook_core.so"))
    }

    val xpStageHookCoreTask = tasks.register("stageHookCoreAssets", StageHookCoreAssetsTask::class.java) { task ->
        task.group = "xp"
        task.description = "把两个 ABI 的 hook_core.so 暂存到 build/generated/xp-assets/xp"
        task.arm64So.set(xpCmakeArm64Task.flatMap { it.libHookCore })
        task.x86So.set(xpCmakeX86Task.flatMap { it.libHookCore })
        task.arm64Asset.set(xpGeneratedAssetsDir.map { it.file("hook_core.so") })
        task.x86Asset.set(xpGeneratedAssetsDir.map { it.file("hook_core_x86_64.so") })
    }

    wireGeneratedAsset(xpStageHookCoreTask)

}
