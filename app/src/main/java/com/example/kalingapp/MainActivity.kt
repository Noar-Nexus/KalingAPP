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
    private lateinit var myLocationOverlay: MyLocationNewOverlay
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

    private var evacuationNode: String? = null
    private var currentVehicle = VehicleType.CAR

    private var tapMarker: Marker? = null
    private lateinit var hazardManager: HazardManager
    private var isProcessingTap = false

    private val handler = Handler(Looper.getMainLooper())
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

        // -----------------------------
        // EVACUATION NODE SETUP
        // -----------------------------
        val mainComponent = GraphUtils.getMainComponent(graph)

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

        Log.d("EVAC", "Evac node = $evacuationNode")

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
        val end = evacuationNode ?: return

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

        val marker = Marker(map).apply {
            position = sanIsidro
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        }

        map.overlays.add(marker)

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

        val end = evacuationNode ?: return

        routingManager.setStartNode(start)
        routingManager.setEndNode(end)
        routingManager.setVehicle(currentVehicle)
        routingManager.requestRoute()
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