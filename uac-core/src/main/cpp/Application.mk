# ndk-build 应用级配置（USB 音频旁路）
#
# APP_PLATFORM 只要不低于 minSdk（23）；24 能拿到更完整的 libc 符号（eventfd/timerfd 相关
# 头文件），同时仍然兼容 minSdk 23 的设备（NDK 会按 minSdk 打 API 级别标记）。
APP_PLATFORM := android-23
APP_ABI := arm64-v8a armeabi-v7a
# 静态链接 libc++，避免额外往 APK 里塞 libc++_shared.so
APP_STL := c++_static
APP_OPTIM := release
APP_CPPFLAGS := -fno-rtti
# 去掉调试符号，控制 .so 体积
APP_STRIP_MODE := --strip-unneeded
