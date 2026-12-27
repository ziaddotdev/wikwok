package com.ziadev.wikwok.validation

import com.ziadev.wikwok.media.AnimatedWebpMuxer
import com.ziadev.wikwok.media.NoEditListMp4Muxer
import com.ziadev.wikwok.media.OggOpusMuxer

/**
 * Release-gate binary validator checking every hard WhatsApp requirement before a sticker or pack
 * is allowed to reach export.
 */
object WhatsAppValidator {

    enum class Severity { ERROR, WARNING }

    enum class IssueCode {
        INVALID_FILENAME,
        INVALID_IMAGE_FORMAT,
        WRONG_DIMENSIONS,
        IMAGE_TOO_LARGE,
        IMAGE_TYPE_MISMATCH,
        DURATION_EXCEEDED,
        FRAME_TOO_SHORT,
        FIRST_FRAME_INCOMPLETE,
        TRAY_ICON_INVALID,
        INVALID_AUDIO_FORMAT,
        AUDIO_EXTENSION_MISMATCH,
        AUDIO_TOO_LARGE,
        AUDIO_ABOVE_RECOMMENDED,
        AUDIO_DURATION_EXCEEDED,
        AUDIO_NOT_MONO,
        AUDIO_OPUS_TIMESTAMP_GAP,
        AUDIO_OPUS_BAD_CRC,
        AUDIO_M4A_HAS_EDIT_LIST,
        PACK_TOO_FEW_STICKERS,
        PACK_TOO_MANY_STICKERS,
        PACK_MIXED_ANIMATION_TYPES,
        PACK_NAME_EMPTY,
    }

    data class ValidationIssue(
        val code: IssueCode,
        val severity: Severity,
        val message: String,
    )

    data class ValidationReport(
        val issues: List<ValidationIssue>,
    ) {
        val errors: List<ValidationIssue> get() = issues.filter { it.severity == Severity.ERROR }
        val warnings: List<ValidationIssue> get() = issues.filter { it.severity == Severity.WARNING }
        val isValid: Boolean get() = errors.isEmpty()
    }

    data class StickerValidationInput(
        val imageFileName: String,
        val imageBytes: ByteArray,
        val expectAnimated: Boolean,
        val soundFileName: String? = null,
        val soundBytes: ByteArray? = null,
    )

    data class PackValidationInput(
        val packId: String,
        val name: String,
        val isAnimated: Boolean,
        val trayIconBytes: ByteArray,
        val trayIconWidth: Int,
        val trayIconHeight: Int,
        val stickers: List<StickerValidationInput>,
    )

    fun isSafeFileName(name: String): Boolean {
        if (name.isBlank() || name.length > WhatsAppSpecs.MAX_FILENAME_LEN) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return true
    }

