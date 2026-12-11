# 构建

沙箱 / CI 环境的额外说明见 [`build-notes.md`](build-notes.md)。发版流程见 [`release.md`](release.md)。

## 依赖

工具链通过环境变量与 `local.properties` 解析：

- JDK 17+，由 `JAVA_HOME` 指定。
- Gradle：仓库自带 wrapper（9.7.1），缓存目录由 `GRADLE_USER_HOME` 指定。
- Android SDK：由根目录 `local.properties` 的 `sdk.dir` 或 `ANDROID_SDK_ROOT` 指定，Gradle 从中解析 build-tools（`d8`、`zipalign`、`apksigner`）、`android.jar`、NDK 与 CMake/Ninja。
- Rust 工具链：`cargo` / `rustc` / `cargo-ndk`，以及 `aarch64-linux-android`、`x86_64-linux-android` target；可用 `-Pxp.cargo=` 覆盖路径，离线时加 `-Pxp.cargoOffline=true`。

共享工具链目录（可选）：在 `local.properties` 写 `xp.devRoot=<目录>`，构建会优先从该目录解析 Rust（`rust/cargo`、`rust/rustup`）、NDK 与 CMake，不依赖开发机的 `PATH`。对应单项目覆盖项为 `xp.cargoHome` / `xp.rustupHome` / `xp.ndk` / `xp.cmake`。

产物目录固定在仓库根：`build-app/`（管理器）与 `build-XPatch/`（根工程报告），不落在各模块下，避免 Windows 长路径与 native 中间产物过深。

## 1. 构建

```powershell
./gradlew.bat :app:assembleRelease
```

bash / MSYS 用 `./gradlew`。该命令会构建 `hook_core.so`（两个 ABI）、`runtime.dex` 与 `file_provider.dex` 等全部资产，并产出管理器 APK：`build-app/outputs/apk/release/app-release.apk`。`assembleRelease` 会执行 `checkRuntimeVersion` 与 `checkReleaseAssets`；发布校验运行 `./gradlew :app:releaseVerify`，额外执行 `checkNoSecrets`。

## 2. 安装

```powershell
adb install -r build-app/outputs/apk/release/app-release.apk
```
