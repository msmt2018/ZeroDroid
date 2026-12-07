# 01. 项目目标与范围

## 项目定位

ZeroDroid 是面向 Android 5.0–17 固件的 Native ARM64 用户态兼容运行时。它读取 Android 固件镜像，识别其中的 ARM64 ELF 程序、共享库、init 服务和系统依赖，并在宿主 ARM64 CPU 上原生执行可兼容的用户态程序。

当前执行路线不是完整 Guest Kernel 虚拟机：不启动固件内核，不通过 QEMU 模拟 CPU 或机器，也不将容器/chroot/proot 作为系统兼容性的替代品。核心架构以 [文档 36](36-native-arm64-firmware-compatibility-runtime.md) 为准。

## 核心目标

- 导入 boot/vendor_boot/init_boot、super 和相关分区，解析 ramdisk、fstab、init rc、属性和服务声明。
- 构建 AArch64 ELF inventory、动态依赖图和固件 ABI manifest。
- 在宿主 ARM64 CPU 上原生执行受支持的固件 ELF 程序。
- 为不同 Android release 建立独立 syscall、Bionic/linker、Binder、HAL 和 init service compatibility profile。
- 通过用户态 Binder service broker、EGL/GLES bridge、audio HAL/policy adapter 映射到宿主可用能力。
- 对固件服务生成声明式 Startup Plan，按依赖、权限、设备能力和资源约束编排启动。
- 为每个固件实例提供独立文件视图、进程/FD/IPC 命名空间和数据目录；具体隔离强度以宿主 Android 权限为上限。
- 对未实现或无权限的 syscall、service、HAL 和扩展显式报告 unsupported，不伪造成功。

## 不属于当前路线的能力

- 不启动 Guest Kernel，不提供独立虚拟硬件总线或完整硬件虚拟化 Guest。
- **严禁使用 QEMU 的任何模式、版本、加速器或回退路径。**
- 不将 AVF/crosvm/KVM 作为该用户态兼容运行时的执行后端。
- 不执行未经审核的固件 init 脚本，不默认要求 root，不关闭 SELinux。
- 不承诺任意 Android 固件都能完整启动；必须先通过固件、ABI、syscall 和服务依赖检查。
- 不把 LD_PRELOAD 当作完整 syscall interception 机制。

## 产品边界与成功标准

“运行固件”按可验证层次定义：
1. **Import**：识别分区、镜像、ramdisk、init 服务和 ELF 依赖。
2. **Inspect**：完成 ABI、动态链接、符号、重定位和能力需求分析。
3. **Execute**：在宿主 ARM64 CPU 上运行受限 ELF 程序，syscall 经过兼容引擎。
4. **Service**：Binder broker 能注册、发现和路由目标服务。
5. **Bridge**：目标 GLES/EGL 与 audio 能力映射到宿主。
6. **System profile**：目标固件的关键服务依赖链启动并通过健康检查。

只有达到对应层级并有测试记录，才能标记该能力完成。不能把解析成功、单个 ELF 执行成功或 UI 显示成功描述为完整 Android 系统已运行。