    fun validateStickerImage(
        fileName: String,
        bytes: ByteArray,
        expectAnimated: Boolean,
    ): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        if (!isSafeFileName(fileName) || !fileName.lowercase().endsWith(".webp")) {
            issues.add(ValidationIssue(IssueCode.INVALID_FILENAME, Severity.ERROR, "Sticker file must be a safe .webp filename"))
        }
        val meta = AnimatedWebpMuxer.parseMetadata(bytes)
        if (!meta.isValidRiffWebp) {
            issues.add(ValidationIssue(IssueCode.INVALID_IMAGE_FORMAT, Severity.ERROR, meta.error ?: "Invalid WebP container"))
            return ValidationReport(issues)
        }
        if (meta.width != WhatsAppSpecs.STICKER_WIDTH_PX || meta.height != WhatsAppSpecs.STICKER_HEIGHT_PX) {
            issues.add(
                ValidationIssue(
                    IssueCode.WRONG_DIMENSIONS,
                    Severity.ERROR,
                    "Expected 512x512 px, got ${meta.width}x${meta.height} px",
                )
            )
        }
        if (expectAnimated && !meta.isAnimated) {
            issues.add(ValidationIssue(IssueCode.IMAGE_TYPE_MISMATCH, Severity.ERROR, "Expected animated WebP for animated pack"))
        }
        if (!expectAnimated && meta.isAnimated) {
            issues.add(ValidationIssue(IssueCode.IMAGE_TYPE_MISMATCH, Severity.ERROR, "Expected static WebP for static pack"))
        }
        val maxBytes = if (expectAnimated) WhatsAppSpecs.MAX_ANIMATED_WEBP_BYTES else WhatsAppSpecs.MAX_STATIC_WEBP_BYTES
        if (bytes.size > maxBytes) {
            issues.add(
                ValidationIssue(
                    IssueCode.IMAGE_TOO_LARGE,
                    Severity.ERROR,
                    "Image is ${bytes.size} bytes (max $maxBytes bytes)",
                )
            )
        }
        if (meta.isAnimated) {
            if (meta.totalDurationMs > WhatsAppSpecs.MAX_DURATION_MS) {
                issues.add(
                    ValidationIssue(
                        IssueCode.DURATION_EXCEEDED,
                        Severity.ERROR,
                        "Duration is ${meta.totalDurationMs} ms (max ${WhatsAppSpecs.MAX_DURATION_MS} ms)",
                    )
                )
            }
            if (meta.frameDurationsMs.any { it < WhatsAppSpecs.MIN_FRAME_DURATION_MS }) {
                issues.add(
                    ValidationIssue(
                        IssueCode.FRAME_TOO_SHORT,
                        Severity.ERROR,
                        "Every frame must last at least ${WhatsAppSpecs.MIN_FRAME_DURATION_MS} ms",
                    )
                )
            }
            if (!meta.firstFrameComplete) {
                issues.add(
                    ValidationIssue(
                        IssueCode.FIRST_FRAME_INCOMPLETE,
                        Severity.ERROR,
                        "First frame must cover the full 512x512 canvas",
                    )
                )
            }
        }
        return ValidationReport(issues)
    }

    fun validateSound(fileName: String, bytes: ByteArray): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        if (!isSafeFileName(fileName)) {
            issues.add(ValidationIssue(IssueCode.INVALID_FILENAME, Severity.ERROR, "Unsafe audio filename"))
            return ValidationReport(issues)
        }
        val lower = fileName.lowercase()
        val isOggMagic = bytes.size >= 4 &&
            bytes[0] == 'O'.code.toByte() &&
            bytes[1] == 'g'.code.toByte() &&
            bytes[2] == 'g'.code.toByte() &&
            bytes[3] == 'S'.code.toByte()
        val isMp4Magic = bytes.size >= 8 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()

        if (bytes.size > WhatsAppSpecs.MAX_SOUND_BYTES) {
            issues.add(
                ValidationIssue(
                    IssueCode.AUDIO_TOO_LARGE,
                    Severity.ERROR,
                    "Sound is ${bytes.size} bytes (max ${WhatsAppSpecs.MAX_SOUND_BYTES} bytes)",
                )
            )
        } else if (bytes.size > WhatsAppSpecs.RECOMMENDED_SOUND_BYTES) {
            issues.add(
                ValidationIssue(
                    IssueCode.AUDIO_ABOVE_RECOMMENDED,
                    Severity.WARNING,
                    "Sound is ${bytes.size / 1000} KB (WhatsApp recommends ≤100 KB)",
                )
            )
        }

        when {
            lower.endsWith(".opus") -> {
                if (!isOggMagic) {
                    issues.add(ValidationIssue(IssueCode.AUDIO_EXTENSION_MISMATCH, Severity.ERROR, ".opus file is not an Ogg container"))
                    return ValidationReport(issues)
                }
                val meta = OggOpusMuxer.parseMetadata(bytes)
                if (!meta.isValid) {
                    issues.add(ValidationIssue(IssueCode.INVALID_AUDIO_FORMAT, Severity.ERROR, meta.error ?: "Invalid Ogg Opus"))
                } else {
                    if (meta.channels != WhatsAppSpecs.TARGET_CHANNELS) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_NOT_MONO, Severity.ERROR, "Sound must be mono, got ${meta.channels} channels"))
                    }
                    if (meta.durationMs > WhatsAppSpecs.MAX_DURATION_MS) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_DURATION_EXCEEDED, Severity.ERROR, "Sound is ${meta.durationMs} ms (max 10,000 ms)"))
                    }
                    if (meta.hasTimestampGap) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_OPUS_TIMESTAMP_GAP, Severity.ERROR, "Ogg Opus has timestamp gaps"))
                    }
                    if (!meta.hasValidCrcs) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_OPUS_BAD_CRC, Severity.ERROR, "Ogg Opus page CRC check failed"))
                    }
                }
            }
            lower.endsWith(".m4a") -> {
                if (!isMp4Magic) {
                    issues.add(ValidationIssue(IssueCode.AUDIO_EXTENSION_MISMATCH, Severity.ERROR, ".m4a file is not an MP4 container"))
                    return ValidationReport(issues)
                }
                val meta = NoEditListMp4Muxer.scanMetadata(bytes)
                if (!meta.isValid) {
                    issues.add(ValidationIssue(IssueCode.INVALID_AUDIO_FORMAT, Severity.ERROR, meta.error ?: "Invalid M4A container"))
                } else {
                    if (meta.hasEditList) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_M4A_HAS_EDIT_LIST, Severity.ERROR, "M4A contains an edit list (elst/edts)"))
                    }
                    if (meta.channels != WhatsAppSpecs.TARGET_CHANNELS) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_NOT_MONO, Severity.ERROR, "Sound must be mono, got ${meta.channels} channels"))
                    }
                    if (meta.durationMs > WhatsAppSpecs.MAX_DURATION_MS) {
                        issues.add(ValidationIssue(IssueCode.AUDIO_DURATION_EXCEEDED, Severity.ERROR, "Sound is ${meta.durationMs} ms (max 10,000 ms)"))
                    }
                }
            }
            else -> {
                issues.add(ValidationIssue(IssueCode.INVALID_AUDIO_FORMAT, Severity.ERROR, "Sound extension must be .opus or .m4a"))
            }
        }
        return ValidationReport(issues)
    }

    fun validateTrayIcon(bytes: ByteArray, width: Int, height: Int): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        if (bytes.isEmpty() || bytes.size > WhatsAppSpecs.MAX_TRAY_ICON_BYTES) {
            issues.add(ValidationIssue(IssueCode.TRAY_ICON_INVALID, Severity.ERROR, "Tray icon must be ≤50 KB"))
        }
        if (width != WhatsAppSpecs.TRAY_ICON_WIDTH_PX || height != WhatsAppSpecs.TRAY_ICON_HEIGHT_PX) {
            issues.add(ValidationIssue(IssueCode.TRAY_ICON_INVALID, Severity.ERROR, "Tray icon must be 96x96 px"))
        }
        return ValidationReport(issues)
    }

    fun validatePack(input: PackValidationInput): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        if (input.name.isBlank()) {
            issues.add(ValidationIssue(IssueCode.PACK_NAME_EMPTY, Severity.ERROR, "Pack name is required"))
        }
        if (input.stickers.size < WhatsAppSpecs.MIN_PACK_STICKERS) {
            issues.add(
                ValidationIssue(
                    IssueCode.PACK_TOO_FEW_STICKERS,
                    Severity.ERROR,
                    "Pack has ${input.stickers.size} stickers (minimum ${WhatsAppSpecs.MIN_PACK_STICKERS})",
                )
            )
        }
        if (input.stickers.size > WhatsAppSpecs.MAX_PACK_STICKERS) {
            issues.add(
                ValidationIssue(
                    IssueCode.PACK_TOO_MANY_STICKERS,
                    Severity.ERROR,
                    "Pack has ${input.stickers.size} stickers (maximum ${WhatsAppSpecs.MAX_PACK_STICKERS})",
                )
            )
        }
        issues.addAll(validateTrayIcon(input.trayIconBytes, input.trayIconWidth, input.trayIconHeight).issues)

        for (s in input.stickers) {
            val imgReport = validateStickerImage(s.imageFileName, s.imageBytes, input.isAnimated)
            if (s.expectAnimated != input.isAnimated) {
                issues.add(ValidationIssue(IssueCode.PACK_MIXED_ANIMATION_TYPES, Severity.ERROR, "Mixed static and animated stickers are not allowed"))
            }
            issues.addAll(imgReport.issues)
            if (s.soundFileName != null && s.soundBytes != null) {
                issues.addAll(validateSound(s.soundFileName, s.soundBytes).issues)
            }
        }
        return ValidationReport(issues)
    }
}
