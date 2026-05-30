package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "calibration_settings")
data class HapticCalibration(
    @PrimaryKey val id: Int = 1, // Single active configuration record
    val intensityPercent: Int = 85,
    val frequencyResponse: String = "Wide", // "Wide", "Tight", or "Bass-Focus"
    val signatureName: String = "Sharp Bass" // "Sharp Bass", "Smooth Rhythm", or "Dynamic Sweep"
)
