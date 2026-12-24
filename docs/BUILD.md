# Build Apertone Recorder · 构建指南

Clone the entire repository. The Android root is [projects/06-miuiui-recorder](../projects/06-miuiui-recorder), with two dependencies outside it. Open that directory in Android Studio or use the wrapper inside it. Preserve the relative paths to [uac-core](../uac-core) and [libusb](../third_party/libusb-1.0.27).

| Requirement | Version |
| --- | --- |
| Java | JDK 17, also set JAVA_HOME for the host checks |
| Gradle and Android Gradle Plugin | Wrapper 8.13, AGP 8.13.2 |
| Android platform and Build Tools | android-36 and 36.0.0 |
| Native toolchain | NDK 27.2.12479018 and CMake 3.22.1 by default |
| Tested alternative | CMake 3.22.6 with `-PnbRecorderCmakeVersion=3.22.6` |

Set ANDROID_HOME to your local SDK. Allow a first connected build to populate Gradle caches. A dependency cache alone does not install the SDK or NDK. The wrapper pins the distribution SHA-256. Use `gradlew.bat` in Windows PowerShell.

```sh
cd projects/06-miuiui-recorder
./gradlew :app:assembleStandardDebug :app:assembleAuxDebug
./gradlew :app:testStandardDebugUnitTest :app:testAuxDebugUnitTest :app:lintStandardDebug :app:lintAuxDebug
./gradlew :app:assembleStandardRelease :app:assembleAuxRelease :app:lintStandardRelease :app:lintAuxRelease
```

The Gradle unit tasks do not run the standalone assertion suites. After a build, run these from the same directory with PowerShell 7. Install FFmpeg and ffprobe for the optional MP4 decode checks. Without them the script reports a skip.

```powershell
pwsh -NoProfile -File scripts/06-audio-tests.ps1
pwsh -NoProfile -File scripts/06-focus-tests.ps1
pwsh -NoProfile -File scripts/06-qr-tests.ps1
```

Find APKs under `app/build/outputs/apk/<standard|aux>/<debug|release>/`. Review the XML and HTML in `app/build/reports` even when Gradle succeeds. The existing project does not fail every build on Lint findings. CI checks for errors explicitly.

## Signing and upgrades

Both build types inherit the local Android debug signing configuration. The maintainer's historical certificate is required to upgrade older installations. A local release build uses your own environment and normally has a different signing identity. Never copy or request the maintainer's private key. Use a separate development device or profile. Avoid removing an existing installation to fix a signing mismatch, as removal can erase local settings and LUTs.

Verify a locally built APK from the Android project directory with Android Build Tools on your PATH.

    apksigner verify --verbose --print-certs app/build/outputs/apk/standard/debug/app-standard-debug.apk

Change the directory and file name together for AUX or Release. Check the signing certificate against any installation you intend to update. This repository contains no signing key or installer.

## 中文说明

完整克隆仓库或解压源码，在上述 Android 根目录构建。仓库不提供 APK 或签名密钥。保留外侧 uac-core 和 third_party 的相对位置。用 JDK 17、SDK 36、指定 NDK 和 CMake。Windows 请在 PowerShell 中以 `.\gradlew.bat` 替换示例的 `./gradlew`。首次构建需准备依赖，缓存齐备后可追加 `--offline`。本次复验使用 CMake 3.22.6 的参数。

音频、对焦和二维码断言测试请另行执行。音视频解码检查需要 FFmpeg 和 ffprobe。正式升级必须匹配原签名和变体。请勿上传密钥或用卸载清数据解决签名不符。CI 只验证编译、检查报告和主机测试，正式包由维护者单独核验。

## Version policy · 版本规则

Stable releases use a semantic version, currently **1.0.1**, for this snapshot. Debug builds show **m170** at Android versionCode 170. Set `-PapertoneTestBuild=true` explicitly to produce an m-numbered Release build for testing. The property defaults to false. Keep local test builds separate from stable packages.

This display-name revision retains versionCode 170 at the maintainer’s request. Increase the shared Android versionCode for the next version. Reserve a new code when moving from a distributed test build to stable so the app can update. The two package names keep independent upgrade chains. Verify package, certificate, versionName, versionCode and SHA-256 on the actual outputs.

正式版使用三段式版本号，测试版使用 m 加内部编号。本次仅更名，维持 1.0.1 和 versionCode 170。下次发布新版本时递增内部编号。Debug 自动使用测试名。需要按 Release 配置构建测试包时，显式传入上述参数。请核对本地 APK 的包名、版本与签名。
