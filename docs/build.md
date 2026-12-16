# 构建

## 依赖

工具链通过环境变量与 `local.properties` 解析：

- JDK 21，由 `JAVA_HOME` 指定；仓库根 `.java-version` 是 CI 读取的同一份声明。
- Gradle：仓库自带 wrapper（9.7.1），缓存目录由 `GRADLE_USER_HOME` 指定。
- Android SDK：由根目录 `local.properties` 的 `sdk.dir` 或 `ANDROID_SDK_ROOT` 指定，Gradle 从中解析 build-tools（`d8`、`zipalign`、`apksigner`）、`android.jar`、NDK 与 CMake/Ninja。
- Rust：`cargo` / `rustc` / `cargo-ndk`，以及 `aarch64-linux-android`、`x86_64-linux-android` target；可用 `-Pxp.cargo=` 覆盖路径，离线时加 `-Pxp.cargoOffline=true`。

共享工具链目录（可选）：在 `local.properties` 写 `xp.devRoot=<目录>`，构建会优先从该目录解析 Rust（`rust/cargo`、`rust/rustup`）、NDK 与 CMake，不依赖开发机的 `PATH`。对应单项目覆盖项为 `xp.cargoHome` / `xp.rustupHome` / `xp.ndk` / `xp.cmake`。

产物目录固定在仓库根：`build-app/`（管理器）与 `build-XPatch/`（根工程报告），不落在各模块下，避免 Windows 长路径与 native 中间产物过深。

## 发布构建

发布签名走 `XP_RELEASE_*` 环境变量（`XP_RELEASE_STORE_FILE` / `XP_RELEASE_STORE_PASSWORD` / `XP_RELEASE_KEY_ALIAS` / `XP_RELEASE_KEY_PASSWORD`）或本机 `local.properties` 的同名 `xp.release.*` 键，覆盖优先级为 Gradle 属性 > 环境变量 > `local.properties`。

```powershell
./gradlew.bat :app:assembleRelease
```

产物 `build-app/outputs/apk/release/app-release.apk`。缺少签名配置时不会报错，但产物是未签名的 `app-release-unsigned.apk`——发布前按路径取包即可发现。

`assembleRelease` 只做构建，不做额外校验：产物由同一次干净构建从源码生成，源码差异由 diff review 保证。

## 测试

```powershell
./gradlew.bat :app:testReleaseUnitTest
```

## 安装

```powershell
adb install -r build-app/outputs/apk/release/app-release.apk
```
