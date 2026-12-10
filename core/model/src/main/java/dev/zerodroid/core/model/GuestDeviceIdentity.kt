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
        require(wifiMacAddress.matches(MAC_PATTERN)) {
            "wifiMacAddress must be a colon-separated six-byte MAC address"
        }
        val firstOctet = wifiMacAddress.substringBefore(':').toInt(16)
        require((firstOctet and 0x01) == 0) {
            "wifiMacAddress must be unicast"
        }
        require((firstOctet and 0x02) != 0) {
            "wifiMacAddress must be locally administered"
        }
        require(imei == null || isValidImei(imei)) {
            "IMEI must contain 15 decimal digits and a valid Luhn check digit"
        }
    }

    /** Explicitly states whether an IMEI was requested; not proof of RIL support. */
    val requestsTelephonyIdentity: Boolean
        get() = imei != null

    private companion object {
        val MAC_PATTERN = Regex("^[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}$")

        fun isValidImei(value: String): Boolean {
            if (!value.matches(Regex("^[0-9]{15}$"))) return false
            var sum = 0
            value.forEachIndexed { index, char ->
                var digit = char.digitToInt()
                // IMEI uses the Luhn transform on every second digit from the right.
                if ((value.length - 1 - index) % 2 == 1) {
                    digit *= 2
                    if (digit > 9) digit -= 9
                }
                sum += digit
            }
            return sum % 10 == 0
        }
    }
}
