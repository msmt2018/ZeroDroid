# ZeroDroid Guest GKI Kernel

This directory is the source-build entry point for the **real ARM64 Android Guest Kernel**. It does not implement a syscall compatibility runtime and does not use QEMU.

## Supported initial kernel profiles

| Profile | Kernel manifest branch | Intended system family | Status |
|---|---|---|---|
| android16-gki-6.12 | common-android16-6.12 | Android 16 GSI | Build integration foundation |
| android15-gki-6.6 | common-android15-6.6 | Android 15 GSI | Profile declared; build not validated |
| android17-gki-6.18 | common-android17-6.18 | Android 17 GSI | Profile declared; build not validated |

A kernel branch is not a blanket compatibility guarantee for all GSIs. Compatibility must account for KMI, kernel config, guest device drivers, boot protocol, ramdisk, VINTF/vendor HAL and the selected GSI.

## Build

Prerequisites: Linux x86_64, git, repo, Python 3, Java (as required by branch tools), and sufficient disk/RAM for a full kernel checkout/build. The AOSP manifest controls the hermetic toolchain; do not substitute an arbitrary host Clang.

```bash
./kernel/scripts/build-gki.sh android16-gki-6.12
```

The script initializes/synchronizes the official AOSP kernel manifest from inside the isolated workspace and invokes the branch's Bazel distribution target:

```bash
tools/bazel run //common:kernel_aarch64_dist
```

Expected distribution directory: `out/kernel_aarch64/dist/`. Actual artifacts are branch-defined; the script does not fabricate a boot image. Source checkout and output are kept under `kernel/work/` and `kernel/out/` by default (override with `ZERODROID_KERNEL_WORKSPACE` and `ZERODROID_KERNEL_OUT`).

## Guest platform and virtual-device contracts

- `guest-device-contract.json` and `guest-device-contract.md` define the first PCI + VirtIO device contract.
- `dts/zerodroid-arm64-virt.dts` defines the initial fixed ARM64 Guest platform map: RAM, four CPUs, PSCI/HVC, GICv3, architected timer, PL011 and generic PCI ECAM.
- `guest-dtb-contract.md` records the device map, Host responsibilities and current limitations.

Compile and audit the DTB:

```bash
dtc -I dts -O dtb -o /tmp/zerodroid-arm64-virt.dtb kernel/dts/zerodroid-arm64-virt.dts
python3 kernel/scripts/validate-guest-dtb.py /tmp/zerodroid-arm64-virt.dtb
```

The DTB template is a four-vCPU/1-GiB bring-up fixture, not a dynamic production generator. Production must derive the memory node and CPU topology from the validated VM spec and reject RAM/MMIO overlaps. A successful DTC/DTB audit does not prove that the Host implements PSCI, GIC, PCI or VirtIO.

## GKI configuration and modules

The required initial kernel configuration and module artifacts are recorded in `guest-device-contract.json`. Run the offline tests:

```bash
python3 -m unittest discover -s kernel/tests -v
```

After a real kernel build, extract the final kernel `.config` and module tree and audit them:

```bash
python3 kernel/scripts/validate-guest-kernel.py \
  --config /path/to/final/.config \
  --modules-dir /path/to/modules
```

This audit is not yet automatically wired to upstream Bazel output because the branch-specific final `.config` location and distribution layout have not been verified by a completed full build. Do not treat synthetic unit fixtures as evidence of a real GKI build.

The initial contract does not enable or claim VirtIO network, GPU, input or audio. These require additional driver, device-model and Android userspace work.

## Reproducibility and provenance

The build script exports a pinned repo manifest with resolved project revisions and captures repo/Bazel versions, build log, host platform, manifest digest, and artifact-inventory digest in `build-provenance.json`. `SHA256SUMS` inventories the built distribution and build inputs captured alongside it.

## Non-goals

- No QEMU (system/user mode, TCG, KVM accelerator, or fallback).
- No host-side pretending that the Guest Kernel is booted.
- No claim of successful hardware VM execution from a successful kernel compilation.
- No GSI/Vendor/VINTF compatibility claim until boot and integration tests exist.

References:
- [AOSP GKI build](https://source.android.com/docs/core/architecture/kernel)
- [AOSP GKI release process](https://source.android.com/docs/core/architecture/kernel/gki-releases)
- [Stable KMI requirements](https://source.android.com/docs/core/architecture/kernel/stable-kmi)
