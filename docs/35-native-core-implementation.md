# 35. Native Core 首轮源码实现与依赖接入状态

## 本轮范围

本轮在 `native-core/` 建立 C++20 Native Runtime 最小工程，并在 `rust/image-format/` 建立独立 Rust 镜像元数据解析 crate。目标是先固定可编译的代码边界和错误语义，再逐步接入真实 Android 虚拟化 Backend。

### C++ Native Core

- `native-core/include/zerovm/abi.h`：版本化 C ABI、opaque handle、状态枚举和错误结构。
- `native-core/src/runtime.cpp`：Runtime/VM 注册表、句柄校验、VM 生命周期基础、输入长度上限和异常保护。
- `native-core/CMakeLists.txt`：CMake 3.22+、C++20、Android NDK 与宿主单测构建入口。
- `native-core/tests/runtime_test.cpp`：Runtime/VM 创建、状态查询、无 Backend 时明确返回 UNSUPPORTED、销毁和 stale handle 测试。

**重要限制：** 当前没有 AVF 或 crosvm Backend。VM start 不会伪造成功，也不会把 Fake 状态报告为 Guest Kernel 已启动。Runtime release 目前只管理本地 Native 对象；接入真实 Backend 后必须按 stop → device/bridge teardown → backend destroy 顺序实现异步关闭。

### Rust image-format

- `rust/image-format/`：无第三方依赖的 Rust 2024 crate。
- 首个解析器只读取 Android Sparse Image 固定 Header。
- 对 magic、版本、header 长度、chunk header 长度、block size、block/chunk 数量和乘法溢出进行校验。
- 使用借用切片，不分配与输入大小成比例的内存；禁止 unsafe。
- 当前不解析 chunk payload，不写入磁盘，不实现 AVB、LP metadata、Boot Image 或可启动性判断。

## 构建与验证

本分支添加 `.github/workflows/native-core.yml`：

```sh
cmake -S native-core -B build/native-core -DZEROVM_BUILD_TESTS=ON
cmake --build build/native-core --parallel
ctest --test-dir build/native-core --output-on-failure

cargo test --manifest-path rust/image-format/Cargo.toml
```

CI 结果是代码实际通过构建和测试的必要证据；在工作流运行完成前，不应标记为已验证。

Android 交叉编译应由 Android Gradle Plugin/NDK CMake toolchain 驱动，不能把 Linux host build 当作 Android ABI 验证。

## 上游源码接入策略

后续应按模块固定上游版本并记录许可证、commit、补丁和构建方式，不把整个 AOSP/crosvm 工程粗暴复制进 CMake：

| 上游 | 目标复用范围 | 接入方式 |
|---|---|---|
| Android Virtualization Framework (AVF) | Android 官方 VM 管理与受支持 Guest 路径 | Android 平台 API/系统接口适配；先探测授权和设备能力 |
| crosvm | VMM、VirtIO 设备模型及协议实现 | 固定 commit，按上游 Cargo/Bazel/Ninja 构建约束集成 |
| Android Common Kernel | Guest Kernel、GKI/KMI 基线 | 独立 Kernel 构建与产物 manifest |
| Cuttlefish | 完整虚拟 Android Guest 参考配置、启动链和设备组合 | 选择匹配版本的源码/构建产物，不把其 Vendor 当作通用 GSI Vendor |
| AOSP libsparse/liblp/libavb | Sparse、动态分区和 AVB 格式实现 | 优先复用经过审计的上游库或等价规范实现，记录版本与许可证 |
| Linux VirtIO | Guest/Host 设备协议 | 使用标准设备 ABI，按 Guest Kernel 驱动能力协商 |

不得将来源不明的预编译 `.so` 或未固定版本的源码直接纳入核心。每个上游依赖需要 source URL、immutable commit/tag、SPDX license、patch set、构建参数、输出 ABI 和安全更新策略。

## 下一阶段顺序

1. 完成 C ABI handle generation/类型域、线程安全和并发销毁契约测试。
2. 增加 JSON/CBOR VM Spec 的受限解析与语义校验，Rust/C++ 不重复实现不一致规则。
3. 实现 Host capability probe 与 AVF 可用性/授权探测；输出 advertised、probed、authorized、negotiated 分层结果。
4. 建立 Backend vtable/接口和 Fake Backend contract tests；Fake 只用于状态机测试。
5. 评估目标设备真实 AVF 支持后，接入首个可用 Backend；不满足条件时明确报告阻塞。
6. 再推进 Sparse chunk、Boot Image、LP metadata、GPT、AVB 解析与 fuzz 测试。
7. 建立 JNI facade、Android Gradle externalNativeBuild 和设备端 instrumentation tests。

## 当前实现状态

| 能力 | 状态 |
|---|---|
| C ABI 初始头文件 | 已实现，待 ABI 稳定性审查 |
| C++ Runtime/VM 对象基础 | 已实现，待并发/生命周期强化 |
| C++ 本地单测 | 已添加，等待 CI 实际执行 |
| Rust Sparse Header parser | 已实现，等待 CI 实际执行 |
| JNI | 未实现 |
| AVF Backend | 未实现 |
| crosvm/KVM Backend | 未实现 |
| Guest Kernel 启动 | 未实现 |
| Android Guest 启动 | 未实现 |
| 真机验证 | 未执行 |

本文件是实现状态记录；设计文档中的目标能力不能自动视为源码已完成。
