# 03. ZeroDroid 总体软件架构

## 当前执行架构

ZeroDroid 采用 Native ARM64 firmware userspace compatibility runtime。固件程序由宿主 ARM64 CPU 原生执行，ZeroDroid 在 ELF loader、syscall ABI、Android userspace API、IPC 和 HAL 边界提供兼容实现。当前路线不启动固件 Guest Kernel。

```text
Android Host App / Runtime Service
              |
           JNI / C ABI
              |
     Native ARM64 Runtime (C++)
       |        |        |       |
     ELF     Syscall   Process   Android ABI
    Loader   Engine    Model    Profiles
       |        |        |       |
       +--------+--------+-------+
                |
      Firmware Service Runtime
        |          |          |
    Binder IPC   EGL/GLES   Audio Adapter
      Broker      Bridge    HAL/Policy
        |          |          |
        +----------+----------+
                   |
             Android Host APIs

       Rust Firmware Importer
       |       |       |       |
     Sparse   Boot   Ramdisk  init rc
       |       |       |       |
       +-------+-------+-------+
                   |
        Firmware Manifest / Startup Plan
```

## 分层

1. Android Application：固件导入、实例管理、运行日志、显示、输入和设置。
2. Application Service Layer：前台服务、权限门控、持久化任务、通知和 UI 生命周期解耦。
3. JNI / C ABI：Kotlin 与 Native Core 的稳定边界，提供句柄、事件、错误码和能力查询。
4. Firmware Importer（Rust）：分区、Sparse、Boot、ramdisk、init rc、ELF inventory 和 manifest 解析。
5. Native Runtime（C++）：AArch64 ELF loader、linker namespace、syscall compatibility engine、进程/线程/信号/FD/mmap 模型。
6. Android Compatibility Profiles：按 Android release 管理 syscall、Bionic、linker、属性、Binder、HAL 和服务差异。
7. Service Bridges：Binder userspace broker、EGL/GLES forwarding、Audio HAL/policy adapter。
8. Security & Isolation：文件视图、UID/GID 映射、权限检查、资源限制、IPC ACL 和审计日志。

## 模块边界

- UI 不直接操作 syscall engine、设备节点或固件服务。
- JNI 不承担长期实例状态的唯一存储。
- Firmware Importer 只解析输入并生成声明式计划，不执行固件脚本。
- ELF loader 只加载通过格式、依赖、权限和 profile 检查的目标。
- Syscall engine 不得无审计地透传宿主敏感 syscall。
- Binder broker 不得伪造服务 ready；服务状态必须来自实际注册与健康检查。
- Graphics/Audio bridge 只暴露宿主可用且已授权的能力。
- LD_PRELOAD 仅作为动态符号垫片，不替代 syscall 拦截或安全隔离。

## 运行时生命周期

实例生命周期应描述为 IMPORTED → INSPECTED → PREPARED → STARTING → RUNNING → STOPPING → STOPPED/FAILED。每个状态带有 manifest hash、profile id、能力协商结果和诊断事件。历史 `zvm_vm_*` C ABI 名称在完成 ABI 迁移前暂时保留，但不能暗示存在 Guest Kernel 或 VMM。

## 兼容性与能力门控

每个 Android release profile 独立声明 syscall coverage、Bionic/linker ABI、Binder 语义、init 语法、HAL adapter 和 GPU/audio 能力。宿主能力分为 detected、available、authorized、implemented、negotiated 五层；只有全部满足才向固件服务报告可用。

## 可观测性

每个模块输出结构化日志、指标和诊断事件。日志区分 Host、Firmware、Runtime、Service 和 Bridge，并记录 syscall id、错误域、profile、服务依赖和桥接能力；避免记录密钥、认证数据或敏感内容。

## 明确禁止

- 禁止 QEMU user-mode、system-mode、TCG、KVM accelerator 或任何 QEMU fallback。
- 当前执行路线不使用 AVF/crosvm/KVM/Guest Kernel 作为后端。
- 不将 chroot/proot/容器描述为 syscall compatibility engine。
- 不将“导入固件”或“启动一个 ELF”描述为完整 Android 系统启动。
