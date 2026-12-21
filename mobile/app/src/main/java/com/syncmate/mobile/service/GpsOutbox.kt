package com.syncmate.mobile.service

import com.syncmate.telemetry.proto.TelemetryAckProto
import com.syncmate.telemetry.proto.TelemetryPointProto
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Per-workout queue. GPS callbacks keep appending while the network is down. */
internal class GpsOutbox {
    data class Batch(val points: List<TelemetryPointProto>, val id: String = UUID.randomUUID().toString())

    private val points = ArrayDeque<TelemetryPointProto>()
    private val sender = Mutex()
    private var pending: Batch? = null

    val size: Int get() = synchronized(points) { points.size }

    fun add(point: TelemetryPointProto) = synchronized(points) { points.addLast(point) }

    suspend fun flush(send: suspend (Batch) -> TelemetryAckProto) = sender.withLock {
        while (size > 0) {
            val batch = pending ?: Batch(synchronized(points) { points.take(100) }).also { pending = it }
            val ack = send(batch)
            check(ack.acceptedCount + ack.rejectedCount == batch.points.size) { "Неполное подтверждение GPS" }
            synchronized(points) { repeat(batch.points.size) { points.removeFirst() } }
            pending = null
            if (ack.personalFinished) break
        }
    }
}
