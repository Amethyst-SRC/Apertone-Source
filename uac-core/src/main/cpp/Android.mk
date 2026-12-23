# Open Camera ??USB ???????????dk-build??#
# ??libusb 1.0.27??inux_usbfs ?????? usb_audio.cpp ???????libusbaudio.so??# ??ndk-build ?????CMake????????NDK r27c????????CMake ?????# ndk-build ??NDK ??? make/ninja???????????#
# ????????#   Java UsbDeviceConnection.getFileDescriptor()
#     ??libusb_wrap_sys_device()
#     ???????UAC1/UAC2 ???????SET_CUR ???????claim + alt setting
#     ??isochronous IN ? 12 URB ???????16-bit PCM ??????
# ??AudioFlinger / audioserver / USB Audio HAL / snd-usb-audio ?????
LOCAL_PATH := $(call my-dir)

# ---------------------------------------------------------------- libusb
include $(CLEAR_VARS)
LOCAL_MODULE := usbaudio
LOCAL_SRC_FILES := \
    usb_audio.cpp \
    wav_writer.cpp \
    mp4_remux.cpp \
    ../../../../third_party/libusb-1.0.27/libusb/core.c \
    ../../../../third_party/libusb-1.0.27/libusb/descriptor.c \
    ../../../../third_party/libusb-1.0.27/libusb/hotplug.c \
    ../../../../third_party/libusb-1.0.27/libusb/io.c \
    ../../../../third_party/libusb-1.0.27/libusb/strerror.c \
    ../../../../third_party/libusb-1.0.27/libusb/sync.c \
    ../../../../third_party/libusb-1.0.27/libusb/os/linux_usbfs.c \
    ../../../../third_party/libusb-1.0.27/libusb/os/events_posix.c \
    ../../../../third_party/libusb-1.0.27/libusb/os/threads_posix.c

LOCAL_C_INCLUDES := \
    $(LOCAL_PATH) \
    $(LOCAL_PATH)/../../../../third_party/libusb-1.0.27/libusb \
    $(LOCAL_PATH)/../../../../third_party/libusb-1.0.27 \
    $(LOCAL_PATH)/../../../../third_party/libusb-1.0.27/libusb/os

# libusb ????????autoconf ???????HAVE_CONFIG_H????????? config.h ???
LOCAL_CFLAGS := -DHAVE_CONFIG_H -DPLATFORM_POSIX -DOS_LINUX -std=gnu11
LOCAL_CFLAGS += -Wno-unused-parameter -Wno-sign-compare -Wno-implicit-function-declaration
LOCAL_CPPFLAGS := -std=c++17 -O2
LOCAL_CPP_FEATURES := exceptions
LOCAL_LDLIBS := -llog -landroid
LOCAL_STATIC_LIBRARIES :=

# ---- 16 KB page support（Android 15+ 的 16 KB 页设备必需）------------------
# NDK r27 的默认 max-page-size 仍是 4 KB（readelf -l 里 LOAD 的 Align=0x1000），
# 这种 .so 在 16 KB 页内核上无法 mmap 直接加载，会走 "兼容模式"（4 KB 段被拷到 4 KB 对齐的
# 匿名内存），既慢又有被 ROM 拒绝加载的风险。链接期把段对齐抬到 16 KB 即可，
# 与机型无关、与 Android 版本无关：
#   Align=0x4000 的 .so 在 4 KB 页设备上同样可以正常加载（向下兼容）。
LOCAL_LDFLAGS += -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384

include $(BUILD_SHARED_LIBRARY)

