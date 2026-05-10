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
import android.widget.Button
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast


class MainActivity : AppCompatActivity() {



    private lateinit var map: MapView
    private lateinit var myLocationOverlay: MyLocationNewOverlay
    private var routeLine: Polyline? = null

    private var lastRoutePoint: GeoPoint? = null
    private var lastGpsRouteTime = 0L
    private var startNode: String? = null
    private var endNode: String? = null
    private var currentStartNode: String? = null
    private var currentEndNode: String? = null
    private var evacuationNode: String? = null
    private var currentVehicle = VehicleType.CAR

    private var tapMarker: Marker? = null
    private lateinit var hazardManager: HazardManager
    private var isProcessingTap = false

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var txtVehicleStatus: TextView
    @Volatile private var routingVersion = 0
    @Volatile private var isRouting = false
    private var pendingHazardPoint: GeoPoint? = null
    private var previewCircle: org.osmdroid.views.overlay.Polygon? = null
    private lateinit var hazardPanel: View
    private lateinit var seekRadius: SeekBar
    private lateinit var txtRadius: TextView
    private lateinit var btnPlacedHazard: Button




    private enum class MapMode {
        ROUTE,
        HAZARD
    }

    private var currentMode = MapMode.ROUTE

    private var currentRadius = 40.0
    private var currentSeverity = Severity.MEDIUM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)
        txtVehicleStatus = findViewById(R.id.txtVehicleStatus)


        Configuration.getInstance().userAgentValue = packageName

        map = findViewById(R.id.map)
        map.setMultiTouchControls(true)

        val btnBike = findViewById<Button>(R.id.btnBike)
        val btnCar = findViewById<Button>(R.id.btnCar)
        val btnEmergency = findViewById<Button>(R.id.btnEmergency)
        val btnTricycle = findViewById<Button>(R.id.btnTricycle)
        val btnTruck = findViewById<Button>(R.id.btnTruck)
        hazardPanel = findViewById(R.id.hazardPanel)
        seekRadius = findViewById(R.id.seekRadius)
        txtRadius = findViewById(R.id.txtRadius)
        btnPlacedHazard = findViewById(R.id.btnPlacedHazard)

        btnPlacedHazard.setOnClickListener {

            val center = pendingHazardPoint ?: return@setOnClickListener

            hazardManager.addUserHazard(
                center,
                currentRadius,
                currentSeverity
            )

            startRouting()

            previewCircle?.let {
                map.overlays.remove(it)
                previewCircle = null
            }

            pendingHazardPoint = null

            hazardPanel.visibility = View.GONE

            Toast.makeText(this, "Hazard placed", Toast.LENGTH_SHORT).show()
            map.invalidate()
        }

        seekRadius.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {

            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {

                currentRadius = progress.coerceAtLeast(10).toDouble()

                txtRadius.text = "RADIUS: ${currentRadius.toInt()}m"

                // 🔥 live preview update after map tap
                pendingHazardPoint?.let {
                    showOrUpdatePreview(it)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                // optional: you could snap or finalize preview here
            }
        })

        btnBike.setOnClickListener {
            currentVehicle = VehicleType.BIKE
            Toast.makeText(this, "Bike selected", Toast.LENGTH_SHORT).show()
            txtVehicleStatus.text = "VEHICLE: BIKE"
            startRouting()
        }

        btnCar.setOnClickListener {
            currentVehicle = VehicleType.CAR
            Toast.makeText(this, "Car selected", Toast.LENGTH_SHORT).show()
            txtVehicleStatus.text = "VEHICLE: CAR"
            startRouting()
        }

        btnEmergency.setOnClickListener {
            currentVehicle = VehicleType.EMERGENCY
            Toast.makeText(this, "Emergency selected", Toast.LENGTH_SHORT).show()
            txtVehicleStatus.text = "VEHICLE: EMERGENCY VEHICLE"
            startRouting()
        }

        btnTricycle.setOnClickListener {
            currentVehicle = VehicleType.TRICYCLE
            Toast.makeText(this, "Tricycle selected", Toast.LENGTH_SHORT).show()
            txtVehicleStatus.text = "VEHICLE: TRICYCLE"
            startRouting()
        }

        btnTruck.setOnClickListener {
            currentVehicle = VehicleType.TRUCK
            Toast.makeText(this, "Truck selected", Toast.LENGTH_SHORT).show()
            txtVehicleStatus.text = "VEHICLE: TRUCK"
            startRouting()
        }

        // ✅ Load OSM graph
        val parser = OSMParser()
        graph = parser.parse(this, "BarangaySanIsidro.osm")
        hazardManager = HazardManager(graph, map,)

        val btnRoute = findViewById<Button>(R.id.btnRoute)
        val btnHazard = findViewById<Button>(R.id.btnHazard)

        val btnLight = findViewById<Button>(R.id.btnLight)
        val btnMedium = findViewById<Button>(R.id.btnMedium)
        val btnHeavy = findViewById<Button>(R.id.btnHeavy)

        btnRoute.setOnClickListener {
            currentMode = MapMode.ROUTE
            hazardPanel.visibility = View.GONE
            Toast.makeText(this, "Route Mode", Toast.LENGTH_SHORT).show()
        }

        btnHazard.setOnClickListener {
            currentMode = MapMode.HAZARD
            hazardPanel.visibility = View.VISIBLE
            Toast.makeText(this, "Hazard Mode", Toast.LENGTH_SHORT).show()
        }

        btnLight.setOnClickListener {
            currentSeverity = Severity.LIGHT
            currentRadius = 25.0
            pendingHazardPoint?.let { showOrUpdatePreview(it) }
        }

        btnMedium.setOnClickListener {
            currentSeverity = Severity.MEDIUM
            currentRadius = 40.0
            pendingHazardPoint?.let { showOrUpdatePreview(it) }
        }

        btnHeavy.setOnClickListener {
            currentSeverity = Severity.HEAVY
            currentRadius = 60.0
            pendingHazardPoint?.let { showOrUpdatePreview(it) }
        }



        Log.d("OSM", "Graph nodes: ${graph.nodes.size}")

        setupMap()
        setupGPS()
        setupUpdater()
        waitForGPSThenRoute()
        requestLocationPermission()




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

                if (!isInsideBarangay(geoPoint)) {

                    Toast.makeText(
                        this@MainActivity,
                        "Outside routing area",
                        Toast.LENGTH_SHORT
                    ).show()

                    return true
                }

                when (currentMode) {

                    MapMode.ROUTE -> {

                        if (isProcessingTap) return true
                        isProcessingTap = true

                        val nearest = findNearestNode(geoPoint)

                        if (nearest == null) {

                            Toast.makeText(
                                this@MainActivity,
                                "Outside routing area",
                                Toast.LENGTH_SHORT
                            ).show()

                            isProcessingTap = false
                            return true
                        }

                        val hasEdges = graph.adjacencyList[nearest]?.isNotEmpty() == true

                        if (!hasEdges) {
                            Toast.makeText(this@MainActivity, "No road nearby", Toast.LENGTH_SHORT).show()
                            isProcessingTap = false
                            return true
                        }

                        if (startNode == nearest && tapMarker != null) {
                            clearSelection()
                            Toast.makeText(this@MainActivity, "Selection cleared", Toast.LENGTH_SHORT).show()
                            isProcessingTap = false
                            return true
                        }

                        clearSelection()

                        tapMarker = Marker(map).apply {
                            position = geoPoint
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        }

                        map.overlays.add(tapMarker)

                        requestRoute(
                            nearest,
                            evacuationNode ?: return true
                        )

                        isProcessingTap = false
                    }

                    MapMode.HAZARD -> {

                        if (isProcessingTap) return true
                        isProcessingTap = true

                        pendingHazardPoint = geoPoint
                        showOrUpdatePreview(geoPoint)

                        isProcessingTap = false
                    }
                }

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


    private fun findNearestNode(point: GeoPoint): String? {

        var nearestId: String? = null
        var minDist = Double.MAX_VALUE

        for ((id, node) in graph.nodes) {

            val neighbors = graph.adjacencyList[id]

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

        // 🚫 reject if too far from road network
        if (minDist > 80) {
            Log.e("ROUTE", "No nearby road found")
            return null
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
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }

        map.overlays.add(marker)

    }


    private fun setupGPS() {

        val provider = GpsMyLocationProvider(this)

        myLocationOverlay = MyLocationNewOverlay(provider, map)

        myLocationOverlay.enableMyLocation()
        myLocationOverlay.enableFollowLocation()
        myLocationOverlay.setDrawAccuracyEnabled(true)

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

        val rawPoint = GeoPoint(location.latitude, location.longitude)

        val nearestNodeId = findNearestNode(rawPoint) ?: return
        val nearestNode = graph.nodes[nearestNodeId] ?: return

        val currentPoint = GeoPoint(
            nearestNode.lat,
            nearestNode.lon
        )

        val last = lastRoutePoint

        // First run → always route
        if (last == null) {
            lastRoutePoint = currentPoint

            return
        }

        val distance = distanceMeters(last, currentPoint)

        // Only reroute if moved 5m+
        if (distance >= 5.0) {

            val now = System.currentTimeMillis()

            // 🚫 prevent rapid rerouting spam
            if (now - lastGpsRouteTime < 1500) return

            lastGpsRouteTime = now

            Log.d("ROUTE", "Rerouting, moved $distance meters")

            lastRoutePoint = currentPoint
            startRouting()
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


    private fun startRoutingFromTap() {
        val start = startNode
        val end = endNode

        if (start == null || end == null) return

        // 🔥 CHECK BEFORE THREAD
        if (!isReachable(start, end)) {
            Log.e("ROUTE", "No connection between start and evacuation")
            return
        }

        if (isRouting) {
            Log.d("ROUTE", "Skipped: already routing")
            return
        }

        isRouting = true

        routingVersion++
        val currentVersion = routingVersion

        Thread {

            if (currentVersion != routingVersion) {
                isRouting = false
                return@Thread
            }

            val result = dijkstra(
                graph,
                start,
                emptySet()

            ) { edge ->

                val fromNode = graph.nodes[edge.from]!!
                val toNode = graph.nodes[edge.to]!!

                hazardManager.getAdjustedWeight(
                    GeoPoint(fromNode.lat, fromNode.lon),
                    GeoPoint(toNode.lat, toNode.lon),
                    edge.weight,
                    currentVehicle
                )


            }

            val path = getPath(result.previous, end)

            runOnUiThread {

                if (currentVersion != routingVersion) return@runOnUiThread

                // draw route safely here
                Log.d("TEST_ROUTE", "PATH LENGTH = ${path.size}")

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
                    }
                }

                isRouting = false
            }

        }.start()

    }

    private fun isInsideBarangay(point: GeoPoint): Boolean {

        return point.latitude in 6.132602..6.165658 &&
                point.longitude in 125.142415..125.189706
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

    private fun showOrUpdatePreview(center: GeoPoint) {

        // remove old preview first
        previewCircle?.let {
            map.overlays.remove(it)
        }

        val circle = org.osmdroid.views.overlay.Polygon().apply {
            points = hazardManager.createCircle(center, currentRadius) // ✅ FIX ADDED HERE

            fillColor = 0x33FF0000
            strokeColor = android.graphics.Color.RED
            strokeWidth = 3f
        }

        previewCircle = circle
        map.overlays.add(circle)
        map.invalidate()
    }


    private fun startRouting() {

        val start = currentStartNode ?: run {

            val location = myLocationOverlay.myLocation ?: return

            val gpsPoint = GeoPoint(
                location.latitude,
                location.longitude
            )

            findNearestNode(gpsPoint) ?: return
        }

        val end = currentEndNode ?: evacuationNode ?: return

        if (isRouting) {
            routingVersion++
        }

        isRouting = true

        val currentVersion = ++routingVersion

        Thread {

            val result = dijkstra(
                graph,
                start,
                emptySet()

            ) { edge ->

                val fromNode = graph.nodes[edge.from]!!
                val toNode = graph.nodes[edge.to]!!

                hazardManager.getAdjustedWeight(
                    GeoPoint(fromNode.lat, fromNode.lon),
                    GeoPoint(toNode.lat, toNode.lon),
                    edge.weight,
                    currentVehicle
                )
            }

            val path = getPath(result.previous, end)

            runOnUiThread {

                if (currentVersion != routingVersion) return@runOnUiThread

                isRouting = false

                if (path.size >= 2) {

                    drawRouteFromPath(path, start, end)

                } else {

                    clearRoute()

                    Toast.makeText(
                        this,
                        "No valid route found",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

        }.start()
    }

    private fun requestRoute(
        start: String,
        end: String
    ) {
        currentStartNode = start
        currentEndNode = end

        startRouting()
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

    }
}