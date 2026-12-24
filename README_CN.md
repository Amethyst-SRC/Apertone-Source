# Apertone Recorder

**支持 USB 音频直采和实时音效处理的 Android 相机。**  
[English](README.md) · 简体中文　/　[构建](docs/BUILD.md)　/　[设备反馈](COMPATIBILITY.md)　/　[版本记录](CHANGELOG.md)

Apertone Recorder 把收音和拍摄放在同一个工作流程里。开录前就能选择麦克风、查看电平、调好声音。专业模式下可以预览调色效果，并将它应用到照片和录像。应用在本机运行，无须注册账号。

**1.0.1 · 发行源码**　[本地构建](docs/BUILD.md) · [验证记录](docs/VALIDATION.md)

本仓库提供 Android 工程、原生代码、测试和文档。请在本地编译 Standard 或 AUX。此处不提供预编译 APK。

项目自有代码及晚安授权的 NB Recorder 移植代码采用 [MIT 许可证](LICENSE)。第三方组件及素材的许可范围见[第三方声明](THIRD_PARTY_NOTICES.md)。

## 录一段试片

1. **选择镜头和规格。** 点击取景器顶部的规格栏。分辨率、帧率、色调曲线和手动参数取决于手机通过 Camera2 开放的能力。
2. **确认收音来源。** 接入 USB 麦克风并允许访问，在「录像 → 录音设备」中选 USB UAC。查看电平条上的设备名，确认选中了实际输入。内置麦克风可选「系统默认」或「优先原声」。能否获得未经处理的信号取决于设备。
3. **留出音量余量。** 按实际录制音量试音，观察电平。按需调整参数均衡器、降噪、动态处理、后级增益和限幅器。麦克风端已经产生的削波无法靠限幅恢复。
4. **确认画面。** 在专业模式导入一份或多份 3D `.cube` 文件，调节强度，按住对比键查看未套用 LUT 的预览。长时间拍摄前，先录一段短片并回放检查。

<table>
<tr><td width="50%" valign="top"><img src="docs/images/video-settings.png" alt="录像设置中的色调曲线、编码和 USB 麦克风" width="310"></td><td width="50%" valign="top"><img src="docs/images/watermark.png" alt="录像水印的实时示例和右对齐的技术信息" width="310"></td></tr>
<tr><td>录像设置</td><td>录像水印预览</td></tr>
</table>

以上为早期 m159 版本的实机截图，TEST159 为示例文字。新版已调整部分控件和间距。

## 选择构建变体

| 版本 | 应用 ID | 适用情况 |
| --- | --- | --- |
| Apertone Recorder | `com.miuicam.recorder` | 多数设备优先尝试标准版 |
| Apertone Recorder AUX | `com.google.android.GoogleCameraEng` | 用于测试部分设备的额外镜头访问，实际效果取决于系统固件 |

两版各自保存设置和 LUT 库。AUX 沿用原标识以便升级。Apertone Recorder 与 Google 及小米均无官方关联。如有包名冲突，请使用标准版。由 Recorder 升级时选择相同变体。为保留历史媒体路径，继续使用 `DCIM/Recorder`。

需要相机和麦克风。目标系统为 Android 16，最低 Android 6.0，支持 ARM64 和 ARMv7。USB 直采需要设备支持 USB Host 并兼容所接声卡。拔出设备后回退到系统输入时可能有短暂间断。详见[兼容性与已知限制](COMPATIBILITY.md)。

## 处理流程

- **声音**　录像时协商 USB 格式、处理 PCM，并按采集时钟扣除暂停区间。可查看峰值和响度信息。长录音画同步仍需逐台设备实测。
- **影像**　Camera2 负责拍摄，OpenGL 负责取景和录像处理。照片使用独立处理路径，与录像共用专业 LUT 设置。照片及录像水印可独立配置，经纬度默认关闭。
- **隐私**　二维码在本机识别。应用清单未请求联网权限。照片坐标可能暴露拍摄位置。分享前请先检查诊断内容。详见[安全与隐私](SECURITY.md)。

## 构建与参与

安装 JDK 17、Android SDK 36 和[原生构建工具](docs/BUILD.md)后，在仓库根目录执行以下命令。Windows 使用 `gradlew.bat`。

```sh
cd projects/06-miuiui-recorder
./gradlew :app:assembleStandardDebug :app:assembleAuxDebug
```

可以从[源码导览](docs/ARCHITECTURE.md)或[设备反馈](COMPATIBILITY.md)开始。近期优先验证 USB 兼容性、长录音画同步并改善设备能力提示。[贡献指南](CONTRIBUTING.md) · [开发路线](ROADMAP.md)

**Amethyst** 发起并维护本项目。部分 USB 和 DSP 代码源自 wanan522z（晚安）的 [NB Recorder](https://github.com/wanan522z/NBRecorder)。部分界面和交互受到小米相机与 Xiaomi HyperOS 启发。本项目独立开发，与小米不存在官方关联，不代表获得小米官方授权或背书。[致谢](ACKNOWLEDGEMENTS.md) · [第三方声明](THIRD_PARTY_NOTICES.md)
