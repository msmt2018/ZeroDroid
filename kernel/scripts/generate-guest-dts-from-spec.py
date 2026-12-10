#!/usr/bin/env python3
"""Generate the Guest DTB source from zerodroid-vm-spec-core JSON output."""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from importlib.util import module_from_spec, spec_from_file_location

SCRIPT_DIR = Path(__file__).resolve().parent
GENERATOR_PATH = SCRIPT_DIR / "generate-guest-dts.py"
SPEC = spec_from_file_location("guest_dts_generator", GENERATOR_PATH)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError("cannot load generate-guest-dts.py")
GENERATOR = module_from_spec(SPEC)
SPEC.loader.exec_module(GENERATOR)


def load_spec(path: Path) -> tuple[int, int]:
    document = json.loads(path.read_text(encoding="utf-8"))
    if document.get("architecture") != "aarch64":
        raise ValueError("architecture must be aarch64")
    vcpus = document.get("vcpu_count")
    memory = document.get("memory_bytes")
    if not isinstance(vcpus, int) or isinstance(vcpus, bool):
        raise ValueError("vcpu_count must be an integer")
    if not isinstance(memory, int) or isinstance(memory, bool):
        raise ValueError("memory_bytes must be an integer")
    if document.get("page_size") != GENERATOR.PAGE_SIZE:
        raise ValueError("page_size must be 4096")
    regions = document.get("memory_regions")
    if not isinstance(regions, list) or not regions:
        raise ValueError("memory_regions must be a non-empty array")
    ram = [region for region in regions if region.get("kind") == "ram"]
    if len(ram) != 1:
        raise ValueError("current DTS template requires exactly one RAM region")
    if ram[0].get("guest_phys_addr") != GENERATOR.RAM_BASE:
        raise ValueError("RAM base conflicts with the fixed Guest platform map")
    if ram[0].get("size_bytes") != memory:
        raise ValueError("RAM size must equal memory_bytes")

    ranges: list[tuple[int, int]] = []
    total_ram = 0
    for region in regions:
        base = region.get("guest_phys_addr")
        size = region.get("size_bytes")
        kind = region.get("kind")
        if kind not in ("ram", "reserved", "shared"):
            raise ValueError("unknown memory region kind")
        if not isinstance(base, int) or isinstance(base, bool):
            raise ValueError("region guest_phys_addr must be an integer")
        if not isinstance(size, int) or isinstance(size, bool) or size <= 0:
            raise ValueError("region size_bytes must be a positive integer")
        if base % GENERATOR.PAGE_SIZE or size % GENERATOR.PAGE_SIZE:
            raise ValueError("memory regions must be 4 KiB aligned")
        end = base + size
        if end > (1 << 64):
            raise ValueError("memory region address overflow")
        if any(base < other_end and other_base < end for other_base, other_end in ranges):
            raise ValueError("memory regions overlap")
        ranges.append((base, end))
        if kind == "ram":
            total_ram += size
    if total_ram != memory:
        raise ValueError("RAM total does not equal memory_bytes")
    return vcpus, memory


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--machine-spec-json", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument(
        "--source",
        type=Path,
        default=SCRIPT_DIR.parent / "dts" / "zerodroid-arm64-virt.dts",
    )
    args = parser.parse_args()
    try:
        vcpus, memory = load_spec(args.machine_spec_json)
        source = args.source.read_text(encoding="utf-8")
        output = GENERATOR.render_dts(source, vcpus, memory)
    except (OSError, ValueError, json.JSONDecodeError) as error:
        parser.error(str(error))
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(output, encoding="utf-8")
    print(f"Generated Guest DTS from validated machine spec: vcpus={vcpus}, memory_bytes={memory}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
