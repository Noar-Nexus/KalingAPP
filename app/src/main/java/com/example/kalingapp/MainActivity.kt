package com.example.kalingapp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.osmdroid.config.Configuration
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import android.view.MotionEvent
import android.view.View
import android.widget.ProgressBar
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable


class MainActivity : AppCompatActivity() {



    private lateinit var map: MapView
    private lateinit var myLocationOverlay: MyLocationNewOverlay
    private var routeLine: Polyline? = null

    private var lastRoutePoint: GeoPoint? = null
    private var startNode: String? = null
    private var endNode: String? = null
    private var evacuationNode: String? = null
    private val blockedLines = mutableListOf<Polyline>()
    private val blockedEdges = mutableSetOf<String>()

    private val hazardCenters = mutableListOf<GeoPoint>()

    private var tapMarker: Marker? = null


    private lateinit var loadingBar: ProgressBar


    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        val bitmap = Bitmap.createBitmap(
            drawable.intrinsicWidth,
            drawable.intrinsicHeight,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }







    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)


        loadingBar = findViewById(R.id.loadingBar)

        Configuration.getInstance().userAgentValue = packageName

        map = findViewById(R.id.map)
        map.setMultiTouchControls(true)

        // ✅ Load OSM graph
        val parser = OSMParser()
        graph = parser.parse(this, "BarangaySanIsidro.osm")

        Log.d("OSM", "Graph nodes: ${graph.nodes.size}")

        setupMap()
        setupGPS()
        setupUpdater()
        waitForGPSThenRoute()
        requestLocationPermission()
        simulateFloodNearEvac()





        //  waitForGPSThenRoute()

        var isolatedNodes = 0

        for ((id, neighbors) in graph.adjacencyList) {
            if (neighbors.isEmpty()) {
                isolatedNodes++
            }
        }
        val mainComponent = getMainComponent()

        val evacuationPoint = GeoPoint(6.143711, 125.179137)

        var bestNode = ""
        var minDist = Double.MAX_VALUE

        for (id in mainComponent) {
            val node = graph.nodes[id] ?: continue

            val dist = distanceMeters(
                GeoPoint(node.lat, node.lon),
                evacuationPoint
            )

            if (dist < minDist) {
                minDist = dist
                bestNode = id
            }
        }

        evacuationNode = bestNode

        Log.d("EVAC", "Evac node (MAIN COMPONENT) = $evacuationNode")





        map.overlays.add(object : org.osmdroid.views.overlay.Overlay() {

            override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {

                val geoPoint = mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as GeoPoint
                val nearest = findNearestNode(geoPoint)

                val hasEdges = graph.adjacencyList[nearest]?.isNotEmpty() == true
                if (!hasEdges) {
                    Toast.makeText(this@MainActivity, "No road nearby", Toast.LENGTH_SHORT).show()
                    return true
                }

                // 🔥 toggle behavior
                if (startNode == nearest && tapMarker != null) {
                    clearSelection()
                    Toast.makeText(this@MainActivity, "Selection cleared", Toast.LENGTH_SHORT).show()
                    return true
                }

                clearSelection()

                tapMarker = Marker(map).apply {
                    position = geoPoint
                    // DO NOT CHANGE ICON
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                }

                map.overlays.add(tapMarker)

                startNode = nearest
                endNode = evacuationNode

                startRoutingFromTap()

                map.invalidate()
                return true
            }
        })

        val allNodes = graph.nodes.keys.toList()

