package dev.zerodroid.core.model

/**
 * Validated Guest device identity configuration.
 *
 * Values are configuration inputs only. They become observable inside Android
 * Guest only when the corresponding virtual device and Guest HAL/RIL exist.
 */
data class GuestDeviceIdentity(
    val serialNumber: String,
    val wifiMacAddress: String,
    val imei: String? = null
) {
    init {
        require(serialNumber.isNotBlank() && serialNumber.length <= 64) {
            "serialNumber must contain 1..64 characters"
        }
        require(wifiMacAddress.matches(Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$"))) {
            "wifiMacAddress must be a colon-separated six-byte MAC address"
        }
        require(wifiMacAddress.startsWith("02:") || wifiMacAddress.startsWith("06:") ||
            wifiMacAddress.startsWith("0A:") || wifiMacAddress.startsWith("0E:")) {
            "wifiMacAddress must be locally administered and unicast"
        }
        require(imei == null || imei.matches(Regex("^[0-9]{15}$"))) {
            "IMEI must contain exactly 15 decimal digits"
        }
    }

    /** Explicitly states whether an IMEI was requested; not proof of RIL support. */
    val requestsTelephonyIdentity: Boolean
        get() = imei != null
}
