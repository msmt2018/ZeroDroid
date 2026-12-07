# ZeroDroid 技术文档

本目录定义 ZeroDroid 的 ARM64 Guest VM、通用 ACK/GKI Kernel、多版本 Android GSI、虚拟设备、固件导入、Host/Guest 桥接、安全隔离和开发路线。

> 当前路线为非 QEMU 的硬件虚拟化 Android Guest VM。Guest 运行 ACK/GKI Kernel 和 Android GSI。设计文档不代表功能已经实现；以源码、CI 和目标真机测试为准。

## 文档索引

1. [项目目标与范围](01-project-goals.md)
2. [Android 虚拟化概念](02-virtualization-concepts.md)
3. [总体软件架构](03-system-architecture.md)
4. [宿主硬件发现与自适应资源](04-host-discovery-adaptive.md)
5. [虚拟硬件平台与 ABI](05-virtual-hardware.md)
6. [Guest Kernel 与启动链](06-guest-kernel-boot.md)
7. [GSI、镜像与分区](07-gsi-images-partitions.md)
8. [Vendor HAL 与 VINTF](08-vendor-hal-vintf.md)
9. [图形与显示系统](09-graphics-display.md)
10. [Host/Guest 设备桥接](10-device-bridges.md)
11. [安全模型与隔离](11-security-isolation.md)
12. [VM 完整生命周期](12-vm-lifecycle.md)
13. [兼容性与测试](13-compatibility-testing.md)
14. [Native 构建与第三方依赖](14-native-build-dependencies.md)
15. [开发路线与风险](15-roadmap-risks.md)
16. [术语表](16-glossary.md)
17. [Android Guest 完整启动条件清单](17-guest-boot-prerequisites.md)
18. [工程架构与技术选型总规范](18-engineering-architecture-and-technology-selection.md)
19. [Android App、应用框架与 Runtime](19-android-app-framework-and-runtime.md)
20. [Native Core、JNI 与虚拟化 Backend](20-native-core-jni-and-backend.md)
21. [镜像仓库、分区引擎与 Guest Profile](21-image-storage-and-guest-profile-framework.md)
22. [虚拟硬件与设备模型](22-virtual-hardware-and-device-frameworks.md)
23. [Guest Platform：Kernel、HAL、Framework 与图形](23-guest-platform-kernel-hal-graphics.md)
24. [安全、资源管理与 Host/Guest 桥接](24-security-resource-and-device-bridge-framework.md)
25. [构建、CI、测试与可观测性](25-build-ci-testing-observability.md)
26. [ROM 家族兼容性架构](26-rom-family-compatibility-architecture.md)
27. [虚拟手机硬件模型、固件材料与完整启动链](27-physical-device-model-firmware-and-boot-chain.md)
28. [厂商扩展、专有 HAL 与系统服务适配框架](28-vendor-extension-and-proprietary-service-adaptation.md)
29. [ROM 导入、OTA 解析与分区转换流水线](29-rom-ingestion-ota-and-partition-transformation.md)
30. [Host 虚拟化能力门控、权限与后端选择](30-host-virtualization-and-capability-gating.md)
31. [跨层 API、JNI、C ABI 与 Backend 接口契约](31-cross-layer-api-and-abi-contracts.md)
32. [VM、ROM、Guest Profile 与虚拟硬件数据结构规范](32-versioned-data-schemas-and-manifests.md)
33. [Runtime 状态机、事件流与统一错误模型](33-runtime-state-events-and-error-model.md)
34. [机器可读 Schema 与契约验证](34-machine-readable-schemas-and-validation.md)
35. [Native Core 首轮源码实现与依赖接入状态](35-native-core-implementation.md)
36. [通用 GKI Guest Kernel 与多版本 Android GSI 虚拟机](36-native-arm64-firmware-compatibility-runtime.md)

## 当前设计基线

- Guest Kernel 使用 ARM64 ACK/GKI，Guest System 使用 Android GSI，Guest Vendor/HAL 与虚拟设备匹配。
- 同一 Guest Kernel family 可以运行多个受支持 Android GSI，兼容性由官方 KMI/平台矩阵及 ZeroDroid 测试共同决定。
- Android 9–17 优先 GSI/Treble/GKI；Android 5.0–8.1 需独立 legacy 路径。
- **禁止使用 QEMU 的任何模式或回退路径。**
- Backend 必须是真实硬件虚拟化且非 QEMU；无可用权限或接口时明确 UNSUPPORTED。
- 区分设计目标、源码实现、CI 构建、模拟测试和真机验证。
