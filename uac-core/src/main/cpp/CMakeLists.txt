# uac-core — 备用 CMake 构建（Gradle 默认走 ndk-build，见 ./Android.mk）
#
# 把 libusb 1.0.27（linux_usbfs 后端）与 usb_audio.cpp / wav_writer.cpp / mp4_remux.cpp
# 一起编成 libusbaudio.so。
#
# 数据路径：Java UsbDeviceConnection.getFileDescriptor()
#           → libusb_wrap_sys_device() → 自解析 UAC1/UAC2 描述符
#           → SET_CUR 采样率 → iso IN URB 环 → 环形缓冲
# 与 AudioFlinger / audioserver / USB Audio HAL / snd-usb-audio 无关。
cmake_minimum_required(VERSION 3.22.1)
project(usbaudio C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# ------------------------------------------------------------------ libusb
# 只编录音/控制传输需要的 9 个源文件（与 Audio_Drive 验证过的集合一致）
set(LIBUSB_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/libusb-1.0.27)

add_library(usbaudio SHARED
        usb_audio.cpp
        wav_writer.cpp
        mp4_remux.cpp
        ${LIBUSB_DIR}/libusb/core.c
        ${LIBUSB_DIR}/libusb/descriptor.c
        ${LIBUSB_DIR}/libusb/hotplug.c
        ${LIBUSB_DIR}/libusb/io.c
        ${LIBUSB_DIR}/libusb/strerror.c
        ${LIBUSB_DIR}/libusb/sync.c
        ${LIBUSB_DIR}/libusb/os/linux_usbfs.c
        ${LIBUSB_DIR}/libusb/os/events_posix.c
        ${LIBUSB_DIR}/libusb/os/threads_posix.c)

target_include_directories(usbaudio PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}                 # config.h
        ${LIBUSB_DIR}/libusb
        ${LIBUSB_DIR}
        ${LIBUSB_DIR}/libusb/os)

# libusb 的源文件是纯 C；用 HAVE_CONFIG_H + 我们的 config.h 替代 autoconf
set_source_files_properties(
        ${LIBUSB_DIR}/libusb/core.c
        ${LIBUSB_DIR}/libusb/descriptor.c
        ${LIBUSB_DIR}/libusb/hotplug.c
        ${LIBUSB_DIR}/libusb/io.c
        ${LIBUSB_DIR}/libusb/strerror.c
        ${LIBUSB_DIR}/libusb/sync.c
        ${LIBUSB_DIR}/libusb/os/linux_usbfs.c
        ${LIBUSB_DIR}/libusb/os/events_posix.c
        ${LIBUSB_DIR}/libusb/os/threads_posix.c
        PROPERTIES COMPILE_DEFINITIONS "HAVE_CONFIG_H;PLATFORM_POSIX;OS_LINUX"
                   COMPILE_OPTIONS "-Wno-unused-parameter;-Wno-sign-compare")

target_compile_definitions(usbaudio PRIVATE HAVE_CONFIG_H PLATFORM_POSIX OS_LINUX)

target_link_libraries(usbaudio log android)
target_link_options(usbaudio PRIVATE -static-libstdc++)
