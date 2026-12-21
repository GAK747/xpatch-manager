# 构建

## 依赖

工具链通过环境变量与 `local.properties` 解析：

- JDK 21，由 `JAVA_HOME` 指定；仓库根 `.java-version` 是 CI 读取的同一份声明。
- Gradle：仓库自带 wrapper（9.7.1），缓存目录由 `GRADLE_USER_HOME` 指定。
- Android SDK：由根目录 `local.properties` 的 `sdk.dir` 或 `ANDROID_SDK_ROOT` 指定，Gradle 从中解析 build-tools（`d8`、`zipalign`、`apksigner`）、`android.jar`、NDK 与 CMake/Ninja。


```powershell
./gradlew.bat :app:assembleRelease
```

产物 `build-app/outputs/apk/release/app-release.apk`。缺少签名配置时不会报错，fork及其维护者请自行签名

