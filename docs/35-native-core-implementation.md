# 35. Native Core 首轮源码实现状态

## 本轮源码基础

本轮在 `native-core/` 建立 C++20 Native Core 最小工程，并在 `rust/image-format/` 建立独立 Rust 镜像元数据解析 crate。该实现是对象生命周期和镜像解析的基础，不代表已具备固件执行能力。

### C++ Native Core

- `native-core/include/zerovm/abi.h`：版本化 C ABI、opaque handle、状态枚举和错误结构。
- `native-core/src/runtime.cpp`：Runtime/VM 注册表、句柄校验、对象生命周期、输入长度上限和异常保护。
- `native-core/CMakeLists.txt`：CMake 3.22+、C++20、Android NDK 与宿主单测构建入口。
- `native-core/tests/runtime_test.cpp`：对象创建、状态查询、无执行引擎时明确返回 UNSUPPORTED、销毁和 stale handle 测试。

**架构修订：** 当前 ZeroDroid 执行路线已经确定为 Native ARM64 固件用户态兼容运行时，详见 [文档 36](36-native-arm64-firmware-compatibility-runtime.md)。现有 `zvm_vm_*` ABI 名称暂时保留作为兼容接口，但其后续实现必须逐步演进为 firmware runtime/session 管理，不得据此引入 Guest Kernel、Hypervisor 或 QEMU。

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

当前 GitHub Actions 已通过 C++ host configure/build/contract tests 和 Rust parser tests。该结果不等同于 Android NDK 交叉编译、设备端运行、固件 ELF 执行或 Android 服务启动验证。

## 上游源码接入原则

按模块固定 immutable commit/tag、SPDX license、补丁、构建参数和输出 ABI。优先复用与当前用户态兼容路线直接相关的格式解析、ELF/动态链接和 Android init 解析源码；不把完整 AOSP 工程复制进 CMake。

| 上游源码/规范 | 目标复用范围 | 接入方式 |
|---|---|---|
| AOSP `libsparse` | Android Sparse Image | 固定 AOSP revision，评估 Rust 原生实现与 C/C++ 绑定成本 |
| AOSP `liblp` | super/dynamic partition metadata | 固定 revision，提取必要解析代码或实现兼容 parser |
| AOSP `libavb` | AVB metadata / descriptor verification | 独立审计许可证、密码学依赖和验证边界 |
| AOSP init parser / init language | init rc 语法和启动语义参考 | 只解析并生成声明式 Startup Plan，不执行导入脚本 |
| LLVM ELF / Bionic linker sources | ELF、AArch64 relocation、TLS、linker 行为参考 | 按许可证与依赖审计后选择性接入，不复制整套工具链 |
| Android Bionic headers / ABI data | Android libc 与 syscall ABI 资料 | 按 Android release 建立 profile 和测试样本 |

**明确排除：** QEMU 的任何模式或回退路径；AVF/crosvm/KVM/Guest Kernel 作为本执行路线的后端。ZeroDroid 不通过完整机器模拟器执行固件。

## 下一阶段

1. 增加 Android Boot Image v0-v4、vendor_boot/init_boot 和 ramdisk 的 Rust 解析测试。
2. 增加 init rc parser，输出不可执行的声明式 service dependency graph。
3. 增加 AArch64 ELF inspection crate/tool，扫描 interpreter、DT_NEEDED、SONAME、symbol versions、relocations、TLS 和 GNU properties。
4. 固定 Android 5.0–17 的版本矩阵及真实固件样本。
5. 建立 C++ syscall profile、dispatch contract 和覆盖率测试；先实现受控子集。
6. 建立 Binder IPC broker 协议与服务注册表，不宣称其已等价替代内核 Binder 驱动。
7. 实现 EGL/GLES 与 audio adapter 的最小可测接口。
8. 最后才开始受限 ELF loader 执行原型；未经安全隔离与 syscall coverage 验收，不执行未知固件服务。

## 当前状态

| 能力 | 状态 |
|---|---|
| C ABI / C++ 对象生命周期基础 | 已实现，待按新 runtime/session 模型演进 |
| C++ host contract tests | CI 已通过 |
| Rust Sparse Header parser | 已实现，CI 已通过 |
| Boot/ramdisk/init rc importer | 未实现 |
| ELF inspector / loader | 未实现 |
| Syscall compatibility engine | 未实现 |
| Binder userspace broker | 未实现 |
| EGL/GLES bridge | 未实现 |
| Audio HAL/policy adapter | 未实现 |
| Android 5.0–17 release profiles | 未实现 |
| Android NDK 交叉编译 | 未验证 |
| 真实固件 ARM64 进程执行 | 未实现 |
| 端到端真机验证 | 未执行 |

设计目标、源码实现、CI 构建和真机验证必须分开记录。
