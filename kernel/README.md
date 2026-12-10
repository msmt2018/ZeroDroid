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
- `dts/zerodroid-arm64-virt.dts` defines the initial ARM64 Guest platform template: RAM, ARMv8 CPUs, PSCI/HVC, GICv3, architected timer, PL011 and generic PCI ECAM.
- `guest-dtb-contract.md` records the device map, Host responsibilities and current limitations.
- `scripts/generate-guest-dts.py` renders CPU topology and RAM size from bounded inputs. Example:

```bash
python3 kernel/scripts/generate-guest-dts.py \
  --vcpu-count 8 \
  --memory-bytes 4294967296 \
  --output /tmp/zerodroid-guest.dts

dtc -I dts -O dtb -o /tmp/zerodroid-guest.dtb /tmp/zerodroid-guest.dts
python3 kernel/scripts/validate-guest-dtb.py /tmp/zerodroid-guest.dtb
```

The template fixes the initial MMIO map. The direct-argument generator validates 1–64 vCPUs and 256 MiB–64 GiB page-aligned RAM. The Rust `zerodroid-vm-spec-core` now exports its validated `GuestMachineSpec` as JSON; `generate-guest-dts-from-spec.py` consumes that export, checks the fixed RAM base and all memory-region ranges, and renders the DTS without separately re-entering CPU/RAM values:

```bash
# The Rust caller writes GuestMachineSpec::to_dts_spec_json() to machine-spec.json.
python3 kernel/scripts/generate-guest-dts-from-spec.py \\
  --machine-spec-json /path/to/machine-spec.json \\
  --output /tmp/zerodroid-guest.dts
```

The JSON interchange contract is documented in `guest-machine-spec-json.md`. This is a build-tool handoff; Host VMM launch-time validation remains independently required.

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
