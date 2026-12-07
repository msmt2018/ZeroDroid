# 36. 通用 GKI Guest Kernel 与多版本 Android GSI 虚拟机

## 1. 架构裁定

ZeroDroid 的核心是 **ARM64 硬件虚拟化 Android Guest VM**。Guest 内运行 Linux/Android Kernel；Guest Kernel 启动 Android init、Binder、HAL、Framework、System Server 和应用运行时。Android 系统版本通过替换/导入 GSI System 镜像来切换，而不是为每个 Android 版本重新模拟一台 CPU。

**目标：一套可复用的虚拟化 Guest Kernel 平台，在内核兼容矩阵覆盖范围内运行多个 Android 版本的 GSI。**

- Guest CPU：ARM64 虚拟 CPU，使用宿主硬件虚拟化能力；不进行 QEMU CPU 指令模拟。
- Guest Kernel：优先使用 AOSP Android Common Kernel (ACK) / GKI ARM64 内核，构建为 Guest 可启动镜像。
- Guest System：导入 Android GSI（system/system_ext/product 等分区），每个 VM 实例有独立 system/vendor/data 镜像组合。
- Guest Vendor：使用 ZeroDroid 自己提供的虚拟设备 Vendor 实现和 HAL，或经过适配的兼容 Vendor image；不直接把宿主手机的真实 vendor 分区当成通用 Guest Vendor。
- VMM：通过非 QEMU 的硬件虚拟化 VMM/backend 启动 Guest。KVM/crosvm 或平台虚拟化服务可作为候选，最终取决于宿主权限、内核接口、EL2 所有权、设备模型和真机验证。
- **禁止 QEMU 的任何模式、版本、加速器、user-mode/system-mode 以及回退路径。** 不允许以 QEMU 承载 Guest Kernel，也不允许 QEMU TCG 软件 CPU 模拟。
- Native C++/Rust 负责 VM 管理、镜像解析、设备模型/桥接和启动编排；不是用用户态 syscall hook 取代 Guest Kernel。

本架构是完整 Guest Kernel VM，不是 proot/chroot/container，也不是仅运行固件 ELF 的用户态兼容环境。

## 2. GSI、GKI 与 Guest Kernel 的关系

三个概念不能混用：

- **GSI (Generic System Image)**：Android 通用 System 软件镜像，主要包含 Android Framework 和通用系统组件。
- **GKI (Generic Kernel Image)**：Android 通用内核镜像，基于 Android Common Kernel，分离通用核心与厂商模块，并维护受约束的 KMI。
- **Guest Kernel**：实际在 ZeroDroid VM 中启动的内核实例。目标是使用可复用的 GKI/ACK 内核构建产物。

一个 Guest Kernel 可以启动多个 Android GSI，但不是无条件兼容所有 Android 版本。必须满足：
1. 该 GKI/ACK 分支官方支持目标 Android platform release。
2. Kernel config、KMI、内核模块、启动参数和 initramfs 匹配。
3. Guest 虚拟设备驱动与对应内核配置匹配。
4. Guest Vendor、VINTF、HAL 与 GSI 版本兼容。
5. 分区布局、动态分区、AVB、boot/vendor_boot/init_boot 格式和 first-stage init 启动条件满足。

AOSP GKI 的 KMI 由 Android release 与 kernel version 共同确定；KMI 不在不同 GKI kernel branch 之间自动兼容。不能把 Android 15 的 6.6 GKI 和 Android 14 的 6.1 GKI 当作可随意互换的同一内核 ABI。

Android 9 起 GSI/Treble 是主要通用系统镜像路径。Android 5.0–8.1 属于较早的非 GSI/Treble 体系，不能承诺直接用现代 GKI 启动；若要覆盖这些版本，需要单独的 legacy kernel/system profile，或者明确列为不支持范围。

## 3. 总体架构

