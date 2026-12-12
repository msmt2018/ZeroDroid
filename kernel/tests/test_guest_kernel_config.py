import importlib.util
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "scripts" / "validate-guest-kernel.py"
SPEC = importlib.util.spec_from_file_location("validate_guest_kernel", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(MODULE)


class GuestKernelConfigTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.config = self.root / ".config"
        self.modules = self.root / "modules"
        self.modules.mkdir()
        self.contract = Path(__file__).resolve().parents[1] / "guest-device-contract.json"

    def tearDown(self):
        self.temp.cleanup()

    def write_valid_inputs(self):
        self.config.write_text("\n".join([
            "CONFIG_PCI=y",
            "CONFIG_PCI_HOST_GENERIC=y",
            "CONFIG_VIRTIO_PCI=m",
            "CONFIG_VIRTIO_BLK=m",
            "CONFIG_VIRTIO_CONSOLE=m",
            "CONFIG_SERIAL_AMBA_PL011_CONSOLE=y",
            "CONFIG_ANDROID_BINDER_IPC=y",
            "CONFIG_ANDROID_BINDERFS=y",
            "CONFIG_EXT4_FS=y",
            "CONFIG_F2FS_FS=y",
            "CONFIG_DM_VERITY=y",
            "CONFIG_OVERLAY_FS=y",
        ]) + "\n", encoding="utf-8")
        for module in ("virtio_pci", "virtio_blk", "virtio_console"):
            (self.modules / (module + ".ko")).write_bytes(b"fixture")

    def test_accepts_complete_guest_kernel_contract(self):
        self.write_valid_inputs()
        self.assertEqual(MODULE.validate(self.config, self.modules, self.contract), [])

    def test_rejects_missing_or_disabled_required_config(self):
        self.write_valid_inputs()
        self.config.write_text(self.config.read_text().replace("CONFIG_PCI=y", "# CONFIG_PCI is not set"))
        errors = MODULE.validate(self.config, self.modules, self.contract)
        self.assertTrue(any("CONFIG_PCI: expected y, found n" in error for error in errors))

    def test_rejects_wrong_module_mode(self):
        self.write_valid_inputs()
        self.config.write_text(self.config.read_text().replace("CONFIG_VIRTIO_BLK=m", "CONFIG_VIRTIO_BLK=y"))
        errors = MODULE.validate(self.config, self.modules, self.contract)
        self.assertTrue(any("CONFIG_VIRTIO_BLK: expected m, found y" in error for error in errors))

    def test_rejects_missing_loadable_module_artifact(self):
        self.write_valid_inputs()
        (self.modules / "virtio_blk.ko").unlink()
        errors = MODULE.validate(self.config, self.modules, self.contract)
        self.assertTrue(any("virtio_blk.ko" in error for error in errors))

    def test_rejects_conflicting_duplicate_config_symbols(self):
        self.write_valid_inputs()
        with self.config.open("a", encoding="utf-8") as output:
            output.write("CONFIG_PCI=n\n")
        with self.assertRaises(ValueError):
            MODULE.validate(self.config, self.modules, self.contract)


if __name__ == "__main__":
    unittest.main()
