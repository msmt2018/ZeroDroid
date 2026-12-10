#!/usr/bin/env python3
"""Audit the serialized ZeroDroid ARM64 Guest DTB using device-tree-compiler."""

from __future__ import annotations

import argparse
import re
import shutil
import subprocess
import sys
from pathlib import Path

REQUIRED_COMPATIBLES = (
    "zerodroid,arm64-virt", "arm,psci-1.0", "arm,gic-v3",
    "arm,armv8-timer", "arm,pl011", "pci-host-ecam-generic",
)
REQUIRED_TEXT = (
    'model = "ZeroDroid ARM64 Virtual Guest"',
    'stdout-path = "serial0:115200n8"',
    'device_type = "memory"',
    'enable-method = "psci"',
    'method = "hvc"',
    'status = "okay"',
)
REQUIRED_CELLS = (
    0x40000000, 0x08000000, 0x080A0000, 0x09000000,
    0x30000000, 0x10000000, 0x01000000, 0x00F60000,
)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("dtb", type=Path, help="compiled flattened device tree")
    parser.add_argument("--dtc", default="dtc", help="device-tree-compiler executable")
    args = parser.parse_args()

    executable = shutil.which(args.dtc)
    if executable is None:
        print(f"ERROR: device-tree compiler not found: {args.dtc}", file=sys.stderr)
        return 2
    if not args.dtb.is_file():
        parser.error(f"DTB does not exist: {args.dtb}")

    try:
        result = subprocess.run(
            [executable, "-I", "dtb", "-O", "dts", str(args.dtb)],
            check=True, capture_output=True, text=True,
        )
    except subprocess.CalledProcessError as error:
        print(error.stderr, file=sys.stderr)
        return 1

    source = result.stdout
    string_values = [
        item
        for quoted in re.findall(r'"([^"]*)"', source)
        for item in quoted.split(r"\0")
    ]
    errors = []
    for compatible in REQUIRED_COMPATIBLES:
        if compatible not in string_values:
            errors.append(f"required compatible missing: {compatible}")
    for value in REQUIRED_TEXT:
        if value not in source:
            errors.append(f"required DT property missing: {value}")

    cells = {int(value, 16) for value in re.findall(r"0x([0-9a-fA-F]+)", source)}
    for cell in REQUIRED_CELLS:
        if cell not in cells:
            errors.append(f"required address/size cell missing: 0x{cell:x}")

    pci_node = re.search(r"pci@30000000\s*\{(?P<body>.*?)\n\s*\};", source, re.S)
    if pci_node is None:
        errors.append("PCI ECAM node pci@30000000 missing")
    else:
        pci_body = pci_node.group("body")
        if not re.search(
            r"reg\s*=\s*<0x0+\s+0x30000000\s+0x0+\s+0x10000000>",
            pci_body,
        ):
            errors.append("PCI ECAM must map 256 MiB at 0x30000000 for buses 0..255")
        if not re.search(r"bus-range\s*=\s*<0x0+\s+0xff>", pci_body):
            errors.append("PCI bus-range must cover buses 0..255")
        if "interrupt-map =" not in pci_body:
            errors.append("PCI INTx interrupt-map missing")

    if "interrupt-parent =" not in source:
        errors.append("root interrupt-parent missing")

    for compatible in ("arm,psci-1.0", "arm,gic-v3", "arm,armv8-timer", "pci-host-ecam-generic"):
        if string_values.count(compatible) != 1:
            errors.append(f"expected exactly one {compatible} node")
    if string_values.count("arm,armv8") != 4:
        errors.append("expected exactly four ARMv8 CPU nodes")

    if errors:
        print("Guest DTB contract: FAILED")
        for error in errors:
            print(f" - {error}")
        return 1

    print("Guest DTB contract: PASSED")
    print(f" - DTB: {args.dtb}")
    print(" - four ARMv8 CPUs, RAM, PSCI/HVC, GICv3, timer, PL011 and 256 MiB PCI ECAM")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
