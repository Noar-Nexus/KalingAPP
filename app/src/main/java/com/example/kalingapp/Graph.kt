package com.example.kalingapp

class Graph {

    val nodes = mutableMapOf<String, Node>()
    val adjacencyList = mutableMapOf<String, MutableList<Edge>>()

    fun addNode(node: Node) {
        nodes[node.id] = node
        adjacencyList.putIfAbsent(node.id, mutableListOf())
    }

    fun addEdge(edge: Edge) {
        adjacencyList.putIfAbsent(edge.from, mutableListOf())
        adjacencyList.putIfAbsent(edge.to, mutableListOf())

        adjacencyList[edge.from]!!.add(edge)

        // 🔥 ADD REVERSE EDGE (CRITICAL FOR ROUTING)
        adjacencyList[edge.to]!!.add(
            Edge(edge.to, edge.from, edge.weight)
        )
    }
}