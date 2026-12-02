package io.github.syedtahseen.geohook.utils

enum class TravelMode(val id: String, val defaultSpeedKmh: String, val routingProfile: String) {
    WALK("walk", "5", "routed-foot"),
    BIKE("bike", "15", "routed-bike"),
    CAR("car", "100", "routed-car");

    companion object {
        fun fromId(id: String?): TravelMode = values().firstOrNull { it.id == id } ?: CAR
    }
}
