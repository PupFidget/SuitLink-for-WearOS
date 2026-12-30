package space.suitlink.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.phone.bridge.ScTelemetryProtoDecoder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ProtoDecoderFuzzTest {

    @Test
    fun emptyZeroByteFrameDecodesToAllNullFields() {
        val frame = ScTelemetryProtoDecoder.decode(ByteArray(0))
        assertNull(frame.header)
        assertTrue(frame.eventTypes.isEmpty())
        assertNull(frame.actor)
        assertNull(frame.game)
    }

    @Test
    fun truncatedVarintsThrowIllegalArgumentException() {
        // Lone continuation byte
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(byteArrayOf(0x80.toByte()))
        }
        // Valid header submessage tag + length 3, then truncated varint inside sequence field
        val truncatedInsideHeader = byteArrayOf(
            0x0A, // field 1, wire bytes
            0x03, // length 3
            0x08, // header.sequence (field 1, varint)
            0x81.toByte(),
            0x82.toByte(), // missing terminating byte
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(truncatedInsideHeader)
        }
        // Truncated submessage length varint
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(byteArrayOf(0x0A, 0x80.toByte()))
        }
    }

    @Test
    fun overlongVarintExceedingTenBytesThrowsIllegalArgumentException() {
        // 11 bytes with continuation bit set on first 10
        val elevenByteTag = ByteArray(11) { 0x80.toByte() }.apply { this[10] = 0x01 }
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(elevenByteTag)
        }
    }

    @Test
    fun unsupportedWireTypesThrowIllegalArgumentException() {
        for (wireType in listOf(3, 4, 6, 7)) {
            val tag = ((99 shl 3) or wireType).toByte()
            assertThrows(
                "Expected IllegalArgumentException for wire type $wireType",
                IllegalArgumentException::class.java,
            ) {
                ScTelemetryProtoDecoder.decode(byteArrayOf(tag))
            }
        }
    }

    @Test
    fun corruptedLengthDelimitedSubmessagesAndOverflowLengthsThrow() {
        // Length claims 10 bytes but only 2 remain
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(byteArrayOf(0x0A, 0x0A, 0x08, 0x01))
        }
        // Negative/overflow 64-bit length varint (0xFFFFFFFFFFFFFFFFL = 10 bytes)
        val negLenVarint = byteArrayOf(
            0x0A,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01,
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(negLenVarint)
        }
        // Truncated fixed32 in unknown field
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(byteArrayOf(((50 shl 3) or 5).toByte(), 0x01, 0x02))
        }
        // Truncated fixed64 in unknown field
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(byteArrayOf(((50 shl 3) or 1).toByte(), 0x01, 0x02, 0x03, 0x04))
        }
        // Truncated string inside game.game_mode
        val truncatedString = proto {
            bytes(9, byteArrayOf(0x1A, 0x05, 'A'.code.toByte(), 'B'.code.toByte()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(truncatedString)
        }
    }

    @Test
    fun wrongWireTypesForKnownFieldsAreSafelySkipped() {
        val frame = proto {
            varint(1, 123L) // header expected WIRE_BYTES
            fixed64(5, 999L) // events expected WIRE_BYTES
            fixed32(6, 1234) // actor expected WIRE_BYTES
            varint(9, 42L) // game expected WIRE_BYTES
        }
        val decoded = ScTelemetryProtoDecoder.decode(frame)
        assertNull(decoded.header)
        assertTrue(decoded.eventTypes.isEmpty())
        assertNull(decoded.actor)
        assertNull(decoded.game)
    }

    @Test
    fun extremeFloatAndInt64ValuesDecodeWithoutCrash() {
        val vitals = proto {
            bytes(1, proto {
                float(1, Float.NaN)
                float(2, Float.POSITIVE_INFINITY)
            })
            bytes(2, proto {
                float(1, Float.NEGATIVE_INFINITY)
                float(2, -0.0f)
            })
            float(7, Float.MAX_VALUE)
            float(8, -Float.MAX_VALUE)
            float(9, Float.MIN_VALUE)
            varint(10, 999L)
        }
        val header = proto {
            varint(1, Long.MAX_VALUE)
            varint(2, -1L)
        }
        val state = proto {
            varint(4, Long.MAX_VALUE)
            varint(8, -5L)
        }
        val frame = proto {
            bytes(1, header)
            bytes(6, proto {
                bytes(1, vitals)
                bytes(2, state)
            })
        }

        val decoded = ScTelemetryProtoDecoder.decode(frame)
        assertEquals(Long.MAX_VALUE, decoded.header?.sequence)
        assertEquals(-1L, decoded.header?.gameTimeUnixMs)
        assertTrue(decoded.actor!!.vitals!!.health!!.current.isNaN())
        assertEquals(Float.POSITIVE_INFINITY, decoded.actor!!.vitals!!.health!!.max, 0f)
        assertEquals(Float.NEGATIVE_INFINITY, decoded.actor!!.vitals!!.oxygen!!.current, 0f)
        assertEquals(Long.MAX_VALUE, decoded.actor!!.state!!.uecBalance)
        assertEquals(-5L, decoded.actor!!.state!!.crimeStat)
    }

    @Test
    fun invalidUtf8BytesInStringsDecodeSafelyWithoutThrowing() {
        val badUtf8 = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xC0.toByte(), 0xAF.toByte())
        val frame = proto {
            bytes(9, proto { bytes(3, badUtf8) })
            bytes(6, proto {
                bytes(2, proto { bytes(9, badUtf8) })
            })
        }
        val decoded = ScTelemetryProtoDecoder.decode(frame)
        assertNotNull(decoded.game?.gameMode)
        assertNotNull(decoded.actor?.state?.playerName)
    }

    @Test
    fun unknownHighTagsAndDeeplyNestedUnknownPayloadsAreSkippedInConstantDepth() {
        var nested = byteArrayOf(0x08, 0x01)
        repeat(120) {
            nested = proto { bytes(1, nested) }
        }
        val frame = proto {
            bytes(500, nested)
            varint(1024, 99L)
            fixed64(2048, 42L)
            fixed32(4096, 7)
            bytes(9, proto {
                varint(1, 3L)
                string(3, "SC_Live")
            })
        }
        val decoded = ScTelemetryProtoDecoder.decode(frame)
        assertEquals(3, decoded.game?.state)
        assertEquals("SC_Live", decoded.game?.gameMode)
    }

    @Test
    fun playerOnlyScopeIgnoresVehicleWeaponsForceFeedbackTurretAndDebugFields() {
        val vehiclePayload = proto {
            string(1, "ShouldNeverAppear_Ship")
            float(2, 9999f)
        }
        val weaponsPayload = proto {
            string(1, "ShouldNeverAppear_LaserRepeater")
            varint(2, 500L)
        }
        val ffbPayload = proto { float(1, 1.0f) }
        val turretPayload = proto { string(1, "ShouldNeverAppear_Turret") }
        val debugPayload = proto { string(1, "C:\\Users\\Dev\\secret.log") }

        val frame = proto {
            bytes(2, vehiclePayload)
            bytes(3, vehiclePayload) // vehicle
            bytes(4, weaponsPayload) // weapons
            bytes(7, ffbPayload) // force_feedback
            bytes(8, turretPayload) // turret
            bytes(9, proto {
                varint(1, 3L)
                string(3, "SC_Default")
                bytes(5, debugPayload) // debug
            })
            bytes(6, proto {
                bytes(2, proto {
                    varint(1, 1L) // ON_FOOT
                    string(9, "OnlyPlayer")
                })
            })
        }

        val decoded = ScTelemetryProtoDecoder.decode(frame)
        val dump = decoded.toString()
        assertFalse(dump.contains("ShouldNeverAppear"))
        assertFalse(dump.contains("secret.log"))
        assertEquals("OnlyPlayer", decoded.actor?.state?.playerName)
        assertEquals("SC_Default", decoded.game?.gameMode)
    }

    @Test
    fun emptyObjectiveTextNormalizesToNullAndRepeatedLocationsPreserveOrder() {
        val frame = proto {
            bytes(6, proto {
                bytes(2, proto {
                    bytes(6, proto {
                        bytes(1, proto { string(1, "sys"); string(2, "Stanton") })
                        bytes(1, proto { string(1, "planet"); string(2, "ArcCorp") })
                        bytes(1, proto { string(1, "city"); string(2, "Area18") })
                    })
                    bytes(7, proto {
                        varint(1, 11L)
                        bytes(2, proto {
                            string(2, "Courier")
                            bytes(4, proto { string(1, "") })
                        })
                    })
                })
            })
        }
        val decoded = ScTelemetryProtoDecoder.decode(frame)
        assertEquals(
            listOf("Stanton", "ArcCorp", "Area18"),
            decoded.actor!!.state!!.location!!.hierarchy.map { it.displayName },
        )
        assertNull(decoded.actor!!.state!!.trackedContract!!.details!!.objectiveText)
    }

    @Test
    fun maxFrameBytesBoundaryAcceptedAndOverLimitRejected() {
        val exactLimit = ByteArray(ScTelemetryProtoDecoder.MAX_FRAME_BYTES)
        // All-zero bytes would be field 0 varint 0 (invalid wire tag?), so construct a single skipped unknown bytes field
        val header = proto {
            varint(1, 1L)
        }
        val payload = ByteArrayOutputStream().apply {
            write(header)
            // Field 99 wire type 2 (bytes) with padding to reach MAX_FRAME_BYTES exactly
            val prefix = ByteArrayOutputStream().apply {
                val tag = (99L shl 3) or 2L
                writeVarintTo(this, tag)
            }
            val remainingAfterHeaderAndTag = ScTelemetryProtoDecoder.MAX_FRAME_BYTES - header.size - prefix.size()
            // Compute varint length size conservatively (3 bytes for ~262k)
            val len = remainingAfterHeaderAndTag - 3
            writeVarintTo(this, ((99L shl 3) or 2L))
            writeVarintTo(this, len.toLong())
            write(ByteArray(len))
        }.toByteArray()
        assertEquals(ScTelemetryProtoDecoder.MAX_FRAME_BYTES, payload.size)
        val decoded = ScTelemetryProtoDecoder.decode(payload)
        assertNull(decoded.actor)

        assertThrows(IllegalArgumentException::class.java) {
            ScTelemetryProtoDecoder.decode(ByteArray(exactLimit.size + 1))
        }
    }

    private fun writeVarintTo(out: ByteArrayOutputStream, raw: Long) {
        var v = raw
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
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

        fun fixed32(field: Int, value: Int) {
            writeVarint((field.toLong() shl 3) or 5L)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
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
