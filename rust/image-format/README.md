# zerovm-image-format

Initial Rust parsing boundary for untrusted image metadata.

The first parser validates the fixed Android sparse-image header only. It does not decode chunks, write images, validate AVB, parse LP metadata, or claim that an image is bootable. All input is borrowed; the parser performs no heap allocation and rejects malformed sizes before arithmetic.

Run tests with:

```sh
cargo test --manifest-path rust/image-format/Cargo.toml
```
