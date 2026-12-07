# 35. Native Core 首轮源码实现状态

## 本轮源码基础

本轮在 `native-core/` 建立 C++20 Native Core 最小工程，并在 `rust/image-format/` 建立独立 Rust 镜像元数据解析 crate。当前实现是 VM 对象生命周期和镜像解析基础，不代表已经能够启动 Guest Kernel。

### C++ Native Core

- `native-core/include/zerovm/abi.h`：版本化 C ABI、opaque handle、状态枚举和错误结构。
- `native-core/src/runtime.cpp`：Runtime/VM 注册表、句柄校验、对象生命周期、输入长度上限和异常保护。
- `native-core/CMakeLists.txt`：CMake 3.22+、C++20、Android NDK 与宿主单测构建入口。
- `native-core/tests/runtime_test.cpp`：对象创建、状态查询、无真实 VM backend 时明确返回 UNSUPPORTED、销毁和 stale handle 测试。

现有 `zvm_vm_*` ABI 是 VM 生命周期基础。后续应以真实 Guest VM 为目标扩展 backend、kernel boot、设备、镜像和事件接口；不能将其改造成仅运行固件 ELF 的 syscall 用户态模拟器。

### Rust image-format

- `rust/image-format/`：无第三方依赖的 Rust 2024 crate。
- 首个解析器只读取 Android Sparse Image 固定 Header。
- 校验 magic、版本、header 长度、chunk header 长度、block size、block/chunk 数量和乘法溢出。
- 使用借用切片，不分配与输入大小成比例的内存；禁止 unsafe。
- 当前不解析 chunk payload、Boot Image、ramdisk、super/LP metadata、AVB，也不写入磁盘。

## 构建与验证

```sh
cmake -S native-core -B build/native-core -DZEROVM_BUILD_TESTS=ON
cmake --build build/native-core --parallel
ctest --test-dir build/native-core --output-on-failure

cargo test --manifest-path rust/image-format/Cargo.toml
```

当前 GitHub Actions 已通过 C++ host configure/build/contract tests 和 Rust parser tests。该结果不等同于 Android NDK 交叉编译、真实 KVM/VMM 启动、Guest Kernel 启动或 Android GSI 端到端验证。

## 上游源码接入原则

按模块固定 immutable commit/tag、SPDX license、补丁、构建参数和输出 ABI。优先接入 ACK/GKI kernel、必要的 VirtIO/设备驱动、AOSP 镜像解析工具和 Guest 测试材料。不要把大型上游工程不加选择地复制进 CMake。

| 上游 | 目标复用范围 | 接入方式 |
|---|---|---|
| Android Common Kernel (ACK) | ARM64 Guest Kernel、Android kernel patches | 固定 GKI/ACK branch、manifest、toolchain、config、KMI 和 commit |
| AOSP GKI build | GKI kernel build、modules、ABI/KMI artifacts | 遵循对应 branch 的 hermetic build |
| crosvm（非 QEMU） | 候选 VMM、VirtIO 设备模型 | 独立 Cargo 工程；仅在 Android 平台权限和设备能力验证后集成 |
| AOSP `libsparse` | Android Sparse Image | 固定 AOSP revision，评估 Rust 原生实现与 C/C++ 绑定成本 |
| AOSP `liblp` | super/dynamic partition metadata | 固定 revision，提取必要解析代码或实现兼容 parser |
| AOSP `libavb` | AVB metadata / descriptor verification | 独立审计许可证、密码学依赖和验证边界 |
| AOSP init / VINTF | Guest init、服务和接口兼容测试参考 | 解析与测试 Guest 配置，不在 Host 冒充 Guest init |

**明确排除：** QEMU 的任何模式、版本、加速器和回退路径。crosvm 是独立 VMM，不等于 QEMU；但它也不是无需验证就能在普通 Android App 中使用的后端。

## 下一阶段

1. 固定 Android Common Kernel/GKI ARM64 branch、manifest、toolchain、config 和 KMI；先产出可复现 Guest Kernel build。
2. 建立非 QEMU VMM/backend feasibility probe：KVM ioctl、EL2、权限/SELinux、vCPU、memory、IRQ、VirtIO 和 vsock。
3. 设计稳定的 Guest VM backend API 与 fake contract tests；真实 backend 未连接时 start 必须返回 UNSUPPORTED。
4. 扩展 Rust：boot/vendor_boot/init_boot、ramdisk、super/LP、AVB 和 GSI manifest parser。
5. 建立 GKI release ↔ Android GSI ↔ Guest Vendor/VINTF 的 compatibility matrix。
6. 选择并接入必要的 VirtIO Guest drivers、虚拟设备和 Host/Guest bridge。
7. 启动第一个 ARM64 Guest Kernel，再逐个验证 Android GSI。
8. 建立同一 Kernel family 多个 Android GSI 的回归测试；Android 5.0–8.1 另列 legacy profile。

## 当前状态

| 能力 | 状态 |
|---|---|
| C ABI / C++ VM 对象生命周期基础 | 已实现 |
| C++ host contract tests | CI 已通过 |
| Rust Sparse Header parser | 已实现，CI 已通过 |
| ACK/GKI Guest Kernel source integration | 未完成 |
| Reproducible GKI build | 未完成 |
| Non-QEMU hardware virtualization backend | 未实现/未验证 |
| VirtIO virtual device model | 未实现 |
| Boot/ramdisk/super/LP importer | 未实现 |
| GSI/VINTF compatibility resolver | 未实现 |
| Guest Binder/HAL/Framework boot | 未实现 |
| Android 9–17 multi-GSI same-kernel matrix | 未验证 |
| Android 5.0–8.1 legacy profile | 未实现 |
| Android NDK 交叉编译 | 未验证 |
| 端到端真机 Guest VM | 未执行 |

设计目标、源码实现、CI 构建和真机验证必须分开记录。
