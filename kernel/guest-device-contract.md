# ARM64 Guest Virtual Device Contract

## Initial transport decision: PCI + VirtIO

The first Guest machine profile uses an emulated PCI host bridge with VirtIO PCI devices. This is intentionally aligned with the Android 16 / \`android16-6.12\` ARM64 GKI baseline rather than inventing a parallel kernel configuration.

The upstream \`arch/arm64/configs/gki_defconfig\` currently enables:

- \`CONFIG_PCI=y\` and \`CONFIG_PCI_HOST_GENERIC=y\`
- \`CONFIG_VIRTIO_PCI=m\`
- \`CONFIG_VIRTIO_BLK=m\`
- \`CONFIG_VIRTIO_CONSOLE=m\`
- \`CONFIG_SERIAL_AMBA_PL011_CONSOLE=y\`
- Android Binder IPC / BinderFS, ext4, F2FS, dm-verity and overlayfs

The source of truth is the selected upstream branch's final \`.config\`, not this document. The values above are captured as a machine-readable validation contract in \`guest-device-contract.json\`. The checker deliberately fails if a branch changes any expected value.

## Required virtual machine devices

The initial machine model must provide:

1. ARMv8-A 64-bit CPUs and a PSCI-compatible power interface.
2. GICv3 interrupt controller and architected timer.
3. Generic ECAM PCI host bridge described by the Guest DTB (\`pci-host-ecam-generic\`).
4. VirtIO PCI block device for the boot/data block path.
5. VirtIO PCI console for early diagnostics.
6. PL011 UART for early kernel console and bring-up diagnostics.
7. Guest RAM described accurately in the DTB, with no overlap with kernel, initramfs or DTB placement.

The PCI host bridge must expose valid ECAM \`reg\`, \`bus-range\`, \`ranges\`, and interrupt mapping properties. Each VirtIO PCI function must expose valid PCI configuration space, BARs, interrupt routing and feature negotiation. Merely enabling a Kconfig symbol does not implement these devices in the host.

## Module loading is part of the boot contract

The selected GKI profile builds VirtIO PCI, block and console support as modules. Therefore the boot ramdisk must contain the matching modules and dependency metadata, and the first-stage init path must load the PCI transport and block driver before attempting to mount a VirtIO-backed root or data partition. The module release/version and vermagic must match the exact kernel artifact.

Do not silently turn these drivers into built-ins or patch \`gki_defconfig\`: GKI KMI and module policy must remain intact. Any additional driver not provided by the branch must be handled as a separately reviewed vendor/device module build with an explicit KMI and ABI plan.

## Deliberately deferred

The initial contract does not claim support for VirtIO network, GPU, input or audio. These require explicit guest userspace integration, device-model implementations, driver availability, and compatibility tests. Do not mark them supported merely because a host-side device model exists.

## Validation

Run unit tests:

\`\`\`bash
python3 -m unittest discover -s kernel/tests -v
\`\`\`

Validate a real kernel build after extracting its final \`.config\` and module tree:

\`\`\`bash
python3 kernel/scripts/validate-guest-kernel.py \\
  --config /path/to/final/.config \\
  --modules-dir /path/to/modules
\`\`\`

A passing configuration audit is necessary but not sufficient. A bootable Guest still requires a valid DTB, ramdisk module loading, ARM64 boot protocol compliance, PCI enumeration, VirtIO feature negotiation, block discovery and Android first-stage init success.

No QEMU path or syscall-compatibility fallback is permitted.
