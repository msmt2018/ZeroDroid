#!/usr/bin/env python3
"""Render a bounded ARM64 Guest DTS from the checked-in ZeroDroid platform template."""

from __future__ import annotations

import argparse
import re
from pathlib import Path

RAM_BASE = 0x40000000
PAGE_SIZE = 4096
MIN_RAM_BYTES = 256 * 1024 * 1024
MAX_RAM_BYTES = 64 * 1024 * 1024 * 1024
MAX_VCPUS = 64
CPU_BEGIN = "/* ZERODROID_CPU_NODES_BEGIN */"
CPU_END = "/* ZERODROID_CPU_NODES_END */"


def render_dts(source: str, vcpu_count: int, memory_bytes: int) -> str:
    if not 1 <= vcpu_count <= MAX_VCPUS:
        raise ValueError(f"vcpu_count must be in [1, {MAX_VCPUS}]")
    if not MIN_RAM_BYTES <= memory_bytes <= MAX_RAM_BYTES:
        raise ValueError(
            f"memory_bytes must be in [{MIN_RAM_BYTES}, {MAX_RAM_BYTES}]"
        )
    if memory_bytes % PAGE_SIZE:
        raise ValueError(f"memory_bytes must be aligned to {PAGE_SIZE} bytes")
    if RAM_BASE + memory_bytes > (1 << 64):
        raise ValueError("Guest RAM address range overflows u64")

    if source.count(CPU_BEGIN) != 1 or source.count(CPU_END) != 1:
        raise ValueError("DTS template must contain exactly one CPU marker pair")
    begin = source.index(CPU_BEGIN) + len(CPU_BEGIN)
    end = source.index(CPU_END)
    if end <= begin:
        raise ValueError("DTS CPU marker order is invalid")

    cpu_nodes = "\n".join(
        f'        cpu@{cpu} {{ device_type = "cpu"; compatible = "arm,armv8"; '
        f'reg = <0x{cpu:x}>; enable-method = "psci"; }};'
        for cpu in range(vcpu_count)
    )
    rendered = source[:begin] + "\n" + cpu_nodes + "\n        " + source[end:]

    memory_reg = re.compile(
        r"(memory@40000000\s*\{.*?\breg\s*=\s*<)[^>]+(>;\s*\})",
        re.DOTALL,
    )
    size_hi, size_lo = divmod(memory_bytes, 1 << 32)
    base_hi, base_lo = divmod(RAM_BASE, 1 << 32)
    cells = f"0x{base_hi:x} 0x{base_lo:x} 0x{size_hi:x} 0x{size_lo:x}"
    rendered, replacements = memory_reg.subn(
        lambda match: match.group(1) + cells + match.group(2),
        rendered,
    )
    if replacements != 1:
        raise ValueError("DTS template must contain exactly one Guest memory reg")
    return rendered


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--source",
        type=Path,
        default=Path(__file__).resolve().parents[1] / "dts" / "zerodroid-arm64-virt.dts",
    )
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--vcpu-count", type=int, default=4)
    parser.add_argument("--memory-bytes", type=int, default=1024 * 1024 * 1024)
    args = parser.parse_args()

    try:
        source = args.source.read_text(encoding="utf-8")
        output = render_dts(source, args.vcpu_count, args.memory_bytes)
    except (OSError, ValueError) as error:
        parser.error(str(error))

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(output, encoding="utf-8")
    print(
        f"Generated ARM64 Guest DTS: {args.output} "
        f"(vcpus={args.vcpu_count}, memory_bytes={args.memory_bytes})"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