```text
Android Host App
  └─ VM Manager / Foreground Service
       └─ JNI + C ABI
            └─ ZeroDroid Native Core (C++)
                 ├─ VM lifecycle / scheduler
                 ├─ backend interface (NO QEMU)
                 ├─ virtual machine configuration
                 ├─ device model / VirtIO devices
                 ├─ console / event / metrics
                 └─ Host capability & permission gate
                          |
                  Hardware virtualization
                  KVM / platform VMM backend
                          |
                ARM64 Guest Virtual Machine
                 ├─ Generic GKI / ACK Kernel
                 ├─ Generic + vendor ramdisk
                 ├─ Android init / SELinux
                 ├─ Binder kernel driver
                 ├─ Guest HAL / VINTF
                 ├─ Android Framework
                 └─ System Server / Zygote
                          |
                  Android GSI partitions
                 system / system_ext / product
                 vendor / odm / data / metadata

Rust Image & Firmware Pipeline
  ├─ sparse / raw image parser
  ├─ boot / vendor_boot / init_boot parser
  ├─ super / LP metadata parser
  ├─ AVB metadata verifier
  ├─ GSI / VINTF / build fingerprint inspector
  └─ Guest Boot Profile + compatibility report
```

## 4. Guest Kernel 策略

### 4.1 以一套通用内核覆盖多个 GSI

- 选定 ARM64 ACK/GKI kernel family，建立固定的 kernel config、toolchain、KMI 和虚拟设备驱动集合。
- 将 Guest 通用内核与 ZeroDroid 虚拟设备驱动一起构建，形成可版本化的 Guest Kernel release。
- 对每个 Android GSI 建立 compatibility manifest：Android release/API、required kernel features、VINTF level、vendor interface、filesystem、AVB、boot header、required modules。
- 启动前执行矩阵匹配；只有官方支持和 ZeroDroid 实测通过的组合才标记 compatible。
- 内核尽量保持不变，通过替换 GSI system-side 分区运行多个版本；当 GSI 需要新 kernel feature/KMI 时，升级 Guest Kernel family，而不是伪造兼容。

### 4.2 Kernel family 不能无限向前/向后兼容

Android GKI 具有受支持版本范围，而不是跨全部 Android release 的通用 ABI。Android 17 官方兼容矩阵包含多个较早 GKI kernel family，但旧分支会在后续 QPR 中停止支持。ZeroDroid 应维护显式矩阵，不应仅按 Android major version 猜测。

### 4.3 Android 5.0–8.1 legacy profile

- 这些系统早于 GSI/Treble 成为标准通用升级路径。
- 需要 legacy boot image parser、legacy initramfs、独立 kernel config 和 system/vendor 配套方案。
- 不承诺同一套 GKI Kernel 能直接启动 Android 5.0–8.1。
- 若目标必须覆盖 5.0–17，应将 legacy Android 和 GSI Android 9–17 分成两个启动兼容域，共用 VM manager、镜像存储、设备模型和 UI，但不强行共用一个 Kernel binary。

## 5. Guest Vendor 与虚拟设备

GSI 不是完整设备固件。ZeroDroid 必须提供与虚拟硬件匹配的 Guest Vendor 层：

- VINTF manifest/matrix 与 HAL service。
- 虚拟化电源、显示、输入、音频、图形、网络、传感器、存储和时间设备。
- VirtIO block/net/console/input/gpu/sound 等设备（具体设备需按 Guest Kernel 与 VMM 支持情况选型）。
- Binder IPC 使用 Guest Kernel Binder 驱动和 Guest servicemanager；宿主与 Guest Binder 域隔离，跨边界通过受控 bridge/vsock/shared memory。
- Graphics 使用虚拟 GPU 协议/后端桥接，评估 gfxstream/Venus 或受支持的 EGL/Vulkan 转发；不能将宿主私有 GPU HAL 直接复制进 Guest。
- Audio 通过虚拟音频设备与 Host audio bridge 转发；Guest 侧运行 Android Audio HAL/Audio Policy。
- Guest 的 init、SELinux、ueventd、servicemanager 和 system_server 在 Guest Kernel 中正常运行，不由 Host userspace daemon 冒充。

