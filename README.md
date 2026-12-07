# ZeroDroid

ZeroDroid 是面向 Android 5.0–17 固件的 **Native ARM64 用户态兼容运行时**。目标是在宿主 ARM64 CPU 上原生执行固件程序，并通过 syscall compatibility engine、Binder userspace broker、EGL/GLES graphics bridge、audio compatibility layer 和 firmware importer 适配不同 Android 版本。

**运行核心严禁使用 QEMU 的任何模式或回退路径。** 当前路线不启动固件 Guest Kernel；导入器解析 boot 镜像中的 ramdisk/init 配置并生成声明式服务启动计划。项目当前仍处于 Native Core 与镜像解析基础建设阶段，不能将设计目标视为已实现的固件运行能力。

## Technical Documentation

架构、固件导入、Android 版本兼容矩阵、系统调用引擎、Binder、图形/音频桥接、安全模型和开发路线见 [docs](docs/README.md)。当前执行架构以 [Native ARM64 firmware compatibility runtime](docs/36-native-arm64-firmware-compatibility-runtime.md) 为准；旧 Guest Kernel/Hypervisor 设计文档仅作为历史背景。
