package com.ziadev.wikwok.data

import android.content.Context
import android.graphics.BitmapFactory
import com.ziadev.wikwok.R
import com.ziadev.wikwok.media.AudioProcessor
import com.ziadev.wikwok.media.CacheManager
import com.ziadev.wikwok.media.EncodedStickerResult
import com.ziadev.wikwok.media.FrameTransform
import com.ziadev.wikwok.media.MotionEffect
import com.ziadev.wikwok.media.StickerEncoder
import com.ziadev.wikwok.media.StickerEditSpec
import com.ziadev.wikwok.media.StickerFrameProcessor
import com.ziadev.wikwok.media.StickerMediaSource
import com.ziadev.wikwok.validation.WhatsAppSpecs
import com.ziadev.wikwok.validation.WhatsAppValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class StickerPackRepository(
    private val context: Context,
    private val dao: StickerDao,
) {
    val packsWithStickers: Flow<List<PackWithStickers>> = dao.observePacksWithStickers()

    fun packsRootDir(): File = File(context.filesDir, "packs").apply { mkdirs() }

    fun packDir(packId: String): File = File(packsRootDir(), sanitizeId(packId)).apply { mkdirs() }

    fun stickerFile(packId: String, fileName: String): File =
        File(packDir(packId), fileName)

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifBlank { "pack" }

    suspend fun createPack(
        name: String,
        publisher: String,
        isAnimated: Boolean,
    ): StickerPackEntity = withContext(Dispatchers.IO) {
        val id = "pk_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val dir = packDir(id)
        // Generate default 96x96 tray icon from bundled coffee sticker art
        val bmp = BitmapFactory.decodeResource(context.resources, R.drawable.img_starter_mic)
        val trayBytes = StickerFrameProcessor.encodeTrayIcon(bmp)
        File(dir, "tray_icon.png").writeBytes(trayBytes)
        bmp.recycle()

        val entity = StickerPackEntity(
            id = id,
            name = name.trim().ifBlank { "wikwok pack" },
            publisher = publisher.trim().ifBlank { "wikwok studio" },
            isAnimated = isAnimated,
            trayIconFileName = "tray_icon.png",
            imageDataVersion = 1,
        )
        dao.upsertPack(entity)
        entity
    }

    suspend fun saveEncodedStickerToPack(
        packId: String,
        encoded: EncodedStickerResult,
        emoji: String,
        isStarter: Boolean = false,
    ): StickerEntity = withContext(Dispatchers.IO) {
        val pack = dao.getPackById(packId)
            ?: throw IllegalStateException("Pack not found")
        require(pack.isAnimated == encoded.isAnimated) {
            "Cannot mix static and animated stickers in the same pack"
        }
        val currentCount = dao.countStickersInPack(packId)
        require(currentCount < WhatsAppSpecs.MAX_PACK_STICKERS) {
            "Pack already reached the maximum of ${WhatsAppSpecs.MAX_PACK_STICKERS} stickers"
        }

        val dir = packDir(packId)
        val imgFile = File(dir, encoded.imageFileName)
        imgFile.writeBytes(encoded.imageBytes)

        var soundFileName: String? = null
        var soundByteSize = 0
        val audio = encoded.audioResult
        if (audio != null) {
            val sf = File(dir, audio.fileName)
            sf.writeBytes(audio.bytes)
            soundFileName = audio.fileName
            soundByteSize = audio.bytes.size
        }

        // Update tray icon with the first non-starter sticker or starter
        if (currentCount == 0 && encoded.previewFrames.isNotEmpty()) {
            val tray = StickerFrameProcessor.encodeTrayIcon(encoded.previewFrames.first())
            File(dir, pack.trayIconFileName).writeBytes(tray)
        }

        val sticker = StickerEntity(
            id = UUID.randomUUID().toString(),
            packId = packId,
            imageFileName = encoded.imageFileName,
            soundFileName = soundFileName,
            emojis = emoji.ifBlank { "🎵" },
            durationMs = encoded.durationMs,
            imageByteSize = encoded.imageBytes.size,
            soundByteSize = soundByteSize,
            hasSound = soundFileName != null,
            isAnimated = encoded.isAnimated,
            isStarter = isStarter,
            position = currentCount,
        )
        dao.upsertSticker(sticker)
        dao.updatePack(pack.copy(imageDataVersion = pack.imageDataVersion + 1))
        CacheManager.sweepTempCache(context)
        sticker
    }

    suspend fun deleteSticker(sticker: StickerEntity) = withContext(Dispatchers.IO) {
        val dir = packDir(sticker.packId)
        File(dir, sticker.imageFileName).delete()
        sticker.soundFileName?.let { File(dir, it).delete() }
        dao.deleteStickerById(sticker.id)
        dao.getPackById(sticker.packId)?.let { pack ->
            dao.updatePack(pack.copy(imageDataVersion = pack.imageDataVersion + 1))
        }
    }

    suspend fun deletePack(packId: String) = withContext(Dispatchers.IO) {
        dao.deletePackById(packId)
        packDir(packId).deleteRecursively()
    }

    /**
     * Validates an entire pack at the binary level right before handing off to WhatsApp.
     */
    suspend fun validatePackForExport(packId: String): WhatsAppValidator.ValidationReport =
        withContext(Dispatchers.IO) {
            val pws = dao.getPackWithStickersSync(packId)
                ?: return@withContext WhatsAppValidator.ValidationReport(
                    listOf(
                        WhatsAppValidator.ValidationIssue(
                            WhatsAppValidator.IssueCode.PACK_TOO_FEW_STICKERS,
                            WhatsAppValidator.Severity.ERROR,
                            "Pack not found",
                        )
                    )
                )
            val dir = packDir(packId)
            val trayFile = File(dir, pws.pack.trayIconFileName)
            val trayBytes = if (trayFile.exists()) trayFile.readBytes() else ByteArray(0)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (trayBytes.isNotEmpty()) {
                BitmapFactory.decodeByteArray(trayBytes, 0, trayBytes.size, bounds)
            }
            val inputs = pws.stickers.sortedBy { it.position }.map { st ->
                val imgBytes = File(dir, st.imageFileName).takeIf { it.exists() }?.readBytes() ?: ByteArray(0)
                val sndBytes = st.soundFileName?.let { File(dir, it).takeIf { f -> f.exists() }?.readBytes() }
                WhatsAppValidator.StickerValidationInput(
                    imageFileName = st.imageFileName,
                    imageBytes = imgBytes,
                    expectAnimated = st.isAnimated,
                    soundFileName = st.soundFileName,
                    soundBytes = sndBytes,
                )
            }
            val report = WhatsAppValidator.validatePack(
                WhatsAppValidator.PackValidationInput(
                    packId = pws.pack.id,
                    name = pws.pack.name,
                    isAnimated = pws.pack.isAnimated,
                    trayIconBytes = trayBytes,
                    trayIconWidth = bounds.outWidth.coerceAtLeast(0),
                    trayIconHeight = bounds.outHeight.coerceAtLeast(0),
                    stickers = inputs,
                )
            )
            // Write updated contents.json manifest snapshot for interoperability
            if (report.isValid) {
                File(dir, "contents.json").writeText(buildContentsJson(pws))
            }
            report
        }

    fun buildContentsJson(pws: PackWithStickers): String {
        val stickersArr = JSONArray()
        for (st in pws.stickers.sortedBy { it.position }) {
            val obj = JSONObject()
            obj.put("image_file", st.imageFileName)
            if (st.soundFileName != null) {
                obj.put("sound_file", st.soundFileName)
            }
            val emojis = JSONArray()
            st.emojis.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { emojis.put(it) }
            obj.put("emojis", emojis)
            stickersArr.put(obj)
        }
        val packObj = JSONObject().apply {
            put("identifier", pws.pack.id)
            put("name", pws.pack.name)
            put("publisher", pws.pack.publisher)
            put("tray_image_file", pws.pack.trayIconFileName)
            put("image_data_version", pws.pack.imageDataVersion.toString())
            put("avoid_cache", false)
            put("animated_sticker_pack", pws.pack.isAnimated)
            put("stickers", stickersArr)
        }
        return JSONObject().apply {
            put("ios_app_store_link", "")
            put("android_play_store_link", "")
            put("sticker_packs", JSONArray().put(packObj))
        }.toString(2)
    }

    /**
     * Seeds a ready-to-export starter pack of 3 real animated sound stickers using bundled
     * die-cut transparent art and real synthesized musical chimes encoded through StickerEncoder.
     */
    suspend fun seedStarterPack(
        packName: String,
        publisher: String,
    ): StickerPackEntity = withContext(Dispatchers.IO) {
        val pack = createPack(name = packName, publisher = publisher, isAnimated = true)
        val starters = listOf(
            Triple(R.drawable.img_starter_coffee, "☕", doubleArrayOf(523.25, 659.25, 783.99)),
            Triple(R.drawable.img_starter_mic, "🎤", doubleArrayOf(440.0, 554.37, 659.25, 880.0)),
            Triple(R.drawable.img_starter_cat, "😺", doubleArrayOf(392.0, 493.88, 587.33, 783.99)),
        )
        for ((index, item) in starters.withIndex()) {
            val (resId, emoji, notes) = item
            val chimePcm = AudioProcessor.generateChime(notesHz = notes, totalDurationMs = 1350)
            val spec = StickerEditSpec(
                source = StickerMediaSource.DrawableAsset(resId),
                startMs = 0L,
                endMs = 1600L,
                isAnimated = true,
                targetFps = 8,
                targetQuality = 70,
                transform = FrameTransform(
                    whiteStrokeEnabled = false, // bundled die-cut art already has crisp edges
                    motionEffect = if (index == 1) MotionEffect.GENTLE_DRIFT else MotionEffect.SLOW_ZOOM,
                ),
                emoji = emoji,
                audioMuted = false,
                audioPcm48k = chimePcm,
                audioStartMs = 0L,
                audioEndMs = 1500L,
                normalizeLoudness = true,
            )
            val encoded = StickerEncoder.encode(
                context = context,
                spec = spec,
                baseId = "starter_${index + 1}",
            )
            saveEncodedStickerToPack(pack.id, encoded, emoji = emoji, isStarter = true)
            encoded.previewFrames.forEach { it.recycle() }
        }
        pack
    }
}
