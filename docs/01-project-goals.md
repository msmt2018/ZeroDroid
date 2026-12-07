# 01. 项目目标与范围

## 项目定位

ZeroDroid 是运行在 Android 宿主上的 ARM64 硬件虚拟化 Android VM。Guest 使用可复用的 Android Common Kernel / GKI 内核，并在其上启动 Android GSI。核心目标是在兼容矩阵允许的范围内，让同一套 Guest Kernel/虚拟设备平台运行不同 Android 版本的 System 镜像。

**GSI 与 GKI 不同：** GSI 是 Android Generic System Image，GKI 是 Generic Kernel Image。ZeroDroid 的 Guest Kernel 优先采用 ARM64 ACK/GKI；Guest System 使用 Android GSI；Guest Vendor 则由 ZeroDroid 的虚拟设备 HAL/VINTF 方案提供或适配。

**禁止使用 QEMU 的任何模式或回退路径。** 使用真实硬件虚拟化能力和非 QEMU VMM/backend。候选后端需按宿主设备的 KVM/平台虚拟化接口、权限、EL2 能力和设备模型逐项验证。

## 核心目标

- 构建一套可复用的 ARM64 Guest Kernel（优先 ACK/GKI）和虚拟设备驱动配置。
- 让同一个受支持的 Guest Kernel family 启动多个 Android GSI 版本；按官方 KMI/平台兼容矩阵验证，不宣称跨所有版本无条件兼容。
- 提供稳定的 ARM64 虚拟 CPU、内存、块设备、网络、控制台、输入、图形和音频设备。
- 导入并解析 GSI、boot、vendor_boot、init_boot、super、LP metadata、AVB 和相关分区。
- 为每个 GSI 生成 Kernel/GSI/Vendor/VINTF compatibility report 和 Guest Boot Profile。
- 提供 Guest Binder driver、servicemanager、HAL、Android Framework 和 System Server 的真实启动环境。
- 为每个 VM 提供独立磁盘、userdata、密钥、设备身份、运行状态和资源预算。
- 对后端、权限、内核、模块或 GSI 不兼容明确失败，不伪造启动成功。

## Android 版本范围

- Android 9–17：以 GSI/Treble + GKI/ACK 兼容路径为主，按 kernel release、KMI、VINTF、HAL、boot layout 建立矩阵。
- Android 5.0–8.1：属于 legacy Android 路径，不能假定支持现代 GSI/GKI；若继续覆盖，需要独立 legacy kernel/system profile。
- 同一 Kernel binary 是否可运行不同 GSI，取决于 AOSP 对应 Kernel release 的支持范围及 ZeroDroid 虚拟 Vendor 实现，并非仅凭“GSI”名称即可保证。

## 非目标与硬约束

- 不使用 QEMU user-mode、system-mode、TCG、KVM accelerator 或任何 QEMU fallback。
- 不把 proot/chroot/container 当作完整 Android VM。
- 不把 GSI 当成完整 bootable device image。
- 不直接把宿主手机的真实 Vendor 分区复制为通用 Guest Vendor。
- 不默认关闭 SELinux/AVB 或要求 Root 作为唯一方案。
- 不承诺任意 Android GSI 可启动；必须通过兼容检查和端到端测试。

## 成功标准

指定 Host + Backend + Guest Kernel + GSI + Guest Vendor Profile 组合必须完成：真实硬件虚拟化启动、Guest Kernel/init、Binder、HAL、Zygote、System Server、SurfaceFlinger、Launcher、应用安装运行、userdata 持久化、重启关机及 Host/Guest 隔离测试。另需证明同一 Guest Kernel family 能启动多个目标 Android GSI。
