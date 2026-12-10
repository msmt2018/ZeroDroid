# ARM64 Guest DTB contract

The initial machine description is a generic ARMv8 virtual platform for direct boot of a real ARM64 Android Common Kernel. The DTS template is `kernel/dts/zerodroid-arm64-virt.dts`; `kernel/scripts/generate-guest-dts.py` renders its vCPU and RAM parameters.

## Fixed initial platform map

| Resource | Guest physical address / value | Contract |
|---|---:|---|
| Guest RAM | `0x40000000`, default 1 GiB | Must exactly match the VM memory map |
| GIC Distributor | `0x08000000` | GICv3 |
| GIC Redistributor | `0x080a0000` | GICv3, one region |
| PL011 UART | `0x09000000` | 24 MHz, 115200 baud |
| PCI ECAM | `0x30000000`, 256 MiB | Generic ECAM host bridge, buses 0..255 |
| PCI MMIO window | `0x10000000`, 256 MiB | PCI memory window |
| vCPU topology | 1–64 ARMv8 CPUs | PSCI CPU enablement |

The 256 MiB ECAM aperture provides 1 MiB per PCI bus for the complete 0..255 bus range. It occupies `0x30000000..0x40000000`, immediately below (and not overlapping) the default RAM region `0x40000000..0x80000000`. The PCI MMIO window occupies `0x10000000..0x20000000`.

The generator accepts 1–64 vCPUs and 256 MiB–64 GiB of page-aligned RAM. The MMIO map remains fixed. This is still a platform-template generator, not a VM runtime binding: production must source these values from the validated VM spec and reject RAM/MMIO overlap before boot.

## Boot and interrupt requirements

- PSCI uses HVC. The Host hypervisor/device model must implement PSCI calls exposed to the Guest; the DTB declaration alone does not provide PSCI.
- GICv3 and the architected timer must be backed by the selected hardware virtualization interface.
- PL011 is the early diagnostic console selected by `/chosen/stdout-path`.
- PCI ECAM must be backed by a real PCI root complex in the Host VM. ECAM config-space reads/writes, BAR sizing, MMIO dispatch, INTx routing and device reset must be implemented.
- PCI VirtIO functions are enumerated through PCI configuration space. They are intentionally not represented as platform DT nodes.
- VirtIO block and console must negotiate features expected by the Guest GKI drivers. Matching modules and dependency metadata must be present in the boot ramdisk.

## Address-map invariants

The Host must reserve ECAM and PCI MMIO windows outside Guest RAM. It must not expose overlapping RAM/MMIO regions. The DTB memory node must equal the actual Guest RAM region, and the PCI interrupt map must route the four PCI INTx pins to the configured GIC SPIs.

## Validation

```bash
python3 kernel/scripts/generate-guest-dts.py --vcpu-count 4 --memory-bytes 1073741824 --output /tmp/zerodroid-arm64-virt.dts
dtc -I dts -O dtb -o /tmp/zerodroid-arm64-virt.dtb /tmp/zerodroid-arm64-virt.dts
python3 kernel/scripts/validate-guest-dtb.py /tmp/zerodroid-arm64-virt.dtb
```

DTC syntax and DTB contract checks do not prove that the Host implements the described devices or that the Guest kernel boots. Host PCI/VirtIO emulation, interrupt injection, boot register setup and initramfs module loading remain separate integration gates.

No QEMU path or fallback is part of this design.
