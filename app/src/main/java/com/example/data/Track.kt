package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class Track(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int,
    val bpm: Int,
    val genre: String,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val primaryColorHex: String = "#BD00FF", // Cyber gradients
    val secondaryColorHex: String = "#00EEFC",
    val audioUri: String? = null
)

val Track.coverUrl: String
    get() = when (id) {
        "blinding_lights" -> "https://images.unsplash.com/photo-1614613535308-eb5fbd3d2c17?q=80&w=300&auto=format&fit=crop"
        "save_your_tears" -> "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?q=80&w=300&auto=format&fit=crop"
        "happier_than_ever" -> "https://images.unsplash.com/photo-1498038432885-c6f3f1b912ee?q=80&w=300&auto=format&fit=crop"
        "sunflower" -> "https://images.unsplash.com/photo-1506157786151-b8491531f063?q=80&w=300&auto=format&fit=crop"
        "believer" -> "https://images.unsplash.com/photo-1470225620780-dba8ba36b745?q=80&w=300&auto=format&fit=crop"
        "positions" -> "https://images.unsplash.com/photo-1487180142328-0c4e37023af5?q=80&w=300&auto=format&fit=crop"
        "shivers" -> "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?q=80&w=300&auto=format&fit=crop"
        "ghost" -> "https://images.unsplash.com/photo-1534796636912-3b95b3ab5986?q=80&w=300&auto=format&fit=crop"
        else -> "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?q=80&w=300&auto=format&fit=crop"
    }
