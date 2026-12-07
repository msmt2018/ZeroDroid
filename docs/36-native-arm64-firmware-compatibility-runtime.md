# 36. Native ARM64 固件用户态兼容运行时（ZeroDroid 执行架构）

## 1. 架构裁定

ZeroDroid 的固件执行核心采用 **Native ARM64 Userspace Compatibility Runtime**：

- 固件中的 ARM64 ELF 程序由宿主 ARM64 CPU 原生执行，不做 CPU 指令集模拟。
- ZeroDroid 在进程装载、系统调用边界、动态链接、系统服务 IPC 和 HAL 接口处提供兼容层。
- 不启动固件自带的 Linux/Android Guest Kernel；boot 镜像中的 kernel image 不作为执行核心。
- 从 boot/vendor_boot/init_boot 等镜像提取 ramdisk、fstab、init rc、属性、SELinux policy 元数据及服务定义，生成可审计的启动计划。
- **禁止集成、调用、依赖或回退到 QEMU。** 不允许 QEMU user-mode、system-mode、TCG、KVM accelerator 或任何以 QEMU 为底层的方案。
- 本执行路径也不采用 AVF/crosvm/KVM 作为隐藏后端；它们属于完整 Guest VM 路线，与本项目的原生用户态兼容路线不是同一执行模型。

本架构提供的是 Android 固件用户态兼容环境，不应宣传为运行了原始固件内核的完整硬件虚拟机。旧文档中“Guest Kernel / Hypervisor / VirtIO / AVF / crosvm”相关设计属于另一条路线，不再作为本执行核心的实现要求。

## 2. 总体组件

```text
Firmware images
  └─ Firmware Importer (Rust)
       ├─ partition / sparse / boot image parser
       ├─ ramdisk unpacker + init rc parser
       ├─ ELF / linker / ABI inventory
       ├─ service dependency graph
       └─ Firmware Manifest + Startup Plan
                    |
                    v
        Native ARM64 Runtime (C++)
          ├─ ELF loader / linker namespace
          ├─ syscall compatibility engine
          ├─ Android API & libc compatibility
          ├─ process / signal / fd / property model
          └─ per-release compatibility profiles
                    |
          +---------+-----------+-----------+
          |                     |           |
          v                     v           v
   Binder service daemon   Graphics bridge  Audio bridge
   userspace IPC broker    EGL/GLES proxy    HAL + policy shim
          |                     |           |
          +---------------------+-----------+
                                |
                       Android host services
                       Host GPU / Audio HAL
```

## 3. ARM64 原生执行与系统调用引擎

### 3.1 原生执行边界

- 只接受经过 ELF 校验的 AArch64 可执行文件和共享对象。
- 校验 ELF class、endianness、machine、program headers、动态段、依赖库、重定位、TLS、GNU properties 和可执行映射边界。
- 通过受控 loader 建立 guest root、挂载视图、linker namespace、环境变量和文件描述符表。
- 固件二进制由 CPU 原生执行；不是把 ARM64 指令翻译为另一 ISA。
- 运行时必须支持进程树、信号、线程、线程局部存储、文件描述符、mmap、共享内存和退出状态的生命周期管理。

### 3.2 Syscall interception

“系统调用拦截”不能只靠 LD_PRELOAD。直接执行 svc 指令的程序会绕过 libc 包装层。实现分层如下：

1. **Loader/ABI 层**：控制 ELF 入口、动态链接、符号版本、libc/libdl/libm 等依赖。
2. **Syscall dispatch 层**：在可控执行路径中识别并分派 AArch64 syscall ABI，维护每个 Android API/内核代际的 syscall profile。
3. **Kernel-facing compatibility 层**：对文件系统、属性、进程、IPC、内存、时间、网络、设备节点等行为提供兼容语义。
4. **Fallback containment 层**：对暂时无法模拟的调用明确返回 errno 或 capability-denied，不允许无审计地透传到宿主敏感接口。

必须验证 syscall interception 的真实覆盖率。ptrace 可作为调试/低速兼容手段，seccomp user notification 只能覆盖其允许的 syscall 场景；二者都不能未经测试就宣称可以透明拦截全部 syscall。若需要任意二进制透明执行，必须评估 syscall 指令检测/重写、信号返回、vDSO、线程并发与崩溃恢复的完整性。

### 3.3 Android 版本隔离

