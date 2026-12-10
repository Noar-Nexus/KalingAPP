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
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.example.kalingapp.GraphUtils.distanceMeters



class MainActivity : AppCompatActivity() {

    override fun onResume() {
        super.onResume()
        gpsManager.onResume()
    }

    override fun onPause() {
        super.onPause()
        gpsManager.onPause()
    }



    private lateinit var map: MapView
    private var lastGpsPoint: GeoPoint? = null
    private lateinit var routingManager: RoutingManager
    private lateinit var gpsManager: GPSManager

    private var gpsStartNode: String? = null
    private var selectedStartNode: String? = null
    private var lastRerouteTime = 0L
    private val rerouteCooldown = 1500L

    private var startNode: String? = null
    private var endNode: String? = null
    private var currentStartNode: String? = null

    private val evacuationNodes = mutableListOf<String>()
    private var currentVehicle = VehicleType.CAR

    private var tapMarker: Marker? = null
    private lateinit var hazardManager: HazardManager
    private var isProcessingTap = false

    private lateinit var txtVehicleStatus: TextView

    private var pendingHazardPoint: GeoPoint? = null
    private var previewCircle: org.osmdroid.views.overlay.Polygon? = null
    private lateinit var hazardPanel: View
    private lateinit var seekRadius: SeekBar
    private lateinit var txtRadius: TextView
    private lateinit var btnPlacedHazard: Button
    private var routeControlMode = RouteControlMode.GPS
    private val isManualMode: Boolean
        get() = routeControlMode == RouteControlMode.MANUAL

    private enum class MapMode {
        ROUTE,
        HAZARD
    }

    private enum class RouteControlMode {
        GPS,
        MANUAL
    }

    private var currentMode = MapMode.ROUTE

