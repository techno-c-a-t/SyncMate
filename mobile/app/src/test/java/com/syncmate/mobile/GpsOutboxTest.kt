package com.syncmate.mobile

import com.syncmate.mobile.service.GpsOutbox
import com.syncmate.telemetry.proto.TelemetryAckProto
import com.syncmate.telemetry.proto.TelemetryPointProto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class GpsOutboxTest {
    private fun point(t: Long) = TelemetryPointProto.newBuilder().setTimestampMs(t).build()

    @Test
    fun lostResponseAndMoreThanTwoHundredNewFixes() = runBlocking {
        val box = GpsOutbox()
        box.add(point(1))
        var sent: GpsOutbox.Batch? = null
        try {
            box.flush { sent = it; throw IOException("offline") }
            fail("expected network error")
        } catch (_: IOException) {}
        for (t in 2L..245L) box.add(point(t))
        val received = mutableListOf<GpsOutbox.Batch>()
        box.flush {
            received.add(it)
            TelemetryAckProto.newBuilder().setAcceptedCount(it.points.size).build()
        }
        assertEquals(sent, received.first())
        assertEquals(listOf(1, 100, 100, 44), received.map { it.points.size })
        assertEquals((1L..245L).toList(), received.flatMap { it.points }.map { it.timestampMs })
        assertEquals(0, box.size)
    }

    @Test
    fun incompleteResponseKeepsBatchAndRejectedFixDoesNotBlockNext() = runBlocking {
        val box = GpsOutbox()
        box.add(point(1))
        try {
            box.flush { TelemetryAckProto.getDefaultInstance() }
            fail("expected incomplete response")
        } catch (_: IllegalStateException) {}
        assertEquals(1, box.size)
        box.flush { TelemetryAckProto.newBuilder().setRejectedCount(1).build() }
        assertEquals(0, box.size)
    }
}