- 每个 Android API/内核代际使用独立 profile，不将 API level 与 kernel release 混为一谈。
- Profile 至少描述 syscall 编号/语义差异、Bionic ABI、linker 行为、属性服务、Binder 接口、服务启动语法、HAL 版本和 SELinux 约束。
- 首期按明确的 Android 版本矩阵逐项实现；未覆盖的 ABI 能力返回 unsupported。
- “Android 5.0–17”是目标兼容范围，不等于每个版本当前已经支持。必须通过真实固件样本和自动化测试逐版验收。

## 4. Binder 用户态服务代理

Binder daemon 负责把固件服务依赖映射到 ZeroDroid 服务注册表和 IPC broker：

- 解析服务名、接口描述符、实例名、启动用户/组和依赖关系。
- 提供服务注册、发现、请求路由、对象句柄映射、权限检查、死亡通知和生命周期管理。
- 对固件侧 Binder API 提供兼容代理；对宿主侧能力通过明确的 adapter 调用。
- 不能假设“用户态 daemon”天然等价于 Linux Binder 驱动。Binder 的 transaction buffer、对象引用、线程池、死亡通知、FD 传递和 ioctl 语义必须由兼容协议实现或由宿主可用 Binder 接口承载。
- 不得直接伪造 system_server、servicemanager 或 vendor service 已就绪；每个服务需有健康状态和依赖检查。

优先使用 Unix domain socket/共享内存构建内部 IPC broker；如果要接入宿主 Binder，必须单独处理设备节点权限、SELinux domain 和 Android 版本差异，不能假设普通应用可访问任意 Binder driver。

## 5. Graphics Bridge

- 解析固件 GLES/EGL 依赖、符号版本和扩展需求。
- 通过宿主公开可用的 EGL/OpenGL ES 接口转发调用，处理 context、surface、buffer、sync、错误码和资源生命周期。
- 建立 GLES capability translation：guest 请求的扩展只有在宿主支持或存在可靠 emulation 时才报告。
- 明确区分 GLES API forwarding 与 GPU 指令模拟；不引入 QEMU 或软件 CPU 仿真。
- 宿主 GPU 驱动受 Android 应用沙箱和图形栈约束；不能假设可加载固件私有 GPU vendor library。
- 首期实现 EGL/GLES 最小子集、扩展协商和黑名单；不支持的扩展显式降级。

## 6. Audio compatibility

- Audio HAL wrapper 将固件侧音频设备/流请求映射到宿主 AudioTrack、AudioRecord 或可用的公开音频接口。
- Audio Policy shim 解析设备、路由、采样率、通道布局、音量策略和并发策略，并映射到宿主可提供的能力。
- LD_PRELOAD shim 仅用于拦截动态链接符号（例如少量 libc/Bionic 或 vendor API wrapper）；不得将它作为 syscall、安全边界或静态链接兼容方案。
- 所有音频设备访问必须经过 capability gate；宿主无权限或接口不支持时返回明确错误。

## 7. Firmware Importer 与启动计划

Rust importer 不执行固件脚本，只解析并生成声明式 manifest：

1. 识别 GPT/分区表、Android Sparse、boot/vendor_boot/init_boot、super/dynamic partitions。
2. 解包 ramdisk，识别 init、rc、fstab、属性文件、服务定义和挂载动作。
3. 建立 init action/service dependency graph，解析 class、disabled、oneshot、user、group、capabilities、seclabel、interface、trigger、restart 等属性。
4. 扫描 ELF 和动态依赖，建立 ABI/库依赖清单。
5. 生成 Startup Plan：服务节点、触发条件、依赖边、运行身份、资源需求、设备能力和 unsupported reason。
6. 对脚本命令采用 allowlist 和 adapter 映射；禁止直接以宿主 root 身份执行导入的 init 脚本。
7. 将原始分区、解析结果和计划分开存储，保留来源 offset、hash、解析告警和版本信息。

## 8. 安全与隔离

- 每个固件实例使用独立 mount namespace（若宿主能力允许）、私有目录树、UID/GID 映射、文件访问策略和进程资源预算。
- 不以 root 或关闭 SELinux 作为默认前提。
- 不把固件 init 脚本、属性、配置或 ELF 元数据视为可信输入。
- importer 与 ELF parser 必须支持 fuzzing、边界长度限制、整数溢出检查和资源上限。
- IPC broker、graphics/audio bridge 必须校验消息长度、句柄类型、对象权限和调用者身份。
- 不允许固件进程任意访问宿主 /dev、/proc、/sys、/data 或 Binder 服务。

## 9. 推荐源码分层

| 路径 | 语言 | 职责 |
|---|---|---|
| native-core/loader | C++ | AArch64 ELF loader、linker namespace、进程创建 |
| native-core/syscall | C++ | syscall ABI dispatcher、compat profile、errno translation |
| native-core/process | C++ | 线程、信号、fd、mmap、生命周期 |
| native-core/ipc | C++ | Binder compatibility broker、service registry |
| native-core/graphics | C++ | EGL/GLES bridge |
| native-core/audio | C++ | Audio HAL / policy adapter |
| rust/image-format | Rust | Sparse、boot、super、LP、AVB 元数据解析 |
| rust/firmware-importer | Rust | ramdisk/init rc/ELF inventory/manifest/startup plan |
| android-runtime | Kotlin | Android API、权限、服务生命周期、UI 与 JNI facade |

## 10. 首期实现顺序

1. 固定 Android 5.0–17 目标矩阵、ABI/内核差异表和真实固件样本清单。
2. 扩展 Rust importer：boot image header、ramdisk、init rc parser、manifest 和 startup plan。
3. 建立 ELF inspection 工具，先扫描而不执行固件二进制。
4. 实现受限 AArch64 ELF loader 原型与动态依赖解析。
5. 实现 syscall profile 数据结构和 syscall coverage test harness；先覆盖纯用户态、文件、进程和内存基础调用。
6. 建立 Binder IPC broker 的协议与 service registry contract tests。
7. 实现 EGL/GLES forwarding 与 capability negotiation。
8. 实现 Audio HAL/policy shim。
9. 再逐步增加 Android framework/vendor service 兼容，不宣称完整系统启动，直到关键服务链真实运行。

## 11. 明确不做

- 不使用 QEMU（任何模式、任何版本、任何回退路径）。
- 不以 QEMU user-mode 运行 ARM64 ELF。
- 不使用 QEMU system-mode 启动固件 kernel。
- 不把 AVF/crosvm/KVM/Guest Kernel 作为该原生用户态执行路径的后端。
- 不执行未经转换和审核的固件 init 脚本。
- 不把 LD_PRELOAD 当作完整 syscall hook。
- 不把 Binder daemon 的存在等同于 Binder 驱动兼容已完成。
- 不将“能解析固件”描述为“能启动 Android 系统”。

## 12. 验收标准

| 子系统 | 最低验收 |
|---|---|
| ELF loader | AArch64 PIE/ET_EXEC、依赖、重定位、TLS、异常退出测试 |
| Syscall engine | 按 profile 的 syscall coverage、errno、并发和负向测试 |
| Binder broker | 注册/发现/事务/句柄/FD/死亡通知/权限测试 |
| Graphics | EGL context、surface、GLES capability、资源释放测试 |
| Audio | 播放/录音/路由/采样率/权限测试 |
| Importer | boot/ramdisk/init rc 样本、畸形输入、fuzz、可复现 manifest |
| Startup planner | 依赖排序、循环依赖、触发条件、unsupported 服务报告 |
| End-to-end | 在目标 Android 设备上运行真实固件 ARM64 服务进程并记录 syscall/IPC/GPU/audio trace |

当前以上是目标规范；实际完成情况必须由源码、CI 和设备测试逐项证明。


## 13. 上游规范与源码基线

以下是首批必须按版本固定并对照实现的官方资料。接入源码前需要记录 commit、许可证、构建方式和本地补丁；不能直接把某个 Android release 的 parser 行为套用到全部 5.0–17。

- Android Boot Image header：<https://source.android.com/docs/core/architecture/bootloader/boot-image-header>
- Generic boot partition 与 init_boot：<https://source.android.com/docs/core/architecture/partitions/generic-boot>
- Vendor boot partitions / vendor ramdisk fragments：<https://source.android.com/docs/core/architecture/partitions/vendor-boot-partitions>
- AOSP init language 与 rc 文件语义：<https://github.com/aosp-mirror/platform_system_core/blob/main/init/README.md>
- AOSP init parser 实现：<https://github.com/aosp-mirror/platform_system_core/tree/main/init>
- Android Bionic libc / dynamic linker：<https://github.com/aosp-mirror/platform_bionic>

实施时应先复用规范和必要的 parser/ABI 数据，不要把 AOSP init daemon 本身直接运行在宿主上。init rc 的语义解析与命令执行必须拆开；ZeroDroid 只生成声明式 Startup Plan。
