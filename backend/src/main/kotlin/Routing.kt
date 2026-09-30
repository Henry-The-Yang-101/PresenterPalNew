package com.presenterpal

import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import java.util.*
import java.util.concurrent.ConcurrentHashMap

val rooms = ConcurrentHashMap<String, MutableSet<DefaultWebSocketSession>>()

fun Application.configureRouting() {
    routing {
        get("/") {
            call.respondText("Presenter Pal Backend is Running!")
        }
        
        webSocket("/ws/{roomCode}") {
            val roomCode = call.parameters["roomCode"] 
                ?: return@webSocket close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "Room code required"))

            val connections = rooms.computeIfAbsent(roomCode) { Collections.newSetFromMap(ConcurrentHashMap()) }
            connections.add(this)
            
            println("Device connected to room $roomCode. Total devices: ${connections.size}")

            try {
                for (frame in incoming) {
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        // Broadcast to everyone else in the room
                        connections.forEach { session ->
                            if (session != this) {
                                session.send(Frame.Text(text))
                            }
                        }
                    }
                }
            } finally {
                connections.remove(this)
                if (connections.isEmpty()) {
                    rooms.remove(roomCode)
                }
                println("Device disconnected from room $roomCode.")
            }
        }
    }
}