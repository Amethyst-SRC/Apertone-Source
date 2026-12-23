/* config.h — libusb 1.0.27 在 Android/bionic 上的构建配置
 * 由 Audio_Drive 工程手工维护，替代 autoconf 生成的 config.h。
 * 只定义 libusb 实际会读到、且 bionic 确实提供的特性。
 */
#ifndef AUDIO_DRIVE_LIBUSB_CONFIG_H
#define AUDIO_DRIVE_LIBUSB_CONFIG_H

#define _GNU_SOURCE 1

/* ---- 时间 / 系统头 ---- */
#define HAVE_SYS_TIME_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_SYS_IOCTL_H 1
#define HAVE_SYS_SYSMACROS_H 1
#define HAVE_CLOCK_GETTIME 1
#define HAVE_STRUCT_TIMESPEC 1
#define HAVE_NFDS_T 1

/* bionic 有 eventfd / timerfd，libusb 的 posix 事件后端用它做唤醒和超时 */
#define HAVE_EVENTFD 1
#define HAVE_TIMERFD 1
#define HAVE_OS_TIMER 1
#define HAVE_PIPE 1

/* bionic: pthread_condattr_setclock 自 API 21 起可用，可让条件变量走单调时钟 */
#define HAVE_PTHREAD_CONDATTR_SETCLOCK 1

/* 打开 libusb 内部日志（级别由 libusb_set_option(LIBUSB_OPTION_LOG_LEVEL) 控制） */
#define ENABLE_LOGGING 1

/* libusbi.h 直接使用这两个宏（autoconf 由 configure 生成，这里手工给出） */
#define DEFAULT_VISIBILITY __attribute__((visibility("default")))
#define PRINTF_FORMAT(a, b) __attribute__((format(printf, a, b)))
#define PRINTF_FORMAT_ATTR(a, b) __attribute__((format(printf, a, b)))

#endif /* AUDIO_DRIVE_LIBUSB_CONFIG_H */
