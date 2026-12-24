# Apertone Recorder 1.0.1 · Validation / 验证记录

Android versionCode 170. The same-version name change updates launcher labels and export filenames. Both build variants were checked again. The earlier device check applies to the original build only.

| Local check | Result | Scope |
| --- | --- | --- |
| Clean extraction and offline build | Passed | JDK 17, SDK 36, NDK 27.2.12479018, CMake 3.22.6, Gradle 8.13 |
| Standard and AUX | Passed | Debug and Release, ARM64 and ARMv7 |
| Lint | 0 errors and 132 existing warnings per report | Four reports compared by severity, rule and message |
| Audio and USB | Passed | 135 compatibility, 20 format, 95 audio and 138 USB PCM checks. Six PCM round trips used FFmpeg |
| Camera controls | Passed | 37 video orientation, 20 JPEG policy, 12,464 top bar and 1,970 EV geometry and gesture checks |
| QR decoding | Passed | 28 host assertions |

The comparison of locally built Release APKs with maintainer builds excluded signing metadata. Native library sections differed only in GNU build IDs. These checks do not establish byte-for-byte reproducibility of signed APKs.

The earlier AUX upgrade check covers one Xiaomi 14 Pro. No new device tests were run for this snapshot. Standard installation, capture quality, long recordings and physical USB devices need separate validation.

两变体的 Debug 与 Release 均已离线构建。四份 Lint 各有 132 条既有警告，错误为零。音频、USB、画面方向、对焦手势和二维码检查均为主机测试。AUX 仅沿用此前一台小米 14 Pro 的升级记录，本次未安装或实拍。未验证 Standard 实机安装、长录音画同步及外接声卡实录。

[Build and test / 构建与测试](BUILD.md) · [Device coverage / 设备范围](../COMPATIBILITY.md) · [Changes / 变更记录](../CHANGELOG.md)
