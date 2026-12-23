# Compatibility and validation · 兼容性与验证

| Coverage | Evidence | Limits |
| --- | --- | --- |
| Standard and AUX | Android API 23 minimum, target 36, ARMv7 and ARM64. Both source builds and packaged manifests checked | No x86 library set. Camera access and formats vary by ROM |
| Xiaomi 14 Pro, Android API 36 | AUX upgraded in place from m168 to 1.0.1. APK hash, first installation time and camera/mic grants checked | No new capture or playback test for 1.0.1. Standard was not installed |
| USB audio | Host descriptor fixtures, PCM checks and MP4 decode checks | A detected USB device alone does not prove that audio is coming from it |
| Camera and DSP | Offline tests for orientation, exposure controls, PCM, meter and effect behavior | Long takes, high frame rates, thermal limits and Bluetooth routing require hardware tests |
| Pro LUTs | 16³, 17³, 32³, 33³ and, where supported, 64³ or 65³ grids | GL texture limits and the photo pipeline can restrict larger tables |

## Reproduce a device problem

Use the [device form](.github/ISSUE_TEMPLATE/device.yml). State the exact app version, variant, phone, Android build and ROM. Include the lens, Camera2 hardware level, resolution, fps and codec. For audio, include the input selected, input actually indicated, interface, adapter or hub, sample rate, bit depth and channels.

For sync issues, film a hand clap at the beginning and end of a short neutral scene. Include elapsed time, whether you paused, and whether the offset is constant or growing. For USB, compare the same test with the phone microphone. State any power or disconnection events.

Find diagnostics via 通用 → 设备兼容性诊断. Provide a minimal redacted excerpt. Remove serial numbers, coordinates, file paths and names, network addresses and account details. Avoid attaching a complete report, private media or sample voices.

请提供版本、变体、手机和系统版本、Camera2 能力、镜头及画幅、实际输入、声卡、采样率、位深和声道数。说明复现步骤和故障现象。只粘贴已去除私人信息的相关诊断片段。
