#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "\${BASH_SOURCE[0]}")/../.." && pwd)"
PROFILE="\${1:-android16-gki-6.12}"
BRANCH="$(python3 "$ROOT/kernel/scripts/resolve-profile.py" "$PROFILE")"
WORKSPACE="\${ZERODROID_KERNEL_WORKSPACE:-$ROOT/kernel/work/$PROFILE}"
OUT="\${ZERODROID_KERNEL_OUT:-$ROOT/kernel/out/$PROFILE}"
MANIFEST_URL="https://android.googlesource.com/kernel/manifest"

if [[ "$(uname -s)" != "Linux" || "$(uname -m)" != "x86_64" ]]; then
  echo "ERROR: AOSP kernel hermetic build is currently provisioned for Linux x86_64 hosts." >&2
  exit 3
fi

for tool in git repo python3; do
  command -v "$tool" >/dev/null 2>&1 || {
    echo "ERROR: required tool not found: $tool" >&2
    exit 4
  }
done

mkdir -p "$WORKSPACE" "$OUT"
WORKSPACE="$(cd "$WORKSPACE" && pwd)"
OUT="$(cd "$OUT" && pwd)"

# repo init must run inside the intended kernel workspace, not the ZeroDroid
# checkout. Keeping this explicit prevents accidental creation of ROOT/.repo.
if [[ ! -d "$WORKSPACE/.repo" ]]; then
  (
    cd "$WORKSPACE"
    repo init -u "$MANIFEST_URL" -b "$BRANCH" --repo-rev=stable
  )
fi

(
  cd "$WORKSPACE"
  repo sync -c --no-clone-bundle --no-tags
  repo manifest -r -o "$OUT/manifest-pinned.xml"
  repo version > "$OUT/repo-version.txt" 2>&1 || true
)

cd "$WORKSPACE"
if [[ ! -x tools/bazel ]]; then
  echo "ERROR: manifest checkout does not provide tools/bazel" >&2
  exit 5
fi

echo "Building ARM64 Guest GKI profile=$PROFILE branch=$BRANCH"
echo "Pinned repo manifest: $OUT/manifest-pinned.xml"
tools/bazel run //common:kernel_aarch64_dist 2>&1 | tee "$OUT/build.log"
tools/bazel --version > "$OUT/bazel-version.txt" 2>&1 || true

DIST="$WORKSPACE/out/kernel_aarch64/dist"
if [[ ! -d "$DIST" ]]; then
  echo "ERROR: expected distribution directory missing: $DIST" >&2
  exit 6
fi

cp -a "$DIST/." "$OUT/"
(
  cd "$OUT"
  find . -type f ! -name SHA256SUMS ! -name build-provenance.json -print0 \
    | sort -z | xargs -0 sha256sum > SHA256SUMS
)

python3 - "$OUT" "$PROFILE" "$BRANCH" "$MANIFEST_URL" <<'PY'
import hashlib
import json
import platform
import sys
from datetime import datetime, timezone
from pathlib import Path

out = Path(sys.argv[1])
profile, branch, manifest_url = sys.argv[2:5]

def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

manifest = out / "manifest-pinned.xml"
inventory = out / "SHA256SUMS"
provenance = {
    "schema_version": 1,
    "profile": profile,
    "architecture": "arm64",
    "manifest_url": manifest_url,
    "manifest_branch": branch,
    "manifest_file": manifest.name,
    "manifest_sha256": sha256(manifest),
    "bazel_target": "//common:kernel_aarch64_dist",
    "artifact_inventory": inventory.name,
    "artifact_inventory_sha256": sha256(inventory),
    "repo_version": (out / "repo-version.txt").read_text(encoding="utf-8", errors="replace").strip(),
    "bazel_version": (out / "bazel-version.txt").read_text(encoding="utf-8", errors="replace").strip(),
    "host_platform": platform.platform(),
    "built_at_utc": datetime.now(timezone.utc).isoformat(),
}
(out / "build-provenance.json").write_text(
    json.dumps(provenance, indent=2, sort_keys=True) + "\n",
    encoding="utf-8",
)
PY

echo "GKI distribution copied to: $OUT"
echo "Pinned source manifest: $OUT/manifest-pinned.xml"
echo "Build provenance: $OUT/build-provenance.json"
echo "SHA-256 inventory: $OUT/SHA256SUMS"
