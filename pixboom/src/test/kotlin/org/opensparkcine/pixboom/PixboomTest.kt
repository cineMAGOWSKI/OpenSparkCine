package org.opensparkcine.pixboom

import com.opencapture.opencine.core.*
import okio.Buffer
import org.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PixboomTest {
    // Skrócona prawdziwa ramka state.snapshot z firmware 1.3.9.
    private val state = PixboomState.parse(JSONObject(javaClass.getResource("/snapshot.json")!!.readText()))

    @Test
    fun zebraJudgesTheCameraPictureNotTheFalseColorOverIt() {
        val source = IntArray(16) { 0xFFFFFFFF.toInt() }
        val striped = Assists.zebra(Assists.falseColor(source), 16, 95, source)
        assertTrue(striped.any { it == 0xFF141414.toInt() })
    }

    @Test
    fun readsOutputFormatsPerPortCombination() {
        // As the camera sends it: the "off" group arrives as arrays.
        val data = JSONObject(
            """{"groups":[["ports","off"],["items",[]],{"ports":"sdi","items":[{"index":0,"value":"1920x1080@60Hz"},{"index":6,"value":"3840x2160@59.94Hz"}]}]}""",
        )
        val formats = parseOutputFormats(data)
        assertEquals(setOf(OutputPorts.SDI), formats.keys)
        assertEquals(listOf("HD" to "60", "UHD" to "59.94"), formats.getValue(OutputPorts.SDI).map { it.size to it.rate })
        assertEquals(6, formats.getValue(OutputPorts.SDI).last().index)
    }

    @Test
    fun bufferModeOffersToStartTheBuffer() {
        // Firmware 1.3.9 calls the mode "buffer" in the state and "buf" in commands.
        val state = PixboomState.parse(
            JSONObject("""{"recording":{"profile":"buffer","phase":"standby","isRecording":false}}"""),
        )
        assertEquals(RecordMode.BUFFER.profile, state.recordProfile)
        assertEquals("start_buffer", state.recordButton().command)
    }

    @Test
    fun readsTheNetworkOffTheCameraScreen() {
        // The camera shows both as text beside a QR code that only holds its web address.
        val screen = "Join Spark Wi-Fi, and scan the\nQR code or open 192.168.1.1\nSSID: pixboom-spark\nPassword: aB3d Ef7hJ"
        assertEquals(WifiCredentials("pixboom-spark", "aB3dEf7hJ"), parseCameraWifiText(screen))
        assertNull(parseCameraWifiText("SSID: pixboom-spark\nPassword: abc"))
        assertNull(parseCameraWifiText("http://192.168.1.1/index.html"))
    }

    @Test
    fun pseudoLogLiftsShadowsAndHoldsHighlights() {
        fun level(value: Int) = Assists.pseudoLog(intArrayOf((0xFF shl 24) or (value shl 16) or (value shl 8) or value))[0] and 0xFF
        val curve = (0..255).map(::level)
        assertTrue(curve.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(level(25) > 25)
        assertTrue(level(255) < 225)
    }

    @Test
    fun reconnectingSlowsDown() {
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L), (1..4).map(::reconnectDelayMillis))
    }

    @Test
    fun splitsWhiteBalanceFromTint() {
        val neutral = WhiteBalanceLabel.parse("5500K+00.0CC")!!
        assertEquals("5500K", neutral.kelvinText)
        assertEquals("Neutral", neutral.tintText)
        assertEquals("-2.5", WhiteBalanceLabel.parse("3200K-02.5CC")!!.tintText)
        assertNull(WhiteBalanceLabel.parse("Auto"))
    }

    @Test
    fun parsesCameraSnapshot() {
        assertEquals("live", state.mode)
        assertEquals(false, state.isRecording)
        assertEquals("M0001 C147", state.reel)
        assertNull(state.cameraSn)
        assertEquals(668.0, state.storageFreeGb)
        assertEquals("120", state.params.getValue(PixboomParam.FPS).value)
        assertEquals(1, state.playback.files.size)
        assertEquals(RecordButton("REC", "start_record", false), state.recordButton())
    }

    @Test
    fun recordButtonFollowsProfile() {
        assertEquals("stop_record", state.copy(isRecording = true).recordButton().command)
        assertEquals("start_buffer", state.copy(recordProfile = "buf").recordButton().command)
        assertEquals("stop_buffer", state.copy(recordProfile = "buf", recordPhase = "buf").recordButton().command)
        assertEquals("start_record", state.copy(recordProfile = "pre", recordPhase = "pre").recordButton().command)
    }

    @Test
    fun mapsToOpenCineSnapshot() {
        val session = CameraSessionID()
        val device = CameraDeviceID.provisional(PIXBOOM_INTEGRATION)
        val now = MonotonicInstant.now()
        val first = pixboomSnapshot(session, device, ControlEpoch(1), CameraSnapshot(session), LinkStatus.CONTROLLING, state, now)
        assertEquals(SettingValue.Iso(ISOValue.Manual(400)), first.value(SettingKey.ISO).value)
        assertEquals(SettingValue.Shutter(ShutterValue.Angle(180.0)), first.value(SettingKey.SHUTTER).value)
        assertEquals(SettingValue.WhiteBalance(WhiteBalanceValue.Kelvin(5500)), first.value(SettingKey.WHITE_BALANCE).value)
        assertEquals(RecordingState.IDLE, first.recording.value)

        val command = CameraCommand(CameraCommandIntent.Set(SettingValue.Iso(ISOValue.Manual(800))), CommandPreconditions(first))
        assertNull(first.rejection(command, now))
        // Kolejna identyczna ramka nie unieważnia komendy przygotowanej na poprzedniej.
        val second = pixboomSnapshot(session, device, ControlEpoch(1), first, LinkStatus.CONTROLLING, state, now)
        assertNull(second.rejection(command, now))
    }

    @Test
    fun unknownRecordingStaysUnknown() {
        val session = CameraSessionID()
        val snapshot = pixboomSnapshot(
            session, CameraDeviceID.provisional(PIXBOOM_INTEGRATION), ControlEpoch(), CameraSnapshot(session),
            LinkStatus.DISCONNECTED, null, MonotonicInstant.now(),
        )
        assertNull(snapshot.recording.value)
        assertTrue(snapshot.settings.isEmpty())
    }

    @Test
    fun cropsPillarboxFromPreview() {
        assertEquals(1.5, state.pictureAspect)
        assertEquals(Assists.Area(67, 0, 720, 480), Assists.pictureArea(854, 480, 1.5))
        assertEquals(Assists.Area(0, 0, 854, 480), Assists.pictureArea(854, 480, 16.0 / 9))
        assertEquals(Assists.Area(0, 26, 854, 427), Assists.pictureArea(854, 480, 2.0))
    }

    @Test
    fun readsMjpegParts() {
        val source = Buffer()
        repeat(2) { n ->
            source.writeUtf8("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: 3\r\n\r\n")
            source.write(byteArrayOf(n.toByte(), 2, 3)).writeUtf8("\r\n")
        }
        assertContentEquals(byteArrayOf(0, 2, 3), readMjpegPart(source))
        assertContentEquals(byteArrayOf(1, 2, 3), readMjpegPart(source))
        assertNull(readMjpegPart(source))
    }
}
