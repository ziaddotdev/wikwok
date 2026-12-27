package com.ziadev.wikwok.whatsapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.TextUtils
import com.ziadev.wikwok.data.PackWithStickers
import com.ziadev.wikwok.data.StickerPackRepository
import com.ziadev.wikwok.data.WikwokDatabase
import java.io.File
import java.io.FileNotFoundException

/**
 * Official WhatsApp third-party sticker pack ContentProvider (with sound sticker support).
 * Serves pack metadata, sticker lists including `sticker_sound_file_name`, and direct
 * file descriptors for `.webp`, `.png`, `.opus`, and `.m4a` assets from internal storage.
 */
class StickerContentProvider : ContentProvider() {

    private lateinit var uriMatcher: UriMatcher
    private lateinit var authority: String

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        authority = "${ctx.packageName}.stickercontentprovider"
        uriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, METADATA, CODE_METADATA)
            addURI(authority, "$METADATA/*", CODE_METADATA_SINGLE)
            addURI(authority, "$STICKERS/*", CODE_STICKERS)
            addURI(authority, "$STICKERS_ASSET/*/*", CODE_ASSET)
        }
        return true
    }

    private fun repository(): StickerPackRepository {
        val ctx = context ?: throw IllegalStateException("Context unavailable")
        val db = WikwokDatabase.getInstance(ctx)
        return StickerPackRepository(ctx, db.stickerDao())
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context ?: return null
        val repo = repository()
        val db = WikwokDatabase.getInstance(ctx)
        return when (uriMatcher.match(uri)) {
            CODE_METADATA -> {
                val packs = db.stickerDao().getPacksWithStickersSync()
                buildPackCursor(uri, packs)
            }
            CODE_METADATA_SINGLE -> {
                val id = uri.lastPathSegment ?: return null
                val pack = db.stickerDao().getPackWithStickersSync(id) ?: return null
                buildPackCursor(uri, listOf(pack))
            }
            CODE_STICKERS -> {
                val id = uri.lastPathSegment ?: return null
                val pack = db.stickerDao().getPackWithStickersSync(id) ?: return null
                buildStickersCursor(uri, pack)
            }
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }.also {
            // Ensure repo reference is exercised for pack dir validation
            repo.packsRootDir()
        }
    }

    private fun buildPackCursor(uri: Uri, packs: List<PackWithStickers>): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                COL_PACK_IDENTIFIER,
                COL_PACK_NAME,
                COL_PACK_PUBLISHER,
                COL_PACK_ICON,
                COL_ANDROID_APP_DOWNLOAD_LINK,
                COL_IOS_APP_DOWNLOAD_LINK,
                COL_PUBLISHER_EMAIL,
                COL_PUBLISHER_WEBSITE,
                COL_PRIVACY_POLICY_WEBSITE,
                COL_LICENSE_AGREEMENT_WEBSITE,
                COL_IMAGE_DATA_VERSION,
                COL_AVOID_CACHE,
                COL_ANIMATED_STICKER_PACK,
            )
        )
        for (pws in packs) {
            val p = pws.pack
            cursor.addRow(
                arrayOf<Any?>(
                    p.id,
                    p.name,
                    p.publisher,
                    p.trayIconFileName,
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    p.imageDataVersion.toString(),
                    0,
                    if (p.isAnimated) 1 else 0,
                )
            )
        }
        context?.contentResolver?.let { cursor.setNotificationUri(it, uri) }
        return cursor
    }

    private fun buildStickersCursor(uri: Uri, pws: PackWithStickers): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                COL_STICKER_FILE_NAME,
                COL_STICKER_EMOJI,
                COL_STICKER_ACCESSIBILITY_TEXT,
                COL_STICKER_SOUND_FILE_NAME,
            )
        )
        for (st in pws.stickers.sortedBy { it.position }) {
            val emojis = st.emojis.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            cursor.addRow(
                arrayOf(
                    st.imageFileName,
                    TextUtils.join(",", emojis),
                    st.accessibilityText,
                    st.soundFileName,
                )
            )
        }
        context?.contentResolver?.let { cursor.setNotificationUri(it, uri) }
        return cursor
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        val segments = uri.pathSegments
        if (segments.size != 3 || segments[0] != STICKERS_ASSET) {
            throw FileNotFoundException("Invalid sticker asset URI: $uri")
        }
        val packId = segments[1]
        val fileName = segments[2]
        // Reject path traversal
        if (packId.contains("..") || fileName.contains("..") || fileName.contains('/') || fileName.contains('\\')) {
            throw FileNotFoundException("Forbidden path segment in URI: $uri")
        }
        val file = File(repository().packDir(packId), fileName)
        if (!file.exists() || !file.isFile) {
            throw FileNotFoundException("Asset not found: $fileName")
        }
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String? = when (uriMatcher.match(uri)) {
        CODE_METADATA -> "vnd.android.cursor.dir/vnd.$authority.$METADATA"
        CODE_METADATA_SINGLE -> "vnd.android.cursor.item/vnd.$authority.$METADATA"
        CODE_STICKERS -> "vnd.android.cursor.dir/vnd.$authority.$STICKERS"
        CODE_ASSET -> {
            val name = uri.lastPathSegment?.lowercase().orEmpty()
            when {
                name.endsWith(".webp") -> "image/webp"
                name.endsWith(".png") -> "image/png"
                name.endsWith(".opus") -> "audio/ogg"
                name.endsWith(".m4a") -> "audio/mp4"
                else -> "application/octet-stream"
            }
        }
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Read-only provider")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only provider")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only provider")

    companion object {
        const val METADATA = "metadata"
        const val STICKERS = "stickers"
        const val STICKERS_ASSET = "stickers_asset"

        const val COL_PACK_IDENTIFIER = "sticker_pack_identifier"
        const val COL_PACK_NAME = "sticker_pack_name"
        const val COL_PACK_PUBLISHER = "sticker_pack_publisher"
        const val COL_PACK_ICON = "sticker_pack_icon"
        const val COL_ANDROID_APP_DOWNLOAD_LINK = "android_play_store_link"
        const val COL_IOS_APP_DOWNLOAD_LINK = "ios_app_download_link"
        const val COL_PUBLISHER_EMAIL = "sticker_pack_publisher_email"
        const val COL_PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
        const val COL_PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
        const val COL_LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
        const val COL_IMAGE_DATA_VERSION = "image_data_version"
        const val COL_AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        const val COL_ANIMATED_STICKER_PACK = "animated_sticker_pack"

        // Column names below are WhatsApp's own, from its sticker ContentProvider contract.
        // They are not free-form: WhatsApp queries by these exact strings, and a renamed
        // column does not fail loudly here, it just makes the pack fail to load in WhatsApp.
        const val COL_STICKER_FILE_NAME = "sticker_file_name"
        const val COL_STICKER_EMOJI = "sticker_emoji"
        const val COL_STICKER_ACCESSIBILITY_TEXT = "sticker_accessibility_text"
        const val COL_STICKER_SOUND_FILE_NAME = "sticker_sound_file_name"

        private const val CODE_METADATA = 1
        private const val CODE_METADATA_SINGLE = 2
        private const val CODE_STICKERS = 3
        private const val CODE_ASSET = 4
    }
}
