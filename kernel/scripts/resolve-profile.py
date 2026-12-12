#!/usr/bin/env python3
"""Resolve a ZeroDroid GKI profile from the repository's single profile registry."""
import json
import pathlib
import sys

registry = pathlib.Path(__file__).resolve().parents[1] / "profiles.json"
try:
    data = json.loads(registry.read_text(encoding="utf-8"))
    profiles = data["profiles"]
    name = sys.argv[1]
    profile = profiles[name]
    if profile["architecture"] != "arm64":
        raise ValueError(f"profile architecture is not arm64: {name}")
    print(profile["manifest_branch"])
except (IndexError, KeyError, TypeError, ValueError, json.JSONDecodeError) as error:
    print(f"ERROR: invalid or unknown GKI profile: {error}", file=sys.stderr)
    sys.exit(2)
