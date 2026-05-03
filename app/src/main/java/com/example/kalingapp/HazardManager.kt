package com.example.kalingapp

import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline



class HazardManager(

    private val graph: Graph,
    private val map: MapView,
    private val blockedEdges: MutableSet<String>

) {

    private val hazardZones = mutableListOf<HazardZone>()

    fun blockRoad(from: String, to: String) {

        blockedEdges.add("$from-$to")
        blockedEdges.add("$to-$from")

        val nodeA = graph.nodes[from] ?: return
        val nodeB = graph.nodes[to] ?: return

        val line = Polyline().apply {
            setPoints(
                listOf(
                    GeoPoint(nodeA.lat, nodeA.lon),
                    GeoPoint(nodeB.lat, nodeB.lon)
                )
            )
            color = android.graphics.Color.RED
            width = 20f
        }
    }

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

    fun blockEdgesInRadius(center: GeoPoint, radius: Double) {

        val edgesToBlock = collectBlockedEdges(center, radius)

        for ((from, to) in edgesToBlock) {
            blockRoad(from, to)
        }
    }

    private fun collectBlockedEdges(center: GeoPoint, radius: Double): List<Pair<String, String>> {

        val result = mutableListOf<Pair<String, String>>()

        for ((fromId, edges) in graph.adjacencyList) {

            val fromNode = graph.nodes[fromId] ?: continue
            val fromPoint = GeoPoint(fromNode.lat, fromNode.lon)

            for (edge in edges) {

                val toNode = graph.nodes[edge.to] ?: continue
                val toPoint = GeoPoint(toNode.lat, toNode.lon)

                if (isEdgeInsideRadius(fromPoint, toPoint, center, radius)) {
                    result.add(edge.from to edge.to)
                }
            }
        }

        return result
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
        baseWeight: Double
    ): Double {

        var multiplier = 1.0

        for (zone in hazardZones) {

            val center = GeoPoint(zone.lat, zone.lon)

            if (isEdgeInsideRadius(from, to, center, zone.radius)) {

                multiplier *= when (zone.severity) {
                    Severity.LIGHT -> 1.5
                    Severity.MEDIUM -> 3.0
                    Severity.HEAVY -> 10.0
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


        map.overlays.addAll(listOf(circle, marker))
    }

    fun addUserHazard(
        center: GeoPoint,
        radius: Double,
        severity: Severity
    ) {
        val zone = HazardZone(
            center.latitude,
            center.longitude,
            radius,
            severity
        )

        hazardZones.add(zone)

        Thread {

            val edges = collectBlockedEdges(center, radius)

            for ((from, to) in edges) {
                blockRoad(from, to)
            }

            map.post {
                drawHazardCircle(center, radius, severity)
            }

        }.start()
    }

}