package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "barcode_products_cache")
data class BarcodeProductCacheEntity(
    @PrimaryKey
    @ColumnInfo(name = "barcode")
    val barcode: String,
    @ColumnInfo(name = "product_name")
    val productName: String,
    @ColumnInfo(name = "brand")
    val brand: String? = null,
    @ColumnInfo(name = "kcal_per_100g")
    val kcalPer100g: Int,
    @ColumnInfo(name = "protein_per_100g")
    val proteinPer100g: Double,
    @ColumnInfo(name = "fat_per_100g")
    val fatPer100g: Double,
    @ColumnInfo(name = "carbs_per_100g")
    val carbsPer100g: Double,
    @ColumnInfo(name = "cached_at")
    val cachedAt: Long,
)