    private var currentRadius = 40.0
    private var currentSeverity = Severity.MEDIUM

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)

        txtVehicleStatus = findViewById(R.id.txtVehicleStatus)

        Configuration.getInstance().userAgentValue =
            "KalingAPP/1.0 (Android; contact: ouano.cyril.lesther@gmail.com)"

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

        // -----------------------------
        // GRAPH + MANAGERS INIT
        // -----------------------------
        val parser = OSMParser()
        graph = parser.parse(this, "BarangaySanIsidro.osm")

        hazardManager = HazardManager(graph, map)

        routingManager = RoutingManager(
            activity = this,
            map = map,
            graph = graph,
            hazardManager = hazardManager
        )


        gpsManager = GPSManager(
            context = this,
            activity = this,
            map = map,

            onFirstFix = { point ->

                val nearest = GraphUtils.findNearestNode(point, graph)

                if (nearest != null) {

                    selectedStartNode = nearest

                    Log.d("GPS", "First GPS fix acquired")
                }
            },

            onMoved = { point ->

                val nearest = GraphUtils.findNearestNode(point, graph)
                    ?: return@GPSManager

                val last = lastGpsPoint

                if (last != null) {

                    val moved = GraphUtils.distanceMeters(last, point)

                    // Ignore GPS jitter
                    if (moved < 8) {
                        return@GPSManager
                    }
                }

                lastGpsPoint = point

                gpsStartNode = nearest

                Log.d("GPS", "Moved to node = $nearest")

                // 🚫 Ignore GPS rerouting while manual route is active
                if (isManualMode) return@GPSManager

                currentStartNode = nearest

                reroute()
            }
        )

        Log.d("OSM", "Graph nodes: ${graph.nodes.size}")

        // -----------------------------
        // INITIALIZATIONS
        // -----------------------------
        setupMap()
        requestLocationPermission()
        gpsManager.setupGPS()
        gpsManager.startWatchingGPS()


        val mainComponent = GraphUtils.getMainComponent(graph)


        // -----------------------------
        // EVACUATION NODE SETUP
        // -----------------------------
        val evacuationPoints = listOf(
            GeoPoint(6.143711, 125.179137), // City Hall
            GeoPoint(6.133500, 125.182313), // GSCNSSAT
            GeoPoint(6.146883, 125.175348), // Lagao 2nd Barrio Elem
            GeoPoint(6.136405, 125.184957), // Mt. Calvary Church
            GeoPoint(6.145537, 125.185629), // SPED Integrated School
            GeoPoint(6.134705, 125.171456),  // Lagao National Highschool
            GeoPoint(6.132669, 125.168207) // St. Michael Archangel Parish Church
        )

        for (evacPoint in evacuationPoints) {

            var bestNode = ""
            var minDist = Double.MAX_VALUE

            for (id in mainComponent) {

                val node = graph.nodes[id] ?: continue

                val dist = distanceMeters(
                    GeoPoint(node.lat, node.lon),
                    evacPoint
                )

                if (dist < minDist) {
                    minDist = dist
                    bestNode = id
                }
            }

            if (bestNode.isNotEmpty()) {
                evacuationNodes.add(bestNode)
            }
        }

        Log.d("EVAC", "Evacuation nodes = ${evacuationNodes.size}")

        // -----------------------------
        // VEHICLE BUTTONS
        // -----------------------------
        btnBike.setOnClickListener { setVehicleAndRoute(VehicleType.BIKE) }
        btnCar.setOnClickListener { setVehicleAndRoute(VehicleType.CAR) }
        btnEmergency.setOnClickListener { setVehicleAndRoute(VehicleType.EMERGENCY) }
        btnTricycle.setOnClickListener { setVehicleAndRoute(VehicleType.TRICYCLE) }
        btnTruck.setOnClickListener { setVehicleAndRoute(VehicleType.TRUCK) }

        // -----------------------------
        // MODE BUTTONS
        // -----------------------------
        val btnUseGPS = findViewById<Button>(R.id.btnUseGPS)
        val btnRoute = findViewById<Button>(R.id.btnRoute)
        val btnHazard = findViewById<Button>(R.id.btnHazard)
        val btnRemoveLastHazard = findViewById<Button>(R.id.btnRemoveLastHazard)
        val btnClearHazards = findViewById<Button>(R.id.btnClearHazards)


        // -----------------------------
        // SEVERITY BUTTONS
        // -----------------------------
        val btnLight = findViewById<Button>(R.id.btnLight)
        val btnMedium = findViewById<Button>(R.id.btnMedium)
        val btnHeavy = findViewById<Button>(R.id.btnHeavy)



        // -----------------------------
        // BUTTON LOGIC
        // -----------------------------
        btnUseGPS.setOnClickListener {

            routeControlMode = RouteControlMode.GPS

            clearSelection()

            Toast.makeText(
                this,
                "GPS routing enabled",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnRoute.setOnClickListener {
            currentMode = MapMode.ROUTE
            hazardPanel.visibility = View.GONE
            Toast.makeText(this, "Manual Mode", Toast.LENGTH_SHORT).show()
        }

        btnHazard.setOnClickListener {
            currentMode = MapMode.HAZARD
            hazardPanel.visibility = View.VISIBLE
            Toast.makeText(this, "Hazard Mode, Select Severity", Toast.LENGTH_SHORT).show()
        }

        btnRemoveLastHazard.setOnClickListener {

            hazardManager.removeLastHazard()

            reroute()

            Toast.makeText(
                this,
                "Last hazard removed",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnClearHazards.setOnClickListener {

            hazardManager.clearHazards()

            reroute()

            Toast.makeText(
                this,
                "All hazards cleared",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnLight.setOnClickListener {
            currentSeverity = Severity.LIGHT
            currentRadius = 25.0
            pendingHazardPoint?.let { showOrUpdatePreview(it)
                Toast.makeText(this, "Selected LIGHT", Toast.LENGTH_SHORT).show()

            }
        }

        btnMedium.setOnClickListener {
            currentSeverity = Severity.MEDIUM
            currentRadius = 40.0
            pendingHazardPoint?.let { showOrUpdatePreview(it)
                Toast.makeText(this, "Selected MEDIUM", Toast.LENGTH_SHORT).show()
            }
        }

        btnHeavy.setOnClickListener {
            currentSeverity = Severity.HEAVY
            currentRadius = 60.0
            pendingHazardPoint?.let { showOrUpdatePreview(it)
                Toast.makeText(this, "Selected HEAVY", Toast.LENGTH_SHORT).show()
            }
        }

        // -----------------------------
        // HAZARD PLACEMENT
        // -----------------------------
        btnPlacedHazard.setOnClickListener {

            val center = pendingHazardPoint ?: return@setOnClickListener

            hazardManager.addUserHazard(
                center,
                currentRadius,
                currentSeverity
            )

            reroute()

            previewCircle?.let {
                map.overlays.remove(it)
                previewCircle = null
            }

            pendingHazardPoint = null
            hazardPanel.visibility = View.GONE

            Toast.makeText(this, "Hazard placed", Toast.LENGTH_SHORT).show()
            map.invalidate()
        }

        // -----------------------------
        // MAP TAP HANDLER
        // -----------------------------
        map.overlays.add(object : org.osmdroid.views.overlay.Overlay() {

            override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {

                val geoPoint = mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as GeoPoint

                if (!GraphUtils.isInsideBarangay(geoPoint)) {
                    Toast.makeText(this@MainActivity, "Outside routing area", Toast.LENGTH_SHORT).show()
                    return true
                }

                when (currentMode) {

                    MapMode.ROUTE -> {

                        if (isProcessingTap) return true
                        isProcessingTap = true
                        routeControlMode = RouteControlMode.MANUAL

                        val nearest = GraphUtils.findNearestNode(geoPoint, graph)

                        if (nearest == null || graph.adjacencyList[nearest]?.isNotEmpty() != true) {
                            Toast.makeText(this@MainActivity, "No road nearby", Toast.LENGTH_SHORT).show()
                            isProcessingTap = false
                            return true
                        }

                        if (currentStartNode == nearest && tapMarker != null) {
                            clearSelection()
                            isProcessingTap = false
                            return true
                        }

                        clearSelection()

                        tapMarker = Marker(map).apply {
                            position = geoPoint
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        }

                        map.overlays.add(tapMarker)

                        currentStartNode = nearest

                        reroute()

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

        Log.d("TEST_ROUTE", "READY")


        seekRadius.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {

            override fun onProgressChanged(
                seekBar: SeekBar?,
                progress: Int,
                fromUser: Boolean
            ) {

                currentRadius = progress.coerceAtLeast(10).toDouble()

                txtRadius.text = "RADIUS: ${currentRadius.toInt()}m"

                // LIVE PREVIEW UPDATE
                pendingHazardPoint?.let {
                    showOrUpdatePreview(it)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {

                // EMPTY

            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {

                // EMPTY

            }
        })
    }




    private fun setVehicleAndRoute(type: VehicleType) {

        currentVehicle = type
        txtVehicleStatus.text = "VEHICLE: $type"

        val start = selectedStartNode ?: gpsStartNode ?: return
        val end = evacuationNodes ?: return

        reroute()
    }


    private lateinit var graph: Graph

    private fun getNodeLatLng(id: String): GeoPoint {
        val node = graph.nodes[id]!!
        return GeoPoint(node.lat, node.lon)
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

        // -----------------------------
        // EVACUATION MARKERS
        // -----------------------------
        val evacuationMarkers = listOf(

            Marker(map).apply {
                position = GeoPoint(6.1438, 125.1793) // City Hall (restore original)
                title = "City Hall"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            },

            Marker(map).apply {
                position = GeoPoint(6.132995, 125.182041) // GSCNSSAT marker
                title = "GSCNSSAT"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            },

            Marker(map).apply {
                position = GeoPoint(6.146522, 125.175574) // Lagao 2nd Barrio Elem marker
                title = "Lagao 2nd Barrio Elementary School"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            },

            Marker(map).apply {
                position = GeoPoint(6.136491, 125.184969) // Mt. Calvary Church marker
                title = "Mt. Calvary Church"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            },

            Marker(map).apply {
                position = GeoPoint(6.145316, 125.184731) // SPED Integrated School marker
                title = "SPED Integrated School"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            },

            Marker(map).apply {
                position = GeoPoint(6.134924, 125.171365) // Lagao NHS marker
                title = "Lagao National High School"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            },

            Marker(map).apply {
                position = GeoPoint(6.132244, 125.168250) // St. Michael Archangel Parish marker
                title = "St. Michael Archangel Parish"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
        )

        map.overlays.addAll(evacuationMarkers)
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

    private fun reroute() {

        val now = System.currentTimeMillis()

        if (now - lastRerouteTime < rerouteCooldown) {
            return
        }

        lastRerouteTime = now

        val start = currentStartNode
            ?: selectedStartNode
            ?: gpsStartNode
            ?: return

        val end = findBestEvacuationNode(start)
            ?: return

        routingManager.setStartNode(start)
        routingManager.setEndNode(end)
        routingManager.setVehicle(currentVehicle)
        routingManager.requestRoute()
    }

    private fun findBestEvacuationNode(
        start: String
    ): String? {

        val result = dijkstra(
            graph,
            start,
            emptySet()
        ) { edge ->

            val from = graph.nodes[edge.from]!!
            val to = graph.nodes[edge.to]!!

            hazardManager.getAdjustedWeight(
                GeoPoint(from.lat, from.lon),
                GeoPoint(to.lat, to.lon),
                edge.weight,
                currentVehicle
            )
        }

        var bestNode: String? = null
        var bestDistance = Double.MAX_VALUE

        for (evac in evacuationNodes) {

            val dist = result.distances[evac]
                ?: Double.MAX_VALUE

            if (dist < bestDistance) {
                bestDistance = dist
                bestNode = evac
            }
        }

        return bestNode
    }


    private fun clearSelection() {
        tapMarker?.let {
            map.overlays.remove(it)
            tapMarker = null
        }

        startNode = null
        endNode = null
        routingManager.clearRoute()

    }
}