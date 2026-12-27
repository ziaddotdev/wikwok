package com.ziadev.wikwok.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "sticker_packs")
data class StickerPackEntity(
    @PrimaryKey val id: String,
    val name: String,
    val publisher: String,
    val isAnimated: Boolean,
    val trayIconFileName: String = "tray_icon.png",
    val imageDataVersion: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "stickers",
    foreignKeys = [
        ForeignKey(
            entity = StickerPackEntity::class,
            parentColumns = ["id"],
            childColumns = ["packId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("packId")],
)
data class StickerEntity(
    @PrimaryKey val id: String,
    val packId: String,
    val imageFileName: String,
    val soundFileName: String?,
    val emojis: String, // comma-separated
    val accessibilityText: String = "",
    val durationMs: Long,
    val imageByteSize: Int,
    val soundByteSize: Int,
    val hasSound: Boolean,
    val isAnimated: Boolean,
    val isStarter: Boolean = false,
    val position: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class PackWithStickers(
    @Embedded val pack: StickerPackEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "packId",
    )
    val stickers: List<StickerEntity>,
)
