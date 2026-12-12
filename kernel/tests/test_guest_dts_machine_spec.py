import json
import tempfile
import unittest
from pathlib import Path
import importlib.util

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "generate-guest-dts-from-spec.py"
SPEC = importlib.util.spec_from_file_location("guest_dts_from_spec", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(MODULE)


def valid_spec():
    return {
        "architecture": "aarch64",
        "vcpu_count": 4,
        "memory_bytes": 1024 * 1024 * 1024,
        "page_size": 4096,
        "memory_regions": [{
            "guest_phys_addr": 0x40000000,
            "size_bytes": 1024 * 1024 * 1024,
            "kind": "ram",
        }],
    }


class GuestDtsMachineSpecTests(unittest.TestCase):
    def write_spec(self, value):
        handle = tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", delete=False)
        with handle:
            json.dump(value, handle)
        self.addCleanup(Path(handle.name).unlink, missing_ok=True)
        return Path(handle.name)

    def test_accepts_rust_machine_spec_export_shape(self):
        path = self.write_spec(valid_spec())
        self.assertEqual(MODULE.load_spec(path), (4, 1024 * 1024 * 1024))

    def test_rejects_non_arm64_architecture(self):
        value = valid_spec()
        value["architecture"] = "x86_64"
        with self.assertRaises(ValueError):
            MODULE.load_spec(self.write_spec(value))

    def test_rejects_ram_base_outside_fixed_platform_map(self):
        value = valid_spec()
        value["memory_regions"][0]["guest_phys_addr"] += 0x1000
        with self.assertRaises(ValueError):
            MODULE.load_spec(self.write_spec(value))

    def test_rejects_overlapping_regions(self):
        value = valid_spec()
        value["memory_regions"].append({
            "guest_phys_addr": 0x50000000,
            "size_bytes": 4096,
            "kind": "reserved",
        })
        with self.assertRaises(ValueError):
            MODULE.load_spec(self.write_spec(value))

    def test_rejects_memory_total_mismatch(self):
        value = valid_spec()
        value["memory_regions"][0]["size_bytes"] -= 4096
        with self.assertRaises(ValueError):
            MODULE.load_spec(self.write_spec(value))


if __name__ == "__main__":
    unittest.main()
