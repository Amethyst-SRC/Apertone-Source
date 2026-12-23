# Reading the capture path

Start at the [Android project](../projects/06-miuiui-recorder). Source directories with both historical spellings `miuicam` and `muicam` are intentional. Follow the Java package declaration. Keep storage keys, package IDs and native library names stable.

| Question | Entry points | What to check |
| --- | --- | --- |
| Which camera owns the session? | MainActivity, RecorderEngine | Lifecycle, lens capability, focus and exposure state |
| How does a USB take start? | RecordingAudio, UsbSession, NativeUsb, usb_capture.cpp | Permission, format negotiation, device ownership and fallback |
| Where is the other USB core? | UacCapture, io.uac.core, usb_audio.cpp | Android USB descriptor, libusb and WAV/remux boundaries |
| How does sound line up with frames? | PcmTimeline.Clock, PcmTimeline, PcmMp4, Mp4TrackDurations | Start and stop limits, pause spans, PCM frame count, gap handling and final durations |
| Where are effects and meters? | TakeEffects, VideoAudioFx, AudioInputMeter, nb-dsp | PCM processing and separate peak, true-peak and short-term loudness readings |
| How does the same grade reach the output? | CubeLut, LutLibrary, LutEffect, ProFilter, lut_preview_frag.glsl | Table order, interpolation, strength, take snapshot, texture limits and still processing |
| Which watermarks reach the file? | PhotoStamp, VideoStamp, StampLayout, StampOverlay | Distinguish the settings sample from enabled capture. Test empty content, orientation and opacity |

The application uses Java with C and C++ through JNI. No precompiled device shared libraries are tracked. The USB modules build separate libraries. Treat their ownership and upstream notices separately.

[Viewfinder conventions](../projects/06-miuiui-recorder/DESIGN.md) · [Using and testing LUTs](../projects/06-miuiui-recorder/docs/07_PRO_LUT.md) · [Attribution](../THIRD_PARTY_NOTICES.md)
