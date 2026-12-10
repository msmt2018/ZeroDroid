#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PROFILE="${1:-android16-gki-6.12}"
WORKSPACE="${ZERODROID_KERNEL_WORKSPACE:-$ROOT/kernel/work/$PROFILE}"
OUT="${ZERODROID_KERNEL_OUT:-$ROOT/kernel/out/$PROFILE}"
MANIFEST_URL="https://android.googlesource.com/kernel/manifest"

case "$PROFILE" in
  android15-gki-6.6) BRANCH="common-android15-6.6" ;;
  android16-gki-6.12) BRANCH="common-android16-6.12" ;;
  android17-gki-6.18) BRANCH="common-android17-6.18" ;;
  *)
    echo "ERROR: unsupported GKI profile: $PROFILE" >&2
    echo "Supported: android15-gki-6.6, android16-gki-6.12, android17-gki-6.18" >&2
    exit 2
    ;;
esac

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
if [[ ! -d "$WORKSPACE/.repo" ]]; then
  repo init -u "$MANIFEST_URL" -b "$BRANCH" --repo-rev=stable
fi

repo -C "$WORKSPACE" sync -c --no-clone-bundle --no-tags

cd "$WORKSPACE"
if [[ ! -x tools/bazel ]]; then
  echo "ERROR: manifest checkout does not provide tools/bazel" >&2
  exit 5
fi

echo "Building ARM64 Guest GKI profile=$PROFILE branch=$BRANCH"
echo "Resolved manifest/project revisions should be captured for reproducibility."
tools/bazel run //common:kernel_aarch64_dist

DIST="$WORKSPACE/out/kernel_aarch64/dist"
if [[ ! -d "$DIST" ]]; then
  echo "ERROR: expected distribution directory missing: $DIST" >&2
  exit 6
fi

mkdir -p "$OUT"
cp -a "$DIST/." "$OUT/"
(
  cd "$OUT"
  find . -type f -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
)

echo "GKI distribution copied to: $OUT"
echo "SHA-256 inventory: $OUT/SHA256SUMS"