## 6. VM Backend 与 QEMU 禁令

Backend 抽象保留硬件虚拟化接口，但不允许 QEMU：

- 候选：Linux KVM + 独立 VMM（例如经适配的 crosvm），或 Android 平台实际开放的虚拟化服务。
- Backend 选择依据：/dev/kvm 与 ioctl 能力、EL2/虚拟化控制权、权限/SELinux、VM 内存映射、IRQ、vCPU、设备模型、GPU/音频通道和设备实测。
- AVF 是否能用于第三方应用，取决于平台 API、系统服务、应用身份和权限；不能假设所有 Android 宿主都开放。
- crosvm 是独立 VMM，不等同于 QEMU，但也不能假设普通 Android App 可直接启动它；必须验证构建、权限和设备模型。
- 无可用硬件虚拟化后端时，VM 启动返回明确 UNSUPPORTED；不得自动回退到 QEMU、TCG 或伪装运行。

## 7. 固件导入和启动链

Importer 只负责解析、验证、组合和生成启动配置，不执行厂商 init 脚本：

1. 识别 boot header、kernel、generic ramdisk、vendor_boot ramdisk fragments、init_boot、DTB、bootconfig。
2. 解析 super、LP metadata、system/vendor/product/system_ext/odm 分区。
3. 识别 GSI 类型、CPU ABI、Android release、API level、VNDK/VINTF、filesystem 和 AVB metadata。
4. 生成 Guest Boot Profile：Kernel release、kernel cmdline、ramdisk、分区映射、设备拓扑、内存/CPU 预算。
5. 运行 Kernel/GSI/Vendor compatibility check。
6. 建立虚拟块设备、网络、控制台、输入、图形、音频和共享通道。
7. 启动 vCPU，等待 Guest init、servicemanager、zygote、system_server 和 Launcher 的健康检查。

## 8. Native Core 与 Rust 模块

| 路径 | 语言 | 职责 |
|---|---|---|
| native-core/vm | C++ | VM 对象、状态机、生命周期 |
| native-core/backend/api | C++ | 统一硬件虚拟化接口 |
| native-core/backend/kvm | C++/Rust | KVM/VMM backend adapter（按最终 VMM 决定） |
| native-core/devices | C++/Rust | VirtIO/虚拟设备模型或 VMM 配置 |
| native-core/bridge | C++ | Host/Guest vsock、共享内存和设备桥 |
| rust/image-format | Rust | Sparse、boot、super、LP、AVB 解析 |
| rust/guest-profile | Rust | GSI、VINTF、kernel compatibility manifest |
| android-runtime | Kotlin | Android API、权限、服务、UI、JNI facade |

## 9. 验收矩阵

每一个 GSI 版本都必须与一个明确 Kernel release 和 Guest Vendor profile 绑定测试：

- Kernel boot / initramfs / first-stage mount。
- Guest Binder driver、servicemanager、HAL service 注册。
- VINTF compatibility check。
- Zygote、System Server、SurfaceFlinger、Launcher 启动。
- Guest display、input、network、audio、GPU。
- Guest reboot/shutdown、userdata persistence、snapshot（若支持）。
- Host/Guest 内存隔离、设备权限、IPC 边界和异常恢复。
- 同一 Kernel family 运行多个 GSI 的回归矩阵。

## 10. 明确不做

- 不使用 QEMU user-mode、system-mode、TCG 或任何 QEMU fallback。
- 不以 syscall hook/LD_PRELOAD 替代 Guest Kernel。
- 不把 GSI 当作完整 bootable device image。
- 不把宿主真实 vendor 分区直接当作所有 GSI 的通用 Guest Vendor。
- 不声称一个 GKI kernel 对 Android 5.0–17 全版本无条件兼容。
- 不在无硬件虚拟化支持时伪造 VM running 状态。

## 11. 官方技术基线

