package com.example.kalingapp

import android.location.Location
import android.util.Log
import org.osmdroid.util.GeoPoint

object GraphUtils {

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val results = FloatArray(1)
        android.location.Location.distanceBetween(
            a.latitude, a.longitude,
            b.latitude, b.longitude,
            results
        )
        return results[0].toDouble()
    }


    fun findNearestNode(
        point: GeoPoint,
        graph: Graph
    ): String? {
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

        if (minDist > 80) {
            Log.e("ROUTE", "No nearby road found")
            return null
        }
        return nearestId
    }

    fun isReachable(
        graph: Graph,
        start: String,
        end: String
    ): Boolean {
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

    fun getMainComponent(graph: Graph): Set<String> {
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

    fun isInsideBarangay(point: GeoPoint): Boolean {
        return point.latitude in 6.132602..6.165658 &&
                point.longitude in 125.142415..125.189706
    }

    fun getPath(
        previous: Map<String, String?>,
        target: String
    ): List<String> {
        val path = mutableListOf<String>()
        var current: String? = target
        while (current != null) {
            path.add(current)
            current = previous[current]
        }
        return path.reversed()
    }
}