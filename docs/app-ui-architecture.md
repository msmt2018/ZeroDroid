# ZeroDroid Android App — Material 3 UI Architecture

## Product boundary

The Android application is the Host-side control plane for a hardware-virtualized ARM64 Android Guest. It is not an emulator frontend. The Guest must boot a real Android Common Kernel / GKI kernel and an independent Android userspace. QEMU, TCG, software CPU emulation and syscall-compatibility substitutes are prohibited.

The app must expose host capability state honestly. If Android Virtualization Framework (AVF), an authorized KVM/pKVM path, or the required device permissions are unavailable, VM creation and start must be reported as `UNSUPPORTED`; the UI must not imply that changing a setting can bypass the host restriction.

## Material 3 screen map

| Area | Screen / flow | Responsibilities |
| --- | --- | --- |
| Home | Overview | Host virtualization capability, VM runtime state, quick actions, storage/import summary |
| Systems | Installed systems | Parsed ROM/GSI catalog, compatibility/profile labels, install state, create VM from system |
| Import | ROM / GSI | ZIP/OTA/payload, GSI and partition image ingestion |
| Import | Firmware / partitions | boot, vendor_boot, init_boot, vbmeta, dtbo, super and partition sets |
| Import | Kernel / DTB | GKI Image, initramfs, DTB and DTBO ingestion |
| VM | Create / configure | Name, Guest profile, vCPU, RAM, virtual storage, display, boot source |
| VM | Runtime | Start, stop, force-stop, pause/resume only when backend supports it, console and logs |
| VM settings | Hardware | CPU topology, memory, display, block devices, VirtIO devices |
| VM settings | Identity | Guest serial, virtual Wi-Fi MAC, telephony identity only when a virtual modem/RIL exists |
| VM settings | Network | NAT/forwarding/bridge policy and DNS, only for implemented network backend |
| VM settings | Shared devices | Clipboard, folders, input, audio, camera and sensors, each capability-gated |
| App settings | General | Theme, language, notifications and startup behavior |
| App settings | Diagnostics | Host capability report, kernel/VMM logs, exportable support bundle |

## Current implementation in this branch

- Material 3 scaffold and bottom navigation for Overview, Systems, Import and Settings.
- Host capability probe entry point through the existing native bridge.
- ROM/GSI, firmware/partition and Kernel/DTB import categories using Android Storage Access Framework.
- Persistable read permission request for selected document URIs.
- Import queue metadata: display name, size and category.
- Empty installed-system state that distinguishes imported files from parsed/installed systems.
- VM configuration draft: Guest profile, vCPU, RAM, display density, serial, Wi-Fi MAC and an IMEI intent field.
- Settings groups for clipboard, network, snapshots, auto-start and diagnostics.

The current import flow only registers document URIs and basic metadata. It does not yet parse payload metadata, LP metadata, AVB, filesystem contents or boot images. The current VM form stores draft values in Compose state only; it does not persist a VM profile or configure a running Guest. Settings switches are visual preference controls and are not yet connected to runtime services.

## Import pipeline required before production

1. Open a document or directory using SAF and retain scoped URI permissions.
2. Copy or stream into an app-private staging area with quota limits; never trust display names or archive paths.
3. Identify format by magic/header and bounded structural parsing, not extension alone.
4. For OTA ZIP, inspect entries and payload metadata; support full payload extraction first. Incremental OTA requires an exact matching base partition and output hash verification.
5. Parse Android sparse images and LP metadata; enumerate logical partitions without treating `super.img` as a filesystem.
6. Parse boot, vendor_boot, init_boot, recovery, DTB/DTBO and bootconfig; preserve AVB descriptors and report whether transformations invalidate verification.
7. Inspect ext4, EROFS and F2FS metadata using bounded readers.
8. Resolve the Guest profile against GKI branch, KMI, required modules, VINTF, vendor HAL and boot protocol.
9. Produce an immutable parsed-system record with source URI, hashes, partition map, profile compatibility and warnings.
10. Only after explicit user confirmation create a writable Guest disk layout and install the selected system.

ROM-provided updater scripts and binaries must never execute on the Host.

## VM profile and runtime contract

A VM profile must separate:
- Requested configuration (what the user selected).
- Validated configuration (what the profile and resource policy permit).
- Host capability (what the device can actually provide).
- Runtime effective configuration (what the VMM/Hypervisor successfully created).

The UI must display these states separately. CPU and RAM sliders are requests, not evidence that vCPUs or memory have been allocated.

Device identity is per-Guest state. Serial number and MAC can be represented in the virtual device model. IMEI requires a Guest telephony design, virtual modem/RIL integration, radio capability contract and Android framework behavior. An IMEI text field alone must not be presented as an effective system identity override.

## Next implementation order

1. Extract UI state into ViewModels and persistent repositories; add typed VM/import/system models.
2. Implement the safe image inspection pipeline and parsed-system database.
3. Connect the validated VM profile to Rust `GuestMachineSpec`, Guest DTS/DTB generation and the native runtime request.
4. Implement the actual Host VMM/Hypervisor adapter and PCI/VirtIO devices; expose capability-gated operations to the app.
5. Implement VM lifecycle and event streams, then wire runtime status/logs to the UI.
6. Add instrumented navigation, accessibility, large-screen layouts, import cancellation/retry and state-restoration tests.

## Source checkout policy

Upstream AOSP, Android Common Kernel, crosvm and image-tool sources are managed by `third_party/manifest/zerodroid.xml` and `third_party/scripts/sync_sources.sh`. The complete source checkout is intentionally kept under the ignored `third_party/aosp/` workspace rather than copied wholesale into the main Git tree: the checkout spans many independently licensed repositories and is substantially larger than the ZeroDroid application. Commit the manifest, porting policy, source provenance and generated `SOURCE_LOCK.xml` / `SOURCE_LOCK.json` after a successful full sync. Do not claim a source revision is present until the sync has actually completed and its lock file is generated.
