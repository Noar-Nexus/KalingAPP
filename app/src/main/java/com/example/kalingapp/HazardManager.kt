package com.example.kalingapp

import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline



class HazardManager(

    private val graph: Graph,
    private val map: MapView,
    private val maxHazards: Int = 5,
    private val hazardOverlays: MutableList<Overlay> = mutableListOf<org.osmdroid.views.overlay.Overlay>()

) {

    private val hazardZones = mutableListOf<HazardZone>()



    fun addHazard(lat: Double, lon: Double, radiusMeters: Double = 40.0) {

        val center = GeoPoint(lat, lon)

        val circle = org.osmdroid.views.overlay.Polygon().apply {
            points = createCircle(center, radiusMeters)
            fillColor = 0x33FF0000
            strokeColor = android.graphics.Color.RED
            strokeWidth = 2f
        }



        val marker = Marker(map).apply {
            position = center
            title = "Hazard Zone"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }

        map.overlays.addAll(listOf(circle, marker))


    }
        //Vehicle list to allow which hazard zone.
    private fun isAllowed(zone: HazardZone, vehicle: VehicleType): Boolean {
        return when (zone.severity) {

            Severity.HEAVY -> when (vehicle){
                VehicleType.EMERGENCY -> true
                else -> false
            }


            Severity.MEDIUM -> when (vehicle) {
                VehicleType.BIKE -> false
                VehicleType.CAR -> true
                VehicleType.TRICYCLE -> false
                VehicleType.TRUCK -> true
                VehicleType.EMERGENCY -> true
            }

            Severity.LIGHT -> true
        }
    }


    private fun isEdgeInsideRadius(
        a: GeoPoint,
        b: GeoPoint,
        center: GeoPoint,
        radius: Double
    ): Boolean {

        val distA = distanceMeters(a, center)
        val distB = distanceMeters(b, center)

        if (distA < radius || distB < radius) return true

        val mid = GeoPoint(
            (a.latitude + b.latitude) / 2,
            (a.longitude + b.longitude) / 2
        )

        return distanceMeters(mid, center) < radius
    }

    private fun createCircle(center: GeoPoint, radiusMeters: Double, points: Int = 36): List<GeoPoint> {

        val result = mutableListOf<GeoPoint>()

        val earthRadius = 6371000.0

        val latRad = Math.toRadians(center.latitude)
        val lonRad = Math.toRadians(center.longitude)

        val angularDistance = radiusMeters / earthRadius

        for (i in 0..points) {

            val bearing = 2 * Math.PI * i / points

            val lat = Math.asin(
                Math.sin(latRad) * Math.cos(angularDistance) +
                        Math.cos(latRad) * Math.sin(angularDistance) * Math.cos(bearing)
            )

            val lon = lonRad + Math.atan2(
                Math.sin(bearing) * Math.sin(angularDistance) * Math.cos(latRad),
                Math.cos(angularDistance) - Math.sin(latRad) * Math.sin(lat)
            )

            result.add(
                GeoPoint(
                    Math.toDegrees(lat),
                    Math.toDegrees(lon)
                )
            )
        }

        return result
    }

    private fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {

        val results = FloatArray(1)

        android.location.Location.distanceBetween(
            a.latitude, a.longitude,
            b.latitude, b.longitude,
            results
        )

        return results[0].toDouble()
    }

    fun addHazardZone(zone: HazardZone) {
        hazardZones.add(zone)
    }


    fun getAdjustedWeight(
        from: GeoPoint,
        to: GeoPoint,
        baseWeight: Double,
        vehicle: VehicleType = VehicleType.CAR
    ): Double {

        var multiplier = 1.0

        for (zone in hazardZones) {

            val center = GeoPoint(zone.lat, zone.lon)

            if (isEdgeInsideRadius(from, to, center, zone.radius)) {

                // 🚫 HARD BLOCK FIRST
                if (!isAllowed(zone, vehicle)) {
                    return Double.MAX_VALUE
                }

                multiplier *= when (vehicle) {

                    VehicleType.BIKE -> when (zone.severity) {
                        Severity.LIGHT -> 2.0
                        Severity.MEDIUM -> 5.0
                        Severity.HEAVY -> 1.0
                    }

                    VehicleType.TRICYCLE -> when (zone.severity) {
                        Severity.LIGHT -> 2.0
                        Severity.MEDIUM -> 5.0
                        Severity.HEAVY -> 1.0
                    }

                    VehicleType.CAR -> when (zone.severity) {
                        Severity.LIGHT -> 1.2
                        Severity.MEDIUM -> 2.0
                        Severity.HEAVY -> 1.0
                    }

                    VehicleType.TRUCK -> when (zone.severity) {
                        Severity.LIGHT -> 1.0
                        Severity.MEDIUM -> 1.5
                        Severity.HEAVY -> 1.0
                    }

                    VehicleType.EMERGENCY -> when (zone.severity) {
                        Severity.LIGHT -> 1.0
                        Severity.MEDIUM -> 1.5
                        Severity.HEAVY -> 3.0
                    }
                }
            }
        }

        return baseWeight * multiplier
    }


    private fun drawHazardCircle(
        center: GeoPoint,
        radius: Double,
        severity: Severity
    ) {
        val circle = org.osmdroid.views.overlay.Polygon().apply {
            points = createCircle(center, radius)

            val color = when (severity) {
                Severity.LIGHT -> 0x3300FF00
                Severity.MEDIUM -> 0x33FFA500
                Severity.HEAVY -> 0x33FF0000
            }

            fillColor = color
            strokeColor = android.graphics.Color.RED
            strokeWidth = 2f
        }

        val marker = Marker(map).apply {
            position = center
            title = "Hazard Zone"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }

        // ✅ TRACK overlays (IMPORTANT)
        hazardOverlays.add(circle)
        hazardOverlays.add(marker)

        map.overlays.addAll(listOf(circle, marker))
    }

    fun addUserHazard(
        center: GeoPoint,
        radius: Double,
        severity: Severity
    ) {

        if (hazardZones.size >= maxHazards) {

            if (hazardOverlays.size >= 2) {
                val oldCircle = hazardOverlays.removeAt(0)
                val oldMarker = hazardOverlays.removeAt(0)

                map.overlays.remove(oldCircle)
                map.overlays.remove(oldMarker)
            }

            hazardZones.removeAt(0)
        }

        val zone = HazardZone(
            center.latitude,
            center.longitude,
            radius,
            severity
        )

        hazardZones.add(zone)

        // ✅ UI FIRST (fast feedback)
        map.post {
            drawHazardCircle(center, radius, severity)
        }


    }
}



