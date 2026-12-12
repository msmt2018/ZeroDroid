#!/usr/bin/env python3
"""Validate a built ARM64 GKI .config and required loadable modules."""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

CONFIG_LINE = re.compile(r"^(CONFIG_[A-Z0-9_]+)=(.*)$")
UNSET_LINE = re.compile(r"^# (CONFIG_[A-Z0-9_]+) is not set$")


def read_config(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for number, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = raw.strip()
        match = CONFIG_LINE.match(line)
        if match:
            key, value = match.groups()
        else:
            unset = UNSET_LINE.match(line)
            if not unset:
                continue
            key, value = unset.group(1), "n"
        previous = values.get(key)
        if previous is not None and previous != value:
            raise ValueError(f"{path}:{number}: conflicting values for {key}: {previous} vs {value}")
        values[key] = value
    return values


def module_present(root: Path, name: str) -> bool:
    suffixes = (".ko", ".ko.gz", ".ko.xz", ".ko.zst")
    return any(path.is_file() for suffix in suffixes for path in root.rglob(name + suffix))


def validate(config_path: Path, modules_dir: Path, contract_path: Path) -> list[str]:
    contract = json.loads(contract_path.read_text(encoding="utf-8"))
    if contract.get("schema_version") != 1:
        raise ValueError("unsupported guest device contract schema_version")
    config = read_config(config_path)
    errors: list[str] = []
    for symbol, expected in contract["required_config"].items():
        actual = config.get(symbol, "n")
        if actual != expected:
            errors.append(f"{symbol}: expected {expected}, found {actual}")
    for module in contract["required_modules"]:
        if not module_present(modules_dir, module):
            errors.append(f"required module artifact missing: {module}.ko[.gz|.xz|.zst]")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", required=True, type=Path, help="final Linux .config from the GKI build")
    parser.add_argument("--modules-dir", required=True, type=Path, help="root directory containing built .ko modules")
    parser.add_argument(
        "--contract",
        type=Path,
        default=Path(__file__).resolve().parents[1] / "guest-device-contract.json",
    )
    args = parser.parse_args()
    if not args.config.is_file():
        parser.error(f"config file does not exist: {args.config}")
    if not args.modules_dir.is_dir():
        parser.error(f"modules directory does not exist: {args.modules_dir}")
    try:
        errors = validate(args.config, args.modules_dir, args.contract)
    except (OSError, ValueError, json.JSONDecodeError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2
    if errors:
        print("Guest GKI device contract: FAILED")
        for error in errors:
            print(f" - {error}")
        return 1
    print("Guest GKI device contract: PASSED")
    print(f" - contract: {args.contract}")
    print(f" - config: {args.config}")
    print(f" - modules: {args.modules_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
