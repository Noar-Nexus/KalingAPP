package com.example.kalingapp

import android.content.Context
import android.location.Location
import android.util.Log
import org.osmdroid.util.GeoPoint
import org.xmlpull.v1.XmlPullParser
import android.util.Xml

class OSMParser {

    fun parse(context: Context, fileName: String): Graph {

        val graph = Graph()

        val nodeMap = mutableMapOf<String, GeoPoint>()
        val currentWayNodes = mutableListOf<String>()

        var wayCount = 0
        var edgeCount = 0

        val inputStream = context.assets.open(fileName)
        val parser = Xml.newPullParser()
        parser.setInput(inputStream, null)

        var eventType = parser.eventType

        while (eventType != XmlPullParser.END_DOCUMENT) {

            val tagName = parser.name

            when (eventType) {

                XmlPullParser.START_TAG -> {

                    when (tagName) {

                        "node" -> {
                            val id = parser.getAttributeValue(null, "id") ?: ""
                            val lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull()

                            if (lat != null && lon != null) {
                                val point = GeoPoint(lat, lon)
                                nodeMap[id] = point
                                graph.addNode(Node(id, lat, lon))
                            }
                        }

                        "way" -> {
                            currentWayNodes.clear()
                        }

                        "nd" -> {
                            val ref = parser.getAttributeValue(null, "ref")
                            if (ref != null) {
                                currentWayNodes.add(ref)
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {

                    if (tagName == "way") {

                        wayCount++

                        for (i in 0 until currentWayNodes.size - 1) {

                            val a = currentWayNodes[i]
                            val b = currentWayNodes[i + 1]

                            val nodeA = graph.nodes[a]
                            val nodeB = graph.nodes[b]

                            if (nodeA != null && nodeB != null) {

                                val dist = distanceMeters(
                                    GeoPoint(nodeA.lat, nodeA.lon),
                                    GeoPoint(nodeB.lat, nodeB.lon)
                                )

                                graph.addEdge(Edge(a, b, dist))
                                graph.addEdge(Edge(b, a, dist)) // undirected road

                                edgeCount += 2
                            }
                        }
                    }
                }
            }

            eventType = parser.next()
        }

        Log.d("OSM", "Ways parsed = $wayCount")
        Log.d("OSM", "Edges created = $edgeCount")
        Log.d("OSM", "Nodes loaded = ${nodeMap.size}")

        return graph
    }

    private fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val results = FloatArray(1)
        Location.distanceBetween(
            a.latitude, a.longitude,
            b.latitude, b.longitude,
            results
        )
        return results[0].toDouble()
    }
}