# 20. Native Core、JNI 与虚拟化 Backend 架构

## 1. 设计目标

Native Core 管理真实 ARM64 Guest VM 的创建、镜像、Guest Kernel 启动、虚拟设备、资源和生命周期。Guest 内运行 ACK/GKI Kernel 与 Android GSI。一个受支持的 Guest Kernel family 可以运行多个 GSI，具体由 KMI、Android release、Guest Vendor/VINTF 和 ZeroDroid 测试矩阵决定。

**禁止使用 QEMU 的任何模式或回退路径。** Backend 必须是非 QEMU 的真实硬件虚拟化实现。无可用 backend 时返回 UNSUPPORTED，不允许用户态 syscall 模拟器冒充 Guest VM。

## 2. Native 模块边界

建议按职责组织：

- `runtime/`：Runtime 初始化、全局依赖和关闭。
- `vm/`：VM 对象、状态机、操作协调和句柄。
- `backend/api/`：统一硬件虚拟化接口和能力模型。
- `backend/kvm/`：Linux KVM ioctl、vCPU、memory slot、IRQ 和 VM fd 生命周期（仅在宿主开放时）。
- `backend/crosvm/`：可选 crosvm VMM 适配；crosvm 是独立于 QEMU 的 Rust VMM，需单独验证 Android 构建、权限和设备模型。
- `backend/platform/`：平台虚拟化服务适配（仅当设备公开支持并授权）。
- `backend/fake/`：仅用于单元测试，不可作为生产执行路径。
- `boot/`：Guest Boot Profile、kernel image、ramdisk、cmdline、DTB/bootconfig 和 Boot Orchestrator。
- `image/`：GSI、boot、vendor_boot、init_boot、super、LP、AVB 探测与分区映射。
- `hardware/`：虚拟设备 manifest、VirtIO 拓扑和稳定设备 ABI。
- `bridge/`：Host/Guest vsock、共享内存、GPU、音频、输入和网络通道。
- `resource/`：vCPU、RAM、存储预算、监控和压力策略。
- `security/`：VM 隔离、策略、密钥引用和安全审计。
- `diagnostics/`：事件、日志、console、metrics 和错误分类。

## 3. C++ 与 Rust 选型

C++20 适合 Android NDK、JNI、KVM ioctl、设备模型和 Native Core 集成。Rust 适合复杂、不可信镜像解析、manifest/compatibility resolver，以及采用 Rust 构建的上游组件（例如 crosvm）。跨语言边界必须控制在稳定 C ABI，避免泄漏 STL/C++ 对象和 Rust trait object。

- Native C ABI v1：Runtime opaque handle、状态码、错误结构、Host KVM 设备/API 探测。
- JNI：仅提供 ABI 版本和 Host 能力结果转换；尚未暴露 VM 创建/启动接口。
- Rust image core：checked range/alignment、输入/item/展开大小预算、Android sparse v1 结构索引与 CRC32 校验、Android boot image v3/v4 header/payload-range 索引，以及 Vendor Boot v3/v4 section/ramdisk-table/bootconfig 索引、Primary/Backup GPT Header 与 Partition Array CRC32、一致性校验、Protective MBR 校验及分区 GUID/重叠检查；Android liblp Geometry/Metadata v10.0-v10.2 SHA-256 校验、主备 metadata slot 读取、Partition/Extent/Group/BlockDevice 索引与映射边界检查。Boot signature 当前只索引范围，不代表完成密码学认证；Vendor Boot parser 不解释 DTB、board selection 或 bootconfig 语义。
- C ABI header smoke test：使用 C 编译器编译公共头文件，并链接 C++ 实现。
- 尚未实现：sparse 数据写出、Init Boot、LP metadata 写入/重建、OTA payload 应用、GPT 之外的 Protective MBR 扩展语义校验、VBMeta 完整解析、AVB 验证、KVM VM/vCPU/Stage-2/GIC/设备运行后端和 Guest 启动。

Backend 接口应表达真实能力，而不是假定每种后端都支持所有功能。概念接口：

```cpp
struct BackendCapabilities {
    bool hardwareVirtualization;
    bool supportsArm64Guest;
    bool supportsVirtioBlock;
    bool supportsVirtioNet;
    bool supportsVsock;
    bool supportsDisplay;
    bool supportsProtectedVm;
    bool supportsPause;
    bool supportsSnapshot;
};

class IVirtualMachineBackend {
public:
    virtual ~IVirtualMachineBackend() = default;
    virtual BackendCapabilities queryCapabilities() = 0;
    virtual Result create(const BackendVmConfig&) = 0;
    virtual Result loadKernel(const GuestBootConfig&) = 0;
    virtual Result startVcpus() = 0;
    virtual Result requestShutdown() = 0;
    virtual Result stop() = 0;
    virtual Result destroy() = 0;
    virtual Result queryState(BackendState&) = 0;
};
```

接口还需覆盖异步操作、取消令牌、事件订阅、console、错误域、资源统计和版本协商。Guest RUNNING 状态必须由真实 backend/vCPU 状态及 Guest health checks 共同确认。

## 5. JNI ABI 规范

Kotlin 不直接接触 C++ 对象、STL 类型或裸指针。JNI 边界采用稳定整数/opaque Handle、UTF-8、有上限的 ByteArray/DirectByteBuffer、结构化 DTO、统一错误码和显式 close/release。所有 JNI 入口捕获 C++ 异常，不让异常越过 JNI 边界。

## 6. 线程和异步

- 不在 Android 主线程执行镜像解析、磁盘 I/O、Guest 启停和 console 读取。
- VM 每实例使用串行操作队列或状态机操作锁，避免 start/stop/reboot 竞态。
- Backend 回调不能直接持有 Activity/Compose 对象。
- Native 线程退出前停止回调、释放 GlobalRef、Join 线程。
- 对阻塞后端调用设置超时和取消语义；底层不支持取消时报告真实行为。

## 7. 资源所有权

为 KVM fd、VM/vCPU fd、memfd、mmap、共享内存、虚拟磁盘、锁文件、socket、线程、JNI reference 和 backend handle 定义唯一所有者。采用 RAII 管理 Native 资源。销毁顺序必须先停止 Guest vCPU，再关闭设备通道，最后释放 backend 对象和磁盘锁。

## 8. Backend 适配策略

- 优先评估宿主 KVM 接口与平台虚拟化服务；crosvm 可作为独立 VMM 候选。
- AVF 只在系统服务、API、应用身份和权限明确可用时启用。
- 上层使用统一 Guest Kernel Profile、GSI Manifest 和 Virtual Hardware Manifest。
- Backend Adapter 将统一配置转换为具体 VMM 配置，并返回实际协商能力。
- 不实现 QEMU adapter，不链接 QEMU library，不保留 QEMU fallback。

启动前执行 Static preflight（镜像/KMI/VINTF/权限）和 Runtime preflight（资源/backend/设备/权限）。

## 9. Native 构建与依赖

- Android App 使用 Gradle/AGP/Kotlin。
- JNI/C++ 使用 Android NDK + CMake。
- ACK/GKI 按 AOSP 对应 branch 的 manifest、hermetic toolchain、Bazel/BUILD 规则构建。
- crosvm 若采用，按上游 Cargo/build 体系集成，不能假设可作为普通 CMake 子目录。
- Rust parser 使用 Cargo，并记录 target、依赖版本和许可证。
- 记录 NDK、Clang、CMake、Rust、ABI、API level、上游 commit 和本地 patch。

## 11. 测试

- Native 单元测试：状态机、错误映射、资源预算、镜像解析。
- Fuzz：Boot Image、Sparse、LP metadata、GPT、VBMeta。
- Backend Contract Test：VM create/load/start/stop/destroy、vCPU、内存、VirtIO、vsock。
- Kernel boot tests：console、initramfs、first-stage mount、Binder。
- GSI matrix tests：同一 Kernel family 运行多个 Android GSI。
- 真机测试：真实权限、平台服务、Guest 启停和 Host/Guest 隔离；Fake Backend 不代表 VM 可用。
