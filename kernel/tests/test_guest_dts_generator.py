import importlib.util
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "generate-guest-dts.py"
SPEC = importlib.util.spec_from_file_location("generate_guest_dts", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(MODULE)

TEMPLATE = (Path(__file__).resolve().parents[1] / "dts" / "zerodroid-arm64-virt.dts").read_text()


class GuestDtsGeneratorTests(unittest.TestCase):
    def test_generates_requested_cpu_topology(self):
        rendered = MODULE.render_dts(TEMPLATE, 8, 4 * 1024**3)
        self.assertEqual(rendered.count('compatible = "arm,armv8"'), 8)
        self.assertIn("cpu@7", rendered)
        self.assertNotIn("cpu@8", rendered)

    def test_encodes_memory_size_as_two_cells(self):
        rendered = MODULE.render_dts(TEMPLATE, 2, 8 * 1024**3)
        self.assertIn("reg = <0x0 0x40000000 0x2 0x0>;", rendered)
        self.assertEqual(rendered.count('compatible = "arm,armv8"'), 2)

    def test_rejects_zero_or_excessive_cpu_count(self):
        for count in (0, MODULE.MAX_VCPUS + 1):
            with self.subTest(count=count), self.assertRaises(ValueError):
                MODULE.render_dts(TEMPLATE, count, 1024**3)

    def test_rejects_invalid_memory_size(self):
        for size in (0, MODULE.MIN_RAM_BYTES - MODULE.PAGE_SIZE, MODULE.MAX_RAM_BYTES + MODULE.PAGE_SIZE):
            with self.subTest(size=size), self.assertRaises(ValueError):
                MODULE.render_dts(TEMPLATE, 4, size)

    def test_rejects_unaligned_memory_size(self):
        with self.assertRaises(ValueError):
            MODULE.render_dts(TEMPLATE, 4, MODULE.MIN_RAM_BYTES + 1)

    def test_requires_template_markers(self):
        with self.assertRaises(ValueError):
            MODULE.render_dts(TEMPLATE.replace(MODULE.CPU_BEGIN, ""), 4, 1024**3)


if __name__ == "__main__":
    unittest.main()
