# Third-party notices and distribution status

**Distribution rights under review.** The project has no blanket license. The intended direction is a free, community-maintained release once the outstanding rights are resolved. Keep original copyright and license notices with each component. Access to this repository does not grant permission to redistribute the combined work.

## Source and ports

The [NB Recorder source revision](https://github.com/wanan522z/NBRecorder/tree/492ec7b62e4bb61f4f0b6c209bd713e778ba56f5) by wanan522z (晚安) matches the head checked during packaging. We found no project-level source license. Its notices for LAME and libFLAC concern those components. Neither codec is built from NB Recorder by these modules. Permission for modified and unmodified source and compiled distribution remains unresolved.

The comparison covers the Java DSP sources under nbrecorder and the Java and C++ USB sources in nb-uac. File identity and same-name comparisons are evidence of provenance, not a legal conclusion.

- **Byte-identical (9)** · `Biquad.java`, `LimiterWave.java`, `LiveFxProcessor.java`, `LoudnessMeter.java`, `PcmProcessor.java`, `PeakLimiter.java`, `SignalAnalyzer.java`, `TruePeak.java`, `VoiceGate.java`
- **Modified relative to the same upstream file (8)** · `FxConfig.java`, `FxProcessor.java`, `SpectralDenoiser.java`, `usb_capture.cpp`, `NativeUsb.java`, `Uac1SampleRate.java`, `UacDescriptors.java`, `UsbSession.java`
- **No upstream file of that name found, authorship unassigned (4)** · `UsbConfiguration.java`, `UsbOpenGate.java`, `UsbProduct.java`, `UsbSelection.java`

The separate [uac-core](uac-core) is the project author's Audio_Drive / OPEN_AC work. It compiles selected libusb sources. The nb-uac transport is built from adapted upstream sources. Both ship as JNI libraries.

## Dependencies, algorithms and assets

| Component | Use and origin | Terms or reference |
| --- | --- | --- |
| [libusb 1.0.27](https://github.com/libusb/libusb/tree/v1.0.27) · libusb contributors | Android USB access compiled into libusbaudio. The 47 vendored files matched the upstream release | [LGPL 2.1 or later](third_party/libusb-1.0.27/COPYING). Review source and relinking obligations before binary redistribution |
| [ZXing Core 3.5.3](https://github.com/zxing/zxing) · ZXing authors | Local QR decoding, Gradle dependency | [Apache 2.0](projects/06-miuiui-recorder/app/src/main/assets/licenses/ZXing.txt) |
| [FidelityFX FSR](https://github.com/GPUOpen-Effects/FidelityFX-FSR) · Advanced Micro Devices | RCAS adaptation for optional luminance sharpening at 60 fps | [MIT notice](projects/06-miuiui-recorder/app/src/main/assets/licenses/FidelityFX-FSR.txt). This describes sharpening only |
| [Oxanium](https://github.com/sevmeyer/oxanium) · Oxanium Project Authors | Viewfinder numerals and watermark text | [SIL OFL 1.1](projects/06-miuiui-recorder/app/src/main/assets/fonts/Oxanium-OFL.txt) |
| [Audio EQ Cookbook](https://www.w3.org/TR/audio-eq-cookbook/) · Robert Bristow-Johnson | Biquad coefficient formulas | Mathematical reference |
| [ITU-R BS.1770](https://www.itu.int/rec/R-REC-BS.1770/en) · ITU-R | K-weighting for loudness analysis | Measurement reference, no certification claim |
| [Open Camera](https://opencamera.org.uk/help.html) | Microphone source choices | Feature reference |
| Xiaomi Camera and Xiaomi HyperOS | UI inspiration | [Independent project statement](ACKNOWLEDGEMENTS.md) |

Build tooling includes the [Gradle wrapper](https://github.com/gradle/gradle/blob/v8.13.0/LICENSE), Android Gradle Plugin, Android SDK, NDK, CMake and JDK 17. FFmpeg is optional for host verification. Tool installation is separate from app dependencies.

## Image and sound assets

- **Classic and Natural**. The two 33³ source tables match [V-Log-Alchemy by shenmintao](https://github.com/shenmintao/V-Log-Alchemy/tree/e51ba9a23458ff5c316f630b860eb0201139d126/Luts/Leica). The upstream project includes an [Apache 2.0 license](docs/licenses/V-Log-Alchemy-Apache-2.0.txt). The camera project quantized the RGB components to 8 bits and rearranged the data as 1089 × 33 PNG textures, lut_classic.png and lut_natural.png. All 35,937 samples in each texture match the conversion. The debug comparison data relates to those tables. No camera manufacturer endorsement is implied.
- **Pro presets**. Amethyst describes the built-in preset looks as custom work inspired by Xiaomi Camera. The project renders effect cards from a common illustration supplied by Amethyst. The original 64³ table is an identity transform. The other twelve tables are stored separately from the illustration. A user's imported LUT library is never part of this snapshot.
- **Shutter sounds**. The film, soft, standard and bright WAV files first appear between the m48 and m49 source snapshots. Each contains 3,360 mono PCM samples at 24 kHz. The four current files match those in m49. The historical project files do not establish authorship or a redistribution license.

## Before public distribution

Resolve permission for the NB Recorder source port and the shutter sounds. Retain the notices for each dependency. Review asset provenance, libusb distribution terms and the diagnostic entry points. A source snapshot includes no APK. The maintainers have not selected an overall project license.
