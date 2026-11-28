package com.nazareech.nutrikey.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "weekly_reports",
    indices = [Index(value = ["week_start_date"], unique = true)],
)
data class WeeklyReportEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "week_start_date")
    val weekStartDate: String,
    @ColumnInfo(name = "week_end_date")
    val weekEndDate: String,
    @ColumnInfo(name = "stats_json")
    val statsJson: String,
    @ColumnInfo(name = "markdown_report")
    val markdownReport: String,
    @ColumnInfo(name = "provider_type")
    val providerType: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
