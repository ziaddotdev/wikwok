package com.ziadev.wikwok.validation

/**
 * Hard limits verified against WhatsApp's official sticker & sound-sticker documentation.
 * Decimal byte ceilings are used conservatively so every exported file passes both
 * decimal (100,000) and binary (102,400) checks across WhatsApp Android and iOS.
 */
object WhatsAppSpecs {
    const val STICKER_WIDTH_PX = 512
    const val STICKER_HEIGHT_PX = 512
    const val TRAY_ICON_WIDTH_PX = 96
    const val TRAY_ICON_HEIGHT_PX = 96

    const val MAX_STATIC_WEBP_BYTES = 100_000
    const val MAX_ANIMATED_WEBP_BYTES = 500_000
    const val MAX_TRAY_ICON_BYTES = 50_000

    const val MAX_SOUND_BYTES = 256_000
    const val RECOMMENDED_SOUND_BYTES = 100_000
    const val MAX_DURATION_MS = 10_000L
    const val MIN_FRAME_DURATION_MS = 8
    const val TARGET_SAMPLE_RATE_HZ = 48_000
    const val TARGET_CHANNELS = 1 // Mono
    const val TARGET_LUFS = -16.0
    const val PEAK_LIMIT_DBFS = -1.0

    const val MIN_PACK_STICKERS = 3
    const val MAX_PACK_STICKERS = 30
    const val MAX_FILENAME_LEN = 128

    const val DEFAULT_WHITE_STROKE_PX = 8f

    const val MIN_WA_ANDROID_SOUND_VERSION = "2.26.48.10"
    const val MIN_WA_IOS_SOUND_VERSION = "2.26.48.23"

    const val WA_PACKAGE = "com.whatsapp"
    const val WA_BUSINESS_PACKAGE = "com.whatsapp.w4b"
    const val WA_ENABLE_PACK_ACTION = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"

    const val EXTRA_PACK_ID = "sticker_pack_id"
    const val EXTRA_PACK_AUTHORITY = "sticker_pack_authority"
    const val EXTRA_PACK_NAME = "sticker_pack_name"

    /**
     * Compares dotted numeric version strings (e.g., "2.26.48.10" vs "2.26.50.1").
     * Strips any trailing non-numeric suffix (e.g., "-beta").
     * Returns negative if [a] < [b], 0 if equal, positive if [a] > [b].
     */
    fun compareVersions(a: String, b: String): Int {
        val partsA = a.trim().split(".").map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val partsB = b.trim().split(".").map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    fun supportsSoundStickersAndroid(versionName: String?): Boolean {
        if (versionName.isNullOrBlank()) return false
        return compareVersions(versionName, MIN_WA_ANDROID_SOUND_VERSION) >= 0
    }
}
