# 03. ZeroDroid 总体软件架构

## 当前执行架构

ZeroDroid 是 ARM64 硬件虚拟化 Android Guest VM。Guest 内运行 ACK/GKI Kernel、Android init、Binder、HAL、Framework 和 System Server。通过替换 Guest System 分区，可在同一个兼容的 Guest Kernel family 上运行多个 Android GSI。

**不使用 QEMU 的任何模式或回退路径。** Guest CPU 必须通过真实硬件虚拟化执行；VMM/backend 采用非 QEMU 实现，候选 KVM+crosvm 或平台虚拟化服务必须经过宿主权限和设备验证。

```text
Android Host App / Foreground Service
              |
           JNI / C ABI
              |
        ZeroDroid Native Core
         |       |        |
      VM Core  Image   Capability
               Engine    Gate
         |       |        |
         |       +-- Rust parsers
         |            boot / sparse / super / AVB
         |            GSI / VINTF / Guest Profile
         |
     Non-QEMU VMM Backend
      KVM / platform VM service
              |
       ARM64 Guest Virtual Machine
              |
       Reusable ACK / GKI Kernel
              |
      Guest Virtual Device Drivers
              |
       Guest Android Userspace
      init / Binder / HAL / Framework
              |
      GSI system + system_ext + product
              |
       Guest Vendor / VINTF Profile

Host Device Bridges: display / input / GPU / audio / network / storage
```

## 分层

1. Android Application：VM 创建、GSI 导入、运行显示、输入、日志和设置。
2. Application Service Layer：前台服务、权限、持久化任务、通知和 UI 生命周期解耦。
3. JNI / C ABI：稳定的 VM、镜像、能力查询、事件和错误边界。
4. VM Core（C++）：VM 状态机、资源管理、启动编排、设备拓扑和生命周期。
5. Backend Adapter：统一非 QEMU 虚拟化接口；根据实际平台选择 KVM/VMM 或系统虚拟化服务。
6. Guest Kernel：ARM64 ACK/GKI，包含所需 VirtIO/虚拟设备驱动与 Android 配置。
7. Guest Platform：init、SELinux、Binder、VINTF、HAL、Framework、System Server。
8. Image & Storage Engine（Rust/C++）：boot、vendor_boot、init_boot、sparse、super/LP、AVB、GSI 分区与 userdata。
9. Host/Guest Bridge：vsock/共享内存/虚拟设备通道及受控 GPU、音频、输入、网络桥接。
10. Compatibility Matrix：Guest Kernel release、KMI、Android GSI release、VINTF、Vendor HAL 和设备能力的匹配规则。

## 多版本 GSI 机制

- Guest Kernel 与 GSI System 分区独立版本化。
- 每个 Guest Kernel release 记录 kernel version、Android ACK branch、KMI、config、modules、toolchain 和虚拟设备 ABI。
- 每个 GSI manifest 记录 Android release/API、VNDK/VINTF、分区布局、所需 kernel features 和启动参数。
- Compatibility Resolver 在 VM 创建前匹配 Kernel/GSI/Vendor profile。
- 只有在 AOSP 支持矩阵覆盖且 ZeroDroid 自动化/真机测试通过时，才标记组合兼容。
- Kernel family 不兼容时选择另一受支持 Guest Kernel profile；不能强行用一个 kernel binary 覆盖所有版本。

## 模块边界

- UI 不直接操作 VMM、KVM fd 或设备节点。
- JNI 不持有长期 VM 状态的唯一副本。
- Image Engine 不执行导入镜像中的任意脚本。
- Backend 只负责 VM/vCPU/memory/interrupt/device transport 生命周期，不解析 Android GSI 兼容语义。
- Guest Binder 与 Host Binder 域隔离；跨边界调用必须经过受控 bridge。
- Guest HAL 只报告实际由虚拟设备提供的能力。
- 所有权限和能力必须区分 detected、available、authorized、implemented、validated。

## 生命周期与状态

实例状态建议：IMPORTED → VALIDATED → PREPARED → STARTING → RUNNING → STOPPING → STOPPED/FAILED。事件包括 kernel boot、first-stage mount、init、servicemanager、zygote、system_server、surfaceflinger、launcher、设备桥状态和错误原因。

## 明确禁止

- QEMU user-mode/system-mode/TCG/KVM accelerator 及任何 fallback。
- 通过宿主 syscall hook 模拟 Guest Kernel。
- 把 GSI 当作包含 kernel、vendor 和完整设备启动链的全量固件。
- 把单一 GKI 描述为对 Android 5.0–17 无条件兼容。
- 在后端未启动真实 Guest Kernel 时报告 VM RUNNING。