- Android Common Kernels / GKI kernel compatibility: <https://source.android.com/docs/core/architecture/kernel/android-common>
- Generic Kernel Image: <https://source.android.com/docs/core/architecture/kernel/generic-kernel-image>
- Stable KMI: <https://source.android.com/docs/core/architecture/kernel/stable-kmi>
- Generic System Images: <https://source.android.com/docs/core/tests/vts/gsi>
- Partitions overview: <https://source.android.com/docs/core/architecture/partitions>
- Generic boot partition: <https://source.android.com/docs/core/architecture/partitions/generic-boot>
- Vendor boot partitions: <https://source.android.com/docs/core/architecture/partitions/vendor-boot-partitions>

这些官方资料定义平台兼容边界；ZeroDroid 仍需通过自己的 Guest kernel、VMM、虚拟设备和真机矩阵验证。


## 12. Guest Kernel 资源预算与 VM Admission Control

Guest 资源预算必须包含 Kernel 本身。不能只估算 GSI Android userspace，也不能把“Guest RAM 设置为 4 GiB”理解为 4 GiB 全部可供 Android Framework 和应用使用。

### 12.1 Guest RAM 内部预算

按 Kernel build/config/module set/device topology 建立预算 profile，至少包括：

- Kernel image 解压/映射后驻留成本、静态段和 early allocator。
- Page tables、slab/slub、vmalloc、per-CPU、kernel stacks。
- Built-in/loaded modules、驱动对象和 VirtIO 队列/缓冲。
- Binder、网络、文件系统、块设备和中断路径的内核缓冲。
- DTB、initramfs/ramdisk、bootconfig 及释放前的 boot peak。
- CMA、DMA pool、GPU/显示共享内存和 DTB reserved-memory。
- Kernel 可回收缓存与不可回收分配，分别建模。
- Android userspace 最低需求、运行时 headroom 和应用负载余量。

Guest Kernel memory 是 Guest RAM 内部消耗。Reserved-memory/CMA 要按实际 Guest 物理内存布局核算，避免既从可用页扣除又重复加总。initramfs 在 Guest Kernel 确认释放前必须计入启动峰值。

### 12.2 Host 侧额外开销

另行预算 VMM 进程 RSS、vCPU host thread、stage-2 page tables、VM metadata、共享内存、GPU/audio buffers、磁盘缓存和日志缓存。这些资源可能不出现在 Guest `/proc/meminfo`，但会消耗 Host RAM。Guest RAM backing 与 Host overhead 必须采用不重复计数的账本。

### 12.3 Admission / runtime control

- VM 创建前根据 Kernel profile + GSI/Vendor profile + device manifest 计算启动峰值与稳态预算。
- 以 boot peak 做 admission control；Host 可用内存不足时拒绝启动或提示降低 Guest RAM/设备能力。
- Kernel build、config、modules 或 VirtIO 设备拓扑改变时，旧预算 profile 失效并重新估算/测试。
- Guest 启动后采集 `MemTotal`、`MemAvailable`、`Slab`、`KernelStack`、`PageTables`、`VmallocUsed`、CMA、PSI、vmstat 等可用指标；权限/接口不可用时标记 UNKNOWN。
- Balloon/VirtIO-Mem 只能回收 Guest Kernel 和 Guest 明确可回收的页面；不得把 kernel pinned pages、CMA、DMA buffer 或设备映射当成普通可回收 RAM。
- 每个 Kernel release 记录 boot peak、steady baseline、stress peak、测试方法和可信度；estimated 不得标记 validated。

建议账本：
`GuestRAM = KernelResident + KernelDynamic + BootPeakOverlap + Reserved/DeviceMemory + GuestUserspace + Headroom`
`HostCost = GuestRAMBacking + VMM/Threads + Stage2PageTables + SharedBuffers + HostCaches`

以上是分类账本；具体计算必须消除 initramfs/Kernel image、CMA/reserved-memory 等可能重叠的项目，不能机械求和。
