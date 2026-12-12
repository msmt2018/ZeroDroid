//! Bounded, allocation-free signature probing for imported Android image files.
//!
//! A detected signature is only a parser-routing hint. It is not proof that the
//! complete image is structurally valid, signed, trusted, or bootable.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ImageProbe {
    AndroidSparse,
    AndroidBoot,
    AndroidVendorBoot,
    AvbVbmeta,
    AndroidPayload,
    ZipArchive,
    Arm64LinuxImage,
    FlattenedDeviceTree,
    Unknown,
}

impl ImageProbe {
    pub const fn label(self) -> &'static str {
        match self {
            Self::AndroidSparse => "ANDROID_SPARSE",
            Self::AndroidBoot => "ANDROID_BOOT",
            Self::AndroidVendorBoot => "ANDROID_VENDOR_BOOT",
            Self::AvbVbmeta => "AVB_VBMETA",
            Self::AndroidPayload => "ANDROID_PAYLOAD",
            Self::ZipArchive => "ZIP_ARCHIVE",
            Self::Arm64LinuxImage => "ARM64_LINUX_IMAGE",
            Self::FlattenedDeviceTree => "FLATTENED_DEVICE_TREE",
            Self::Unknown => "UNKNOWN",
        }
    }
}

/// Identifies a known top-level signature without reading beyond the supplied prefix.
pub fn probe_image_prefix(prefix: &[u8]) -> ImageProbe {
    if prefix.len() >= 8 && &prefix[..8] == b"ANDROID!" {
        return ImageProbe::AndroidBoot;
    }
    if prefix.len() >= 8 && &prefix[..8] == b"VNDRBOOT" {
        return ImageProbe::AndroidVendorBoot;
    }
    if prefix.len() >= 4 {
        let magic = [prefix[0], prefix[1], prefix[2], prefix[3]];
        if magic == 0xed26_ff3au32.to_le_bytes() {
            return ImageProbe::AndroidSparse;
        }
        if &magic == b"AVB0" {
            return ImageProbe::AvbVbmeta;
        }
        if magic == 0xd00d_feed_u32.to_be_bytes() {
            return ImageProbe::FlattenedDeviceTree;
        }
        if &magic == b"CrAU" {
            return ImageProbe::AndroidPayload;
        }
        if magic == [0x50, 0x4b, 0x03, 0x04] {
            return ImageProbe::ZipArchive;
        }
    }
    if prefix.len() >= 60 && prefix[56..60] == 0x644d_5241u32.to_le_bytes() {
        return ImageProbe::Arm64LinuxImage;
    }
    ImageProbe::Unknown
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn identifies_supported_image_signatures() {
        assert_eq!(probe_image_prefix(&0xed26_ff3au32.to_le_bytes()), ImageProbe::AndroidSparse);
        assert_eq!(probe_image_prefix(b"ANDROID!"), ImageProbe::AndroidBoot);
        assert_eq!(probe_image_prefix(b"VNDRBOOT"), ImageProbe::AndroidVendorBoot);
        assert_eq!(probe_image_prefix(b"AVB0"), ImageProbe::AvbVbmeta);
        assert_eq!(probe_image_prefix(b"CrAU"), ImageProbe::AndroidPayload);
        assert_eq!(probe_image_prefix(&[0x50, 0x4b, 0x03, 0x04]), ImageProbe::ZipArchive);
        let mut kernel = [0_u8; 64];
        kernel[56..60].copy_from_slice(&0x644d_5241u32.to_le_bytes());
        assert_eq!(probe_image_prefix(&kernel), ImageProbe::Arm64LinuxImage);
        assert_eq!(probe_image_prefix(&0xd00d_feed_u32.to_be_bytes()), ImageProbe::FlattenedDeviceTree);
    }

    #[test]
    fn unknown_and_truncated_prefixes_are_safe() {
        assert_eq!(probe_image_prefix(&[]), ImageProbe::Unknown);
        assert_eq!(probe_image_prefix(b"ANDR"), ImageProbe::Unknown);
        assert_eq!(probe_image_prefix(b"not an image"), ImageProbe::Unknown);
    }

    #[test]
    fn zip_signature_is_not_misreported_as_ota() {
        assert_eq!(probe_image_prefix(&[0x50, 0x4b, 0x03, 0x04]), ImageProbe::ZipArchive);
    }
}