// pick a node that actually has neighbors
        var start = ""
        var end = ""

        for (id in allNodes) {
            val neighbors = graph.adjacencyList[id]
            if (neighbors != null && neighbors.size > 1) {
                start = id
                end = neighbors.first().to
                break
            }
        }

        Log.d("TEST_ROUTE", "START=$start END=$end")



    }

    private fun simulateFloodNearEvac() {

        val evac = evacuationNode ?: return

        val edges = graph.adjacencyList[evac] ?: return

        var count = 0

        for (edge in edges) {

            if (count >= 3) break // limit flood spread

            blockRoad(edge.from, edge.to)
            count++
        }

        Log.d("BLOCK", "Flood simulation applied near evac")
    }

 private fun waitForGPSThenRoute() {

         handler.post(object : Runnable {
            override fun run() {

                val location = myLocationOverlay.myLocation

                 if (location != null) {
                     startRouting()
                 } else {
                    Log.d("GPS", "Waiting for GPS...")
                    handler.postDelayed(this, 2000)
                                  }
             }
         })
     }


    private fun findNearestNode(point: GeoPoint): String {

        var nearestId = ""
        var minDist = Double.MAX_VALUE

        for ((id, node) in graph.nodes) {

            val neighbors = graph.adjacencyList[id]

            // 🔥 REQUIRE STRONG CONNECTION
            if (neighbors == null || neighbors.size < 2) continue

            val dist = distanceMeters(
                GeoPoint(node.lat, node.lon),
                point
            )

            if (dist < minDist) {
                minDist = dist
                nearestId = id
            }
        }

        return nearestId
    }

    private fun isReachable(start: String, end: String): Boolean {

        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<String>()
        stack.add(start)

        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            if (!visited.add(node)) continue

            if (node == end) return true

            graph.adjacencyList[node]?.forEach {
                stack.add(it.to)
            }
        }

        return false
    }




    private lateinit var graph: Graph

    private fun getNodeLatLng(id: String): GeoPoint {
        val node = graph.nodes[id]!!
        return GeoPoint(node.lat, node.lon)
    }

    private fun drawRouteFromPath(path: List<String>,
                                  startNode: String,
                                  endNode: String) {

        if (path.size < 2 || path.first() != startNode || path.last() != endNode) {
            Log.e("ROUTE", "No valid route found between nodes")
            return
        }

        val geoPoints = mutableListOf<GeoPoint>()

        for (nodeId in path) {
            val node = graph.nodes[nodeId]
            if (node != null) {
                geoPoints.add(GeoPoint(node.lat, node.lon))
            }
        }

        clearRoute()

        val line = Polyline().apply {
            setPoints(geoPoints)
            color = android.graphics.Color.BLUE
            width = 10f
        }

        routeLine = line
        map.overlays.add(line)
        map.invalidate()

        Log.d("ROUTE_DEBUG", "Route nodes = $path")
    }




    private fun requestLocationPermission() {

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
                1
            )
        }
    }


    private fun setupMap() {


        val sanIsidro = GeoPoint(6.1438, 125.1793)

        val center1 = GeoPoint(6.142528, 125.179481)
        blockEdgesInRadius(center1, 40.0)

        val center2 = GeoPoint(6.147041, 125.176570)
        blockEdgesInRadius(center2, 40.0)


        map.controller.setZoom(17.5)
        map.controller.setCenter(sanIsidro)

        map.minZoomLevel = 16.5
        map.maxZoomLevel = 20.0

        map.setScrollableAreaLimitDouble(
            BoundingBox(
                6.1600,
                125.2000,
                6.1200,
                125.1500
            )
        )

        val marker = Marker(map).apply {
            position = sanIsidro
            //DO NOT CHANGE ICON
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }

        map.overlays.add(marker)

        // 🔥 hazards (clean + safe)
        addHazard(6.142528, 125.179481, 40.0)
        addHazard(6.147041, 125.176570, 40.0)


        map.overlays.add(marker)
        map.invalidate()


    }


    private fun setupGPS() {

        val provider = GpsMyLocationProvider(this)

        myLocationOverlay = MyLocationNewOverlay(provider, map)

        myLocationOverlay.enableMyLocation()
        myLocationOverlay.enableFollowLocation()
        myLocationOverlay.setDrawAccuracyEnabled(true)

        // 🚫 DO NOT customize arrow or direction system

        map.overlays.add(myLocationOverlay)
    }


    private fun setupUpdater() {

        handler.post(object : Runnable {
            override fun run() {

                updateStartFromGPS()

                handler.postDelayed(this, 3000)
            }
        })
    }



    private fun updateStartFromGPS() {

        val location = myLocationOverlay.myLocation ?: return

        val currentPoint = GeoPoint(location.latitude, location.longitude)

        val last = lastRoutePoint

        // First run → always route
        if (last == null) {
            lastRoutePoint = currentPoint

            return
        }

        val distance = distanceMeters(last, currentPoint)

        // Only reroute if moved 10–15m+
        if (distance >= 5.0) {

            Log.d("ROUTE", "Rerouting, moved $distance meters")

            lastRoutePoint = currentPoint
            startRouting() // 🔥 REQUIRED
        }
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

    fun getPath(previous: Map<String, String?>, target: String): List<String> {

        val path = mutableListOf<String>()
        var current: String? = target

        while (current != null) {
            path.add(current)
            current = previous[current]
        }

        return path.reversed()
    }

    fun testReachability(graph: Graph, start: String, end: String): Boolean {
        val visited = mutableSetOf<String>()
        val stack = ArrayDeque<String>()
        stack.add(start)

        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            if (!visited.add(node)) continue

            if (node == end) return true

            graph.adjacencyList[node]?.forEach {
                stack.add(it.to)
            }
        }

        return false
    }

    private fun startRoutingFromTap() {
        val start = startNode
        val end = endNode

        if (start == null || end == null) return

        // 🔥 CHECK BEFORE THREAD
        if (!isReachable(start, end)) {
            Log.e("ROUTE", "No connection between start and evacuation")
            return
        }



        Thread {

            val result = dijkstra(graph, start, blockedEdges)
            val path = getPath(result.previous, end)

            runOnUiThread {

                Log.d("TEST_ROUTE", "PATH SIZE = ${path.size}")

                if (path.size >= 2) {


                    drawRouteFromPath(path, start, end)
                    Log.d("TEST_ROUTE", "ROUTE SUCCESS")

                } else {

                    Log.e("TEST_ROUTE", "ROUTE FAILED")


                    // optional cleanup (important UX)
                    tapMarker?.let {
                        map.overlays.remove(it)
                        tapMarker = null
                        map.invalidate()
                    }
                }

                // ✅ ALWAYS hide loading AFTER result
                loadingBar.visibility = View.GONE

                startNode = null
                endNode = null
            }

        }.start()



        Log.d("ROUTE_DEBUG", "Blocked edges count = ${blockedEdges.size}")
    }

    private fun debugGraphConnectivity() {

        val visited = mutableSetOf<String>()
        val start = graph.nodes.keys.first()

        val stack = ArrayDeque<String>()
        stack.add(start)

        while (stack.isNotEmpty()) {

            val node = stack.removeLast()
            if (!visited.add(node)) continue

            graph.adjacencyList[node]?.forEach {
                stack.add(it.to)
            }
        }

        Log.d("GRAPH_DEBUG", "Connected: ${visited.size} / ${graph.nodes.size}")
    }

    private fun getMainComponent(): Set<String> {

        val visited = mutableSetOf<String>()
        val largestComponent = mutableSetOf<String>()

        for (node in graph.nodes.keys) {

            if (node in visited) continue

            val currentComponent = mutableSetOf<String>()
            val stack = ArrayDeque<String>()
            stack.add(node)

            while (stack.isNotEmpty()) {
                val current = stack.removeLast()
                if (!currentComponent.add(current)) continue

                graph.adjacencyList[current]?.forEach {
                    stack.add(it.to)
                }
            }

            visited.addAll(currentComponent)

            if (currentComponent.size > largestComponent.size) {
                largestComponent.clear()
                largestComponent.addAll(currentComponent)
            }
        }

        Log.d("GRAPH", "Main component size = ${largestComponent.size}")

        return largestComponent
    }

    private fun blockRoad(from: String, to: String) {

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
            title = "BLOCKED ROAD"
        }


        map.invalidate()
    }
    private fun addHazard(lat: Double, lon: Double, radiusMeters: Double = 40.0) {

        val center = GeoPoint(lat, lon)

        // 🔴 Circle only (clean visual)
        val circle = org.osmdroid.views.overlay.Polygon().apply {
            points = createCircle(center, radiusMeters)

            fillColor = 0x33FF0000   // light transparent red
            strokeColor = android.graphics.Color.RED
            strokeWidth = 2f
        }

        map.overlays.add(circle)

        // 🔴 Optional center marker (clean + readable)
        val marker = Marker(map).apply {
            position = center
            title = "Hazard Zone"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }

        map.overlays.add(marker)

        map.invalidate()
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

    private fun blockEdgesInRadius(center: GeoPoint, radius: Double) {

        val edgesToBlock = collectBlockedEdges(center, radius)

        for ((from, to) in edgesToBlock) {
            blockRoad(from, to)
        }

        Log.d("BLOCK", "Blocked ${edgesToBlock.size} edges in radius")
    }

    private fun startRouting() {

        val location = myLocationOverlay.myLocation

        if (location == null) {
            Toast.makeText(this, "Getting GPS location...", Toast.LENGTH_SHORT).show()
            return
        }

        val currentPoint = GeoPoint(location.latitude, location.longitude)
        val nearest = findNearestNode(currentPoint)

        val hasEdges = graph.adjacencyList[nearest]?.isNotEmpty() == true
        if (!hasEdges) {
            Log.e("GPS_ROUTE", "GPS node has no edges")
            return
        }

        startNode = nearest
        endNode = evacuationNode

        Log.d("GPS_ROUTE", "Start (GPS) = $startNode")
        Log.d("GPS_ROUTE", "End (Evac) = $endNode")

        startRoutingFromTap()
    }

    private fun clearRoute() {
        routeLine?.let {
            map.overlays.remove(it)
            routeLine = null
        }
    }

    private fun clearSelection() {
        tapMarker?.let {
            map.overlays.remove(it)
            tapMarker = null
        }

        startNode = null
        endNode = null
        clearRoute()

        map.invalidate()
    }
}