# Apertone Recorder

**A camera for Android with direct USB audio and live sound processing.**  
English · [简体中文](README_CN.md)　/　[Build](docs/BUILD.md)　/　[Device reports](COMPATIBILITY.md)　/　[Changes](CHANGELOG.md)

Apertone Recorder brings the microphone into the camera workflow. Choose the input, check the levels and set the sound before recording. In Pro mode, preview a color grade and carry it into your photos or video. The app works locally without an account.

**1.0.1 · Source snapshot**　[Build locally](docs/BUILD.md) · [Validation](docs/VALIDATION.md)

This repository contains the Android project, native sources, tests and documentation. Build Standard or AUX locally. No prebuilt APKs are hosted here.

Apertone Recorder code and the authorized NB Recorder port are available under the [MIT License](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for component and asset terms.

## Record a take

1. **Choose a lens and format.** Tap the format at the top of the viewfinder. Resolution, frame rate, tone curves and manual controls depend on what the phone exposes through Camera2.
2. **Check the input.** Connect a USB microphone, grant access and select USB UAC in Video settings. Look for the UAC device on the meter. The phone microphone also offers system default and a preference for unprocessed capture. The latter depends on the device.
3. **Set headroom.** Watch the meters as you speak at recording volume. Use parametric EQ, noise reduction, dynamics, output gain and limiting as needed. A limiter cannot repair clipping at the microphone.
4. **Confirm the look.** In Pro, import one or more 3D `.cube` files, set intensity and hold Compare to see the ungraded preview. Record a short clip and check the file before a long take.

<table>
<tr><td width="50%" valign="top"><img src="docs/images/video-settings.png" alt="Video settings with tone curve, codec and USB microphone controls" width="310"></td><td width="50%" valign="top"><img src="docs/images/watermark.png" alt="Video watermark settings with a live sample and right-aligned recording details" width="310"></td></tr>
<tr><td>Video settings</td><td>Watermark preview</td></tr>
</table>

Real device screenshots from the earlier m159 build, in Chinese. TEST159 is sample text. Controls and spacing have since changed.

## Choose a build variant

| Variant | Application ID | When to use it |
| --- | --- | --- |
| Apertone Recorder | `com.miuicam.recorder` | Start here on most devices |
| Apertone Recorder AUX | `com.google.android.GoogleCameraEng` | Test additional camera access on certain devices. Results depend on firmware |

The two variants have separate settings and LUT libraries. The AUX identifier is retained for upgrades. Apertone Recorder is independent of Google and Xiaomi. If the identifier conflicts with another app, use Standard. Keep the same variant when upgrading Recorder. Existing media stays in `DCIM/Recorder`.

A camera and microphone are required. The build targets Android 16 and supports Android 6.0 or newer on ARM64 and ARMv7. USB capture requires USB host support and a compatible interface. A lost USB connection can cause a gap while switching to a system input. [Compatibility and known limits](COMPATIBILITY.md)

## Inside the pipeline

- **Audio** · The recording path negotiates USB formats, processes PCM and tracks pauses against the capture clock. Metering includes peak and loudness analysis. Long takes still need device-specific sync checks.
- **Image** · Camera2, OpenGL preview and video processing, and a separate still-image path share Pro LUT settings. Photo and video watermarks are independently configurable. Coordinates are optional.
- **Privacy** · QR decoding is local. The app manifest requests no Internet permission. Location can identify where a photo was taken. Review diagnostics before sharing them. [Security and privacy](SECURITY.md)

## Build and contribute

With JDK 17, Android SDK 36 and the [native tools](docs/BUILD.md) installed, run from the repository root. On Windows use `gradlew.bat`.

```sh
cd projects/06-miuiui-recorder
./gradlew :app:assembleStandardDebug :app:assembleAuxDebug
```

Start with [the source map](docs/ARCHITECTURE.md) or [a device report](COMPATIBILITY.md). The first priorities are USB interoperability, long-take A/V sync and clearer capability reporting. [Contribution guide](CONTRIBUTING.md) · [Roadmap](ROADMAP.md)

Created and maintained by **Amethyst**. Parts of the USB and DSP code come from [NB Recorder](https://github.com/wanan522z/NBRecorder) by wanan522z (晚安). Xiaomi Camera and Xiaomi HyperOS inspired aspects of the interface. This independent project has no official Xiaomi affiliation, authorization or endorsement. [Acknowledgements](ACKNOWLEDGEMENTS.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)
