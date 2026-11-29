package com.nazareech.nutrikey.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nazareech.nutrikey.shared.data.local.entity.BarcodeProductCacheEntity

@Dao
interface BarcodeProductCacheDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(product: BarcodeProductCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(products: List<BarcodeProductCacheEntity>)

    @Query("SELECT * FROM barcode_products_cache WHERE barcode = :barcode LIMIT 1")
    suspend fun getByBarcode(barcode: String): BarcodeProductCacheEntity?

    @Query("SELECT * FROM barcode_products_cache ORDER BY cached_at DESC")
    suspend fun getAll(): List<BarcodeProductCacheEntity>

    @Query("DELETE FROM barcode_products_cache WHERE barcode = :barcode")
    suspend fun deleteByBarcode(barcode: String)

    @Query("DELETE FROM barcode_products_cache")
    suspend fun deleteAll()
}
