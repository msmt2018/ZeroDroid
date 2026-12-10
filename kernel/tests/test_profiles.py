import json
import pathlib
import subprocess
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
REGISTRY = ROOT / "kernel" / "profiles.json"
RESOLVER = ROOT / "kernel" / "scripts" / "resolve-profile.py"


class GkiProfileRegistryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = json.loads(REGISTRY.read_text(encoding="utf-8"))
        cls.profiles = cls.data["profiles"]

    def test_schema_and_required_fields(self):
        self.assertEqual(self.data["schema_version"], 1)
        self.assertEqual(
            set(self.profiles),
            {"android15-gki-6.6", "android16-gki-6.12", "android17-gki-6.18"},
        )
        for name, profile in self.profiles.items():
            with self.subTest(profile=name):
                self.assertEqual(profile["architecture"], "arm64")
                self.assertEqual(
                    profile["manifest_url"],
                    "https://android.googlesource.com/kernel/manifest",
                )
                self.assertTrue(profile["manifest_branch"].startswith("common-android"))
                self.assertEqual(profile["bazel_target"], "//common:kernel_aarch64_dist")
                self.assertTrue(profile["system_family"].startswith("Android "))

    def test_resolver_matches_registry(self):
        for name, profile in self.profiles.items():
            with self.subTest(profile=name):
                result = subprocess.run(
                    ["python3", str(RESOLVER), name],
                    check=True,
                    capture_output=True,
                    text=True,
                )
                self.assertEqual(result.stdout.strip(), profile["manifest_branch"])

    def test_unknown_profile_rejected(self):
        result = subprocess.run(
            ["python3", str(RESOLVER), "qemu-fallback"],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 2)
        self.assertIn("ERROR:", result.stderr)


if __name__ == "__main__":
    unittest.main()
