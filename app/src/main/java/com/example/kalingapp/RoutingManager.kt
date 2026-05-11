package com.example.kalingapp

import android.app.Activity
import android.graphics.Color
import android.util.Log
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline

class RoutingManager(
    private val activity: Activity,
    private val map: MapView,
    private val graph: Graph,
    private val hazardManager: HazardManager
) {

    private var routeLine: Polyline? = null
    private var gpsStartNode: String? = null
    private var selectedStartNode: String? = null

    private var startNode: String? = null
    private var endNode: String? = null
    private var vehicleType: VehicleType = VehicleType.CAR

    @Volatile
    private var routingVersion = 0

    fun setStartNode(node: String) {
        startNode = node
    }

    fun setEndNode(node: String) {
        endNode = node
    }

    fun setVehicle(type: VehicleType) {
        vehicleType = type
    }

    fun requestRoute() {

        val start = startNode
        val end = endNode

        if (start.isNullOrEmpty() || end.isNullOrEmpty()) {
            Log.e("ROUTE", "Invalid start or end node")
            return
        }

        val currentVersion = ++routingVersion

        Thread {

            Log.d("ROUTE_DEBUG", "START=$start END=$end")
            Log.d("ROUTE_DEBUG", "Start exists=${graph.nodes.containsKey(start)}")
            Log.d("ROUTE_DEBUG", "End exists=${graph.nodes.containsKey(end)}")
            Log.d("ROUTE_DEBUG", "Total nodes = ${graph.nodes.size}")

            val result = dijkstra(
                graph,
                start,
                emptySet()
            ) { edge ->

                val from = graph.nodes[edge.from]!!
                val to = graph.nodes[edge.to]!!

                val adjusted = hazardManager.getAdjustedWeight(
                    GeoPoint(from.lat, from.lon),
                    GeoPoint(to.lat, to.lon),
                    edge.weight,
                    vehicleType
                )


                adjusted
            }

            val path = GraphUtils.getPath(result.previous, end)

            activity.runOnUiThread {

                if (currentVersion != routingVersion) return@runOnUiThread

                if (path.size < 2) {
                    clearRoute()
                    Log.e("ROUTE", "No valid route found")
                    return@runOnUiThread
                }

                drawRoute(path)
            }

        }.start()
    }

    private fun drawRoute(path: List<String>) {

        val points = path.mapNotNull { id ->
            graph.nodes[id]?.let {
                GeoPoint(it.lat, it.lon)
            }
        }

        clearRoute()

        routeLine = Polyline().apply {
            setPoints(points)
            color = Color.BLUE
            width = 10f
        }

        map.overlays.add(routeLine)
        map.invalidate()

        Log.d("ROUTE", "Route drawn")
    }

    fun clearRoute() {
        routeLine?.let {
            map.overlays.remove(it)
            routeLine = null
        }
        map.invalidate()
    }
}