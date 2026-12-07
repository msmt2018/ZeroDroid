# ZeroDroid 技术文档

本目录定义 ZeroDroid 的产品目标、运行时架构、固件导入、Android 版本兼容、宿主能力管理、图形与音频桥接、安全隔离和开发路线。

> 当前执行路线为 Native ARM64 固件用户态兼容运行时。历史 Guest Kernel/Hypervisor 文档保留为背景资料，不再作为当前核心实现路线。设计文档不代表功能已经实现；以源码、CI 和目标真机测试为准。

## 文档索引

1. [项目目标与范围](01-project-goals.md)
2. [Android 虚拟化概念（历史背景）](02-virtualization-concepts.md)
3. [总体软件架构（历史方案，需按新路线解释）](03-system-architecture.md)
4. [宿主硬件发现与自适应资源](04-host-discovery-adaptive.md)
5. [虚拟硬件平台与 ABI（历史方案）](05-virtual-hardware.md)
6. [Guest Kernel 与启动链（历史方案）](06-guest-kernel-boot.md)
7. [GSI、镜像与分区](07-gsi-images-partitions.md)
8. [Vendor HAL 与 VINTF](08-vendor-hal-vintf.md)
9. [图形与显示系统](09-graphics-display.md)
10. [Host/Guest 设备桥接](10-device-bridges.md)
11. [安全模型与隔离](11-security-isolation.md)
12. [VM 完整生命周期（历史方案）](12-vm-lifecycle.md)
13. [兼容性与测试](13-compatibility-testing.md)
14. [Native 构建与第三方依赖](14-native-build-dependencies.md)
15. [开发路线与风险](15-roadmap-risks.md)
16. [术语表](16-glossary.md)
17. [Android Guest 完整启动条件清单（历史方案）](17-guest-boot-prerequisites.md)
18. [工程架构与技术选型总规范](18-engineering-architecture-and-technology-selection.md)
19. [Android App、应用框架与 Runtime](19-android-app-framework-and-runtime.md)
20. [Native Core、JNI 与运行时接口](20-native-core-jni-and-backend.md)
21. [镜像存储、分区引擎与固件 Profile](21-image-storage-and-guest-profile-framework.md)
22. [虚拟硬件与设备模型（历史方案）](22-virtual-hardware-and-device-frameworks.md)
23. [Guest Platform（历史方案）](23-guest-platform-kernel-hal-graphics.md)
24. [安全、资源管理与 Host 桥接](24-security-resource-and-device-bridge-framework.md)
25. [构建、CI、测试与可观测性](25-build-ci-testing-observability.md)
26. [ROM 家族兼容性架构](26-rom-family-compatibility-architecture.md)
27. [固件材料与启动链](27-physical-device-model-firmware-and-boot-chain.md)
28. [厂商扩展与专有服务适配](28-vendor-extension-and-proprietary-service-adaptation.md)
29. [ROM 导入、OTA 解析与分区转换](29-rom-ingestion-ota-and-partition-transformation.md)
30. [宿主能力与权限门控](30-host-virtualization-and-capability-gating.md)
31. [跨层 API、JNI 与 C ABI](31-cross-layer-api-and-abi-contracts.md)
32. [版本化数据结构与 Manifest](32-versioned-data-schemas-and-manifests.md)
33. [Runtime 状态机、事件流与错误模型](33-runtime-state-events-and-error-model.md)
34. [机器可读 Schema 与契约验证](34-machine-readable-schemas-and-validation.md)
35. [Native Core 首轮源码实现状态](35-native-core-implementation.md)
36. [Native ARM64 固件用户态兼容运行时](36-native-arm64-firmware-compatibility-runtime.md)

## 当前设计基线

- 固件 ARM64 用户态程序由宿主 ARM64 CPU 原生执行，不进行 CPU 指令集模拟。
- 当前核心路线不启动 Guest Kernel；从 boot 镜像提取 ramdisk/init 配置并生成声明式启动计划。
- **严禁使用 QEMU 的任何模式或回退路径。**
- syscall、Binder、GLES/EGL、Audio HAL/policy 必须各自有独立兼容模块和按 Android 版本维护的 profile。
- LD_PRELOAD 只处理动态链接符号层，不替代 syscall interception。
- 所有能力区分设计目标、源码实现、CI 构建、模拟测试和真机验证。
