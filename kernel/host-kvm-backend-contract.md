# Android Host KVM / Hypervisor Backend Contract

## Purpose

This contract defines the minimum evidence required before ZeroDroid may report a
hardware-backed ARM64 Guest VM as runnable. A capability probe is a preflight
signal, not proof that a VM has been created or that a Guest has booted.

ZeroDroid does **not** embed QEMU, TCG, software CPU emulation, or a syscall
compatibility runtime. If the selected Android host cannot expose an authorized
hardware virtualization backend, the result is `UNSUPPORTED`.

## Backend selection

The runtime may select only an explicitly implemented and authorized backend:

1. Android Virtualization Framework (AVF), when the host exposes the required
   public API, VM type, payload and permission contract.
2. Direct KVM, only on a host image/device where the application is authorized
   to open and use the KVM interface and the required ARM virtualization
   facilities are actually available.

A visible `/dev/kvm`, a successful file open, CPU feature flags, or an ABI probe
alone is insufficient evidence. The application must not attempt privileged
operations that the Android application sandbox is not authorized to perform.

## Required execution phases

| Phase | Required evidence | Failure result |
|---|---|---|
| Host discovery | ARM64 ABI, backend API availability, permission and policy evidence | `UNSUPPORTED` |
| VM creation | Backend confirms a new VM instance and returns an owned handle/token | `FAILED` |
| Guest memory | All guest physical ranges are aligned, non-overlapping, bounded and mapped by the backend | `FAILED` |
| vCPU creation | Requested vCPU topology accepted by the backend | `FAILED` |
| Interrupt controller | ARM GIC version and distributor/redistributor layout match the Guest platform contract | `FAILED` |
| Boot artifacts | ARM64 GKI Image, initramfs/ramdisk, generated DTB and boot configuration are validated | `FAILED` |
| Device model | Required console, block and PCI/VirtIO devices are attached with matching DTB descriptions | `FAILED` |
| Guest entry | Backend reports successful vCPU entry and Guest boot milestones are observed | `FAILED` |
| Android readiness | Guest init, binder and required Android services reach defined readiness checks | `FAILED` |

No phase may be marked complete merely because the previous phase was requested.
State changes are published only after the backend returns evidence for the
operation.

## Guest memory and address-space rules

- Guest RAM begins at the platform-defined base `0x40000000`.
- RAM and MMIO regions must be page-aligned and must not overlap.
- The Rust `GuestMachineSpec` is the canonical source for vCPU, memory and
  region data; the DTS generator consumes its validated JSON export.
- Host virtual addresses, file descriptors and host pointers must never be
  serialized as guest physical addresses.
- Guest physical ranges must be checked for integer overflow before mapping.

## State machine

The model lifecycle is:

`CREATED -> PREFLIGHT -> PREPARED -> STARTING -> RUNNING -> STOPPING -> STOPPED`

Failure transitions are explicit. A stopped or failed VM may be preflighted again;
a destroyed VM is terminal. A legal model transition is not evidence that the
backend operation succeeded.

## Required implementation boundaries

The following are separate implementation tasks and must not be conflated:

- Host capability discovery and policy checks.
- AVF/KVM backend adapter and handle ownership.
- Guest memory allocation and mapping.
- ARM vCPU creation and run loop.
- GIC and timer wiring.
- PCI root complex, ECAM and VirtIO device model.
- GKI/ramdisk/DTB loading and boot protocol.
- Guest console, lifecycle event stream and shutdown handling.

The current repository has host capability probes, Guest machine/DTS contracts
and lifecycle models. It does not yet have a complete VMM adapter, GIC/vCPU run
loop, block-device implementation, or end-to-end Guest boot proof. The UI must
therefore continue to show `UNSUPPORTED` or `NOT IMPLEMENTED` until those
specific runtime operations are implemented and tested on a supported host.
