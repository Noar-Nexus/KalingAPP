package com.example.kalingapp

import android.util.Log
import java.util.PriorityQueue

data class DijkstraResult(
    val distances: Map<String, Double>,
    val previous: Map<String, String?>
)

fun dijkstra(
    graph: Graph,
    start: String,
    blockedEdges: Set<String> = emptySet(),
    weightProvider: (Edge) -> Double
): DijkstraResult {

    val distances = mutableMapOf<String, Double>()
    val previous = mutableMapOf<String, String?>()
    val visited = mutableSetOf<String>()

    val queue = PriorityQueue<Pair<String, Double>>(compareBy { it.second })

    // Initialize all nodes
    for (id in graph.nodes.keys) {
        distances[id] = Double.MAX_VALUE
        previous[id] = null
    }

    distances[start] = 0.0
    queue.add(start to 0.0)

    while (queue.isNotEmpty()) {

        val (current, dist) = queue.poll()

        // 🔥 Skip if already processed
        if (!visited.add(current)) continue

        val currentDist = distances[current] ?: continue

        // 🔥 Ignore outdated queue entries
        if (dist > currentDist) continue

        val edges = graph.adjacencyList[current] ?: continue

        for (edge in edges) {

            val key = "${edge.from}-${edge.to}"

            if (key in blockedEdges) continue

            val neighbor = edge.to
            val newDist = currentDist + weightProvider(edge)

            if (newDist < (distances[neighbor] ?: Double.MAX_VALUE)) {
                distances[neighbor] = newDist
                previous[neighbor] = current
                queue.add(neighbor to newDist)
            }
        }
    }

    return DijkstraResult(distances, previous)

    Log.d("DIJKSTRA", "Visited: ${distances.count { it.value < Double.MAX_VALUE }}")
}