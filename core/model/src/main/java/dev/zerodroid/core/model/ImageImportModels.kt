package dev.zerodroid.core.model

/**
 * Typed domain contract for the Host-side ROM/firmware import pipeline.
 *
 * These records describe inspection state only. They do not imply that an image
 * has been installed, that AVB has been verified, or that a Guest can boot it.
 */
enum class ImportKind {
    ROM, OTA_PACKAGE, PARTITION_IMAGE, FIRMWARE_BUNDLE, KERNEL_IMAGE, DEVICE_TREE
}

enum class ImportStage {
    QUEUED, COPYING, IDENTIFYING, INSPECTING, RESOLVING_PARTITIONS,
    CHECKING_AVB, CHECKING_COMPATIBILITY, READY, REJECTED, FAILED, CANCELLED
}

enum class ImageFormat {
    UNKNOWN, ZIP, OTA_PAYLOAD, ANDROID_SPARSE, RAW_PARTITION,
    SUPER_LP, ANDROID_BOOT, ANDROID_VENDOR_BOOT, ANDROID_INIT_BOOT, ARM64_KERNEL_IMAGE,
    AVB_VBMETA, DTB, DTBO, EXT4, EROFS, F2FS
}

enum class CompatibilityStatus {
    UNKNOWN, COMPATIBLE, INCOMPATIBLE, PARTIAL, UNSUPPORTED
}

data class ImportArtifactId(val value: String) {
    init {
        require(value.isNotBlank() && value.length <= 128) {
            "ImportArtifactId must contain 1..128 non-blank characters"
        }
    }
}

/** Persisted URI permission is managed by the Android data layer, not this model. */
data class ImportSource(
    val uri: String,
    val displayName: String,
    val declaredSizeBytes: Long?,
    val sha256: String? = null
) {
    init {
        require(uri.isNotBlank()) { "ImportSource.uri must not be blank" }
        require(displayName.isNotBlank()) { "ImportSource.displayName must not be blank" }
        require(declaredSizeBytes == null || declaredSizeBytes >= 0L) {
            "ImportSource.declaredSizeBytes must be non-negative"
        }
        require(sha256 == null || sha256.matches(Regex("^[a-fA-F0-9]{64}$"))) {
            "ImportSource.sha256 must be a 64-character hexadecimal digest"
        }
    }
}

data class ImportArtifact(
    val id: ImportArtifactId,
    val kind: ImportKind,
    val source: ImportSource,
    val stage: ImportStage,
    val detectedFormat: ImageFormat = ImageFormat.UNKNOWN,
    val progressPermille: Int = 0,
    val bytesProcessed: Long = 0L,
    val diagnosticCode: String? = null
) {
    init {
        require(progressPermille in 0..1000) { "progressPermille must be in 0..1000" }
        require(bytesProcessed >= 0L) { "bytesProcessed must be non-negative" }
        require(diagnosticCode == null || diagnosticCode.length <= 160) {
            "diagnosticCode must be at most 160 characters"
        }
        if (stage == ImportStage.READY) require(progressPermille == 1000) {
            "READY artifacts must have completed progress"
        }
    }
}

data class PartitionDescriptor(
    val name: String,
    val imageFormat: ImageFormat,
    val sizeBytes: Long,
    val logical: Boolean,
    val readOnly: Boolean,
    val sourceArtifactId: ImportArtifactId
) {
    init {
        require(name.matches(Regex("^[A-Za-z0-9_.-]{1,128}$"))) {
            "Partition name contains unsupported characters"
        }
        require(sizeBytes > 0L) { "Partition size must be positive" }
    }
}

data class GuestProfileCompatibility(
    val profileId: String,
    val profileRevision: String,
    val status: CompatibilityStatus,
    val blockers: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    init {
        require(profileId.isNotBlank()) { "profileId must not be blank" }
        require(profileRevision.isNotBlank()) { "profileRevision must not be blank" }
        require((blockers + warnings).all { it.isNotBlank() && it.length <= 256 }) {
            "Compatibility diagnostics must be non-blank and at most 256 characters"
        }
        if (status == CompatibilityStatus.COMPATIBLE) require(blockers.isEmpty()) {
            "A compatible profile cannot contain blockers"
        }
    }
}

/**
 * Immutable result of bounded image inspection. A READY import is not automatically
 * an installed system: deployment is a separate, explicit operation.
 */
data class ParsedSystem(
    val id: String,
    val displayName: String,
    val sourceArtifactIds: List<ImportArtifactId>,
    val partitions: List<PartitionDescriptor>,
    val compatibility: List<GuestProfileCompatibility>,
    val sourceSha256: String?,
    val inspectedAtEpochMillis: Long
) {
    init {
        require(id.isNotBlank() && id.length <= 128) { "ParsedSystem.id must contain 1..128 characters" }
        require(displayName.isNotBlank()) { "ParsedSystem.displayName must not be blank" }
        require(sourceArtifactIds.isNotEmpty()) { "ParsedSystem requires at least one source artifact" }
        require(sourceArtifactIds.distinct().size == sourceArtifactIds.size) {
            "ParsedSystem source artifact IDs must be unique"
        }
        require(partitions.isNotEmpty()) { "ParsedSystem requires at least one partition" }
        require(partitions.map { it.name }.distinct().size == partitions.size) {
            "ParsedSystem partition names must be unique"
        }
        require(sourceSha256 == null || sourceSha256.matches(Regex("^[a-fA-F0-9]{64}$"))) {
            "ParsedSystem.sourceSha256 must be a 64-character hexadecimal digest"
        }
        require(inspectedAtEpochMillis >= 0L) { "inspectedAtEpochMillis must be non-negative" }
    }
}
