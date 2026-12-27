package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "photos",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["isFavorite", "createdAt"])
    ]
)
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val originalPath: String,
    val renderedPath: String,
    val caption: String = "",
    val formatName: String = "SQUARE_INSTANT",
    val frameStyleName: String = "CLASSIC_WHITE",
    val filterName: String = "POLAROID_600",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val editStateJson: String = ""
)
