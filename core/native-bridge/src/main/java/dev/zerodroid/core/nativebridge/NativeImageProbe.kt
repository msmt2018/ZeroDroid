package dev.zerodroid.core.nativebridge

/** Top-level signature only; full structural and cryptographic validation is separate. */
enum class NativeImageProbe(val wireValue: Int) {
    UNKNOWN(0), ANDROID_SPARSE(1), ANDROID_BOOT(2), ANDROID_VENDOR_BOOT(3),
    AVB_VBMETA(4), ANDROID_PAYLOAD(5), ZIP_ARCHIVE(6), ARM64_LINUX_IMAGE(7), FLATTENED_DEVICE_TREE(8);
    companion object {
        fun fromWireValue(value: Int): NativeImageProbe =
            entries.firstOrNull { it.wireValue == value } ?: UNKNOWN
    }
}
