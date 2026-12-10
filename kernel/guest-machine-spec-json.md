# Guest machine specification export

The Rust crate `zerodroid-vm-spec-core` owns validation of Guest CPU and memory layout. `GuestMachineSpec::to_dts_spec_json()` exports the validated data consumed by the kernel build tooling.

```json
{
  "architecture": "aarch64",
  "vcpu_count": 4,
  "memory_bytes": 1073741824,
  "page_size": 4096,
  "memory_regions": [
    { "guest_phys_addr": 1073741824, "size_bytes": 1073741824, "kind": "ram" }
  ]
}
```

## DTS generator contract

- Architecture must be `aarch64` and page size must be 4096 bytes.
- The current fixed virtual platform template requires exactly one RAM region.
- RAM must start at `0x40000000`; its size must equal `memory_bytes`.
- Every region must be positive, page-aligned, non-overlapping, and fit in `u64`.
- The Rust spec validator remains authoritative for machine-spec bounds. DTS generation additionally validates the platform-specific address-map constraints.

This export is a build-tool interchange format, not a VM launch protocol. The Host VMM must independently validate the same machine specification before allocating guest memory or creating vCPUs.
