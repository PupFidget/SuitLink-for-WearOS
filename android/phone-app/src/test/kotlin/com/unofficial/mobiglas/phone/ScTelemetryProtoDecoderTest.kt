package com.unofficial.mobiglas.phone

import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ScTelemetryProtoDecoderTest {

    @Test
    fun decodesAllPlayerFieldsAndSkipsVehicleAndUnknownFields() {
        val header = proto {
            varint(1, 42L)
            varint(2, 1_766_200_000_000L)
        }
        val vehicleSkipped = proto {
            bytes(2, proto { string(1, "RSI Aurora MR") })
        }
        val events = proto {
            bytes(1, proto { varint(1, 6L) }) // ACTOR_DOWNED
        }
        val vitals = proto {
            bytes(1, gauge(97f, 100f)) // health
            bytes(2, gauge(0.95f, 1f)) // oxygen
            bytes(3, gauge(88f, 100f)) // hunger
            bytes(4, gauge(50f, 100f)) // thirst
            bytes(5, gauge(36.7f, 40f)) // body_temperature
            float(7, 64f) // heart_rate
            float(8, 1.0f) // gravity
            float(9, 1.0f) // pressure (atm)
            varint(10, 1L) // intoxication_level = mild
        }
        val loc = proto {
            bytes(1, locName("stanton", "Stanton"))
            bytes(1, locName("area18", "Area18"))
            bytes(2, locName("arccorp", "ArcCorp"))
            varint(3, 1L) // armistice_zone = true
        }
        val contract = proto {
            varint(1, 3L) // revision
            bytes(
                2,
                proto {
                    string(1, "c-01")
                    string(2, "Priority Cargo")
                    string(3, "Covalex")
                    bytes(4, proto { string(1, "Deliver to Baijini Point") })
                    varint(5, 1L)
                    varint(6, 2L)
                    varint(7, 1_766_205_000_000L)
                },
            )
        }
        val state = proto {
            varint(1, 1L) // ON_FOOT
            varint(4, 820_817L) // uec_balance
            bytes(6, loc)
            bytes(7, contract)
            varint(8, 0L) // crime_stat
            string(9, "TestPilot")
        }
        val env = proto {
            float(1, 20.0f)
            float(2, 0.25f)
            varint(3, 1L) // breathable
        }
        val actor = proto {
            bytes(1, vitals)
            bytes(2, state)
            bytes(3, env)
        }
        val game = proto {
            varint(1, 3L) // IN_GAME
            varint(2, 0L) // menu_open
            string(3, "SC_Default")
            bytes(5, proto { float(1, 60f) }) // debug info (skipped)
        }
        val response = proto {
            bytes(1, header)
            bytes(3, vehicleSkipped)
            bytes(5, events)
            bytes(6, actor)
            bytes(9, game)
            fixed64(99, 123456789L) // unknown field (skipped)
        }

        val decoded = ScTelemetryProtoDecoder.decode(response)
        assertEquals(42L, decoded.header?.sequence)
        assertEquals(1_766_200_000_000L, decoded.header?.gameTimeUnixMs)
        assertEquals(listOf(6), decoded.eventTypes)
        assertEquals(3, decoded.game?.state)
        assertEquals("SC_Default", decoded.game?.gameMode)

        val dVitals = decoded.actor?.vitals
        assertNotNull(dVitals)
        assertEquals(97f, dVitals!!.health!!.current, 0.01f)
        assertEquals(0.95f, dVitals.oxygen!!.current, 0.01f)
        assertEquals(88f, dVitals.hunger!!.current, 0.01f)
        assertEquals(50f, dVitals.thirst!!.current, 0.01f)
        assertEquals(36.7f, dVitals.bodyTemperature!!.current, 0.01f)
        assertEquals(64f, dVitals.heartRate, 0.01f)
        assertEquals(1.0f, dVitals.gravity, 0.01f)
        assertEquals(1.0f, dVitals.pressure, 0.01f)
        assertEquals(1, dVitals.intoxicationLevel)

        val dEnv = decoded.actor?.environment!!
        assertEquals(20.0f, dEnv.externalTemperature, 0.01f)
        assertEquals(0.25f, dEnv.ambientRadiationRate, 0.01f)
        assertTrue(dEnv.breathableAtmosphere)

        val dState = decoded.actor?.state!!
        assertEquals(1, dState.locomotion)
        assertEquals(820_817L, dState.uecBalance)
        assertEquals("TestPilot", dState.playerName)
        assertEquals(listOf("Stanton", "Area18"), dState.location!!.hierarchy.map { it.displayName })
        assertEquals("ArcCorp", dState.location!!.jurisdiction!!.displayName)
        assertTrue(dState.location!!.armisticeZone)

        val dContract = dState.trackedContract!!
        assertEquals(3L, dContract.revision)
        assertEquals("Priority Cargo", dContract.details!!.title)
        assertEquals("Covalex", dContract.details!!.giverName)
        assertEquals("Deliver to Baijini Point", dContract.details!!.objectiveText)
        assertEquals(1, dContract.details!!.objectivesCompleted)
        assertEquals(2, dContract.details!!.objectivesTotal)
        assertEquals(1_766_205_000_000L, dContract.details!!.endsAtUnixMs)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedFrame() {
        ScTelemetryProtoDecoder.decode(ByteArray(ScTelemetryProtoDecoder.MAX_FRAME_BYTES + 1))
    }

    private fun gauge(current: Float, max: Float): ByteArray = proto {
        float(1, current)
        float(2, max)
    }

    private fun locName(id: String, displayName: String): ByteArray = proto {
        string(1, id)
        string(2, displayName)
    }

    private fun proto(block: ProtoWriter.() -> Unit): ByteArray =
        ProtoWriter().apply(block).toByteArray()

    private class ProtoWriter {
        private val out = ByteArrayOutputStream()

        fun varint(field: Int, value: Long) {
            writeVarint((field.toLong() shl 3) or 0L)
            writeVarint(value)
        }

        fun fixed64(field: Int, value: Long) {
            writeVarint((field.toLong() shl 3) or 1L)
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array())
        }

        fun float(field: Int, value: Float) {
            writeVarint((field.toLong() shl 3) or 5L)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(value).array())
        }

        fun string(field: Int, value: String) = bytes(field, value.encodeToByteArray())

        fun bytes(field: Int, value: ByteArray) {
            writeVarint((field.toLong() shl 3) or 2L)
            writeVarint(value.size.toLong())
            out.write(value)
        }

        private fun writeVarint(raw: Long) {
            var v = raw
            while ((v and 0x7FL.inv()) != 0L) {
                out.write(((v and 0x7FL) or 0x80L).toInt())
                v = v ushr 7
            }
            out.write((v and 0x7FL).toInt())
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
