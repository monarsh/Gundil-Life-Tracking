package com.gundil.lifetracking.data

data class UserProfile(
    val uid: String = "",
    val name: String = "",
    val email: String = "",
)

data class Circle(
    val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val ownerId: String = "",
    val memberIds: List<String> = emptyList(),
)

data class Member(
    val uid: String = "",
    val name: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val accuracy: Float = 0f,
    val speedMps: Float = 0f,
    val battery: Int = -1,
    val charging: Boolean = false,
    val sharing: Boolean = true,
    val updatedAt: Long = 0L,
) {
    val hasLocation: Boolean get() = updatedAt > 0L
    val isDriving: Boolean get() = speedMps > 6.7f // ~24 km/h
}

data class Place(
    val id: String = "",
    val name: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val radiusM: Float = 150f,
)

enum class AlertType { SOS, ARRIVE, LEAVE, LOW_BATTERY, CHECK_IN, INFO }

data class Alert(
    val id: String = "",
    val type: String = AlertType.INFO.name,
    val message: String = "",
    val fromUid: String = "",
    val fromName: String = "",
    val createdAt: Long = 0L,
    val lat: Double? = null,
    val lng: Double? = null,
    /** Set on ARRIVE and LEAVE alerts: the place that was entered or left. */
    val placeId: String? = null,
)

data class LocationPoint(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val time: Long = 0L,
)

data class MyLocation(
    val lat: Double,
    val lng: Double,
    val accuracy: Float,
    val speedMps: Float,
    val battery: Int,
    val charging: Boolean,
)

data class ChatMessage(
    val id: String = "",
    val text: String = "",
    val fromUid: String = "",
    val fromName: String = "",
    val createdAt: Long = 0L,
)

/** One finished drive, written by the driver's phone. */
data class Drive(
    val id: String = "",
    val uid: String = "",
    val name: String = "",
    val startAt: Long = 0L,
    val endAt: Long = 0L,
    val distanceKm: Double = 0.0,
    val maxKmh: Double = 0.0,
) {
    val avgKmh: Double get() {
        val h = (endAt - startAt) / 3_600_000.0
        return if (h > 0) distanceKm / h else 0.0
    }
}

/** Weekly driving summary for one member. */
data class DriveSummary(val uid: String, val name: String, val trips: Int, val km: Double, val topKmh: Double)

fun List<Drive>.summaries(sinceMs: Long): List<DriveSummary> =
    filter { it.endAt >= sinceMs }.groupBy { it.uid }.map { (uid, d) ->
        DriveSummary(uid, d.first().name, d.size, d.sumOf { it.distanceKm }, d.maxOf { it.maxKmh })
    }.sortedByDescending { it.km }

/** Kinds of [Activity]: a stay at one spot, a walk, or a drive. */
enum class ActivityKind { STAY, WALK, DRIVE }

/**
 * One entry in a member's activity log, at circles/{cid}/activity/{id}.
 * STAY: [lat], [lng] and [placeName] (blank when not in a saved place).
 * WALK and DRIVE: [path] is a flat list lat, lng, lat, lng, ... and [speeding] is a flat list
 * lat, lng, km/h, time, ... of points above the speed limit.
 */
data class Activity(
    val id: String = "",
    val uid: String = "",
    val name: String = "",
    val kind: String = ActivityKind.STAY.name,
    val startAt: Long = 0L,
    val endAt: Long = 0L,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val placeName: String = "",
    val distanceM: Double = 0.0,
    val maxKmh: Double = 0.0,
    val path: List<Double> = emptyList(),
    val speeding: List<Double> = emptyList(),
) {
    val activityKind: ActivityKind get() = runCatching { ActivityKind.valueOf(kind) }.getOrDefault(ActivityKind.STAY)
    val avgKmh: Double get() {
        val h = (endAt - startAt) / 3_600_000.0
        return if (h > 0) distanceM / 1000.0 / h else 0.0
    }
    val points: List<Pair<Double, Double>> get() = path.chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
    val speedingPoints: List<SpeedingPoint> get() =
        speeding.chunked(4).filter { it.size == 4 }.map { SpeedingPoint(it[0], it[1], it[2], it[3].toLong()) }
}

data class SpeedingPoint(val lat: Double, val lng: Double, val kmh: Double, val time: Long)
