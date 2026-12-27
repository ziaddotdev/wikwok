package com.ziadev.wikwok.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StickerDao {

    @Transaction
    @Query("SELECT * FROM sticker_packs ORDER BY createdAtMs DESC")
    fun observePacksWithStickers(): Flow<List<PackWithStickers>>

    @Transaction
    @Query("SELECT * FROM sticker_packs ORDER BY createdAtMs DESC")
    fun getPacksWithStickersSync(): List<PackWithStickers>

    @Transaction
    @Query("SELECT * FROM sticker_packs WHERE id = :packId LIMIT 1")
    fun getPackWithStickersSync(packId: String): PackWithStickers?

    @Query("SELECT * FROM sticker_packs WHERE id = :packId LIMIT 1")
    suspend fun getPackById(packId: String): StickerPackEntity?

    @Query("SELECT COUNT(*) FROM stickers WHERE packId = :packId")
    suspend fun countStickersInPack(packId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPack(pack: StickerPackEntity)

    @Update
    suspend fun updatePack(pack: StickerPackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSticker(sticker: StickerEntity)

    @Query("DELETE FROM stickers WHERE id = :stickerId")
    suspend fun deleteStickerById(stickerId: String)

    @Query("DELETE FROM sticker_packs WHERE id = :packId")
    suspend fun deletePackById(packId: String)
}
