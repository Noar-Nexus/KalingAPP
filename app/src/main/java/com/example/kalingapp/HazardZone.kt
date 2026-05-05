package com.example.kalingapp

data class HazardZone(
    val lat: Double,
    val lon: Double,
    val radius: Double,
    val severity: Severity
)

enum class VehicleType {
    BIKE,
    CAR,
    EMERGENCY,
    TRICYCLE,
    TRUCK
}

enum class Severity {
    LIGHT,
    MEDIUM,
    HEAVY
}