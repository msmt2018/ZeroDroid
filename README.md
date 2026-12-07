# ZeroDroid

ZeroDroid 是面向 Android 宿主的 ARM64 硬件虚拟化 Android VM 项目。Guest 使用可复用的 Android Common Kernel / GKI 内核，并在其上启动不同版本的 Android GSI；在 Kernel/KMI、VINTF、Guest Vendor 和虚拟设备兼容矩阵允许的范围内，同一套 Guest Kernel 平台可以运行多个 Android System 镜像。

**严禁使用 QEMU 的任何模式或回退路径。** 项目采用非 QEMU 的硬件虚拟化 VMM/backend；具体 KVM/平台虚拟化能力必须按宿主设备、权限和系统接口验证。

GSI 是 Generic System Image，GKI 是 Generic Kernel Image，两者不是同一个镜像。Android 9–17 以 GSI/Treble + GKI/ACK 路径为主；Android 5.0–8.1 需要独立 legacy 兼容方案，不能宣称一个现代 GKI 无条件覆盖全部版本。

当前项目仍处于 Native Core、镜像解析和虚拟化基础建设阶段。设计目标不代表 Guest Kernel、VMM、GPU、音频或完整 Android GSI 已经在真机启动。

## Technical Documentation

架构、GKI/GSI 兼容矩阵、Guest Kernel、虚拟设备、镜像导入、Native Core、宿主能力门控和测试规范见 [docs](docs/README.md)。当前执行架构以 [通用 GKI Guest Kernel 与多版本 Android GSI 虚拟机](docs/36-native-arm64-firmware-compatibility-runtime.md) 为准。
