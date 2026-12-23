# USB capture core

Amethyst's Audio_Drive / OPEN_AC module contains the Java entry points, USB host bridge, native audio capture, WAV writer and MP4 remux code. Its Android.mk compiles selected [libusb](../third_party/libusb-1.0.27) sources into libusbaudio. The camera project also uses a separate nb-uac module. [Build instructions](../docs/BUILD.md) · [Source notices](../THIRD_PARTY_NOTICES.md)
