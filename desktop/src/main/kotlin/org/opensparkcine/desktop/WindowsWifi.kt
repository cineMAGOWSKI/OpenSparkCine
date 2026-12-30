package org.opensparkcine.desktop

// The computer's Wi-Fi, as far as the connection card needs it. Read through wlanapi.dll: netsh
// output is translated by Windows, and asking for the network's name needs the location permission.

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val INTERFACE_BYTES = 532L
private const val INTERFACE_STATE_OFFSET = 528L
private const val CONNECTED = 1
private const val RADIO_STATE_OPCODE = 4
private const val CONNECTION_OPCODE = 7
private const val PROFILE_BYTES = 516L
private const val NAME_CHARS = 256
private const val RADIO_ON = 1

/** [WifiState.UNKNOWN] where Windows will not say, so the card keeps its general text. */
internal fun readWifiState(): WifiState = runCatching {
    Arena.ofConfined().use { arena -> Wlan(arena).state() }
}.getOrDefault(WifiState.UNKNOWN)

/**
 * The saved profile of the Wi-Fi this computer is on; the password stays with Windows. Newer
 * Windows may keep the connection's details behind the location permission, so the network list's
 * name is the fallback, taken only if it matches a saved profile.
 */
internal fun currentWifiName(): String? = runCatching {
    Arena.ofConfined().use { arena -> Wlan(arena).connectedProfile() }
}.getOrNull() ?: runCatching {
    val saved = Arena.ofConfined().use { arena -> Wlan(arena).savedProfiles() }
    val script = "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-NetAdapter -Physical | " +
        "Where-Object PhysicalMediaType -like '*802.11*' | Get-NetConnectionProfile -ErrorAction SilentlyContinue | " +
        "ForEach-Object Name"
    val process = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script)
        .redirectError(ProcessBuilder.Redirect.DISCARD).start()
    if (!process.waitFor(10, TimeUnit.SECONDS)) return@runCatching null.also { process.destroy() }
    process.inputStream.bufferedReader().readLines().firstNotNullOfOrNull { name ->
        // Windows numbers a network list entry it has seen twice: "name 2".
        name.takeIf { it in saved } ?: name.replace(Regex(" \\d+$"), "").takeIf { it in saved }
    }
}.getOrNull()

/**
 * Asks Windows to connect with the profile it saved for [name], which any account may do.
 * False when it refuses, for one because this computer has never joined that network; true does
 * not yet mean connected.
 */
internal fun connectWifi(profile: String): Boolean = runCatching {
    Arena.ofConfined().use { arena -> Wlan(arena).connect(profile) }
}.getOrDefault(false)

/** Joins the camera's network and, if that does not get us there, shows the list to choose from. */
internal suspend fun joinCameraOrShowList(name: String) = withContext(Dispatchers.IO) {
    if (connectWifi(name)) {
        repeat(8) {
            delay(1_000)
            if (readWifiState() == WifiState.CAMERA_NETWORK) return@withContext
        }
    }
    openWifiList()
}

internal val onWindows: Boolean = System.getProperty("os.name").startsWith("Windows")

/** The list of networks in the taskbar, or a Mac's Wi-Fi settings. */
internal fun openWifiList() {
    val command = if (onWindows) arrayOf("explorer.exe", "ms-availablenetworks:")
    else arrayOf("open", "x-apple.systempreferences:com.apple.wifi-settings-extension")
    runCatching { ProcessBuilder(*command).start() }
}

/** The camera serves its own network as 192.168.1.x, with itself at .1. */
private fun onCameraSubnet(): Boolean = NetworkInterface.getNetworkInterfaces().toList()
    .filter { it.isUp && (it.name.startsWith("wlan") || it.name.startsWith("wireless")) }
    .flatMap { it.inetAddresses.toList() }
    .any { it is Inet4Address && it.hostAddress.startsWith("192.168.1.") }

private class Wlan(private val arena: Arena) {
    private val library = SymbolLookup.libraryLookup("wlanapi.dll", arena)

    private fun call(name: String, descriptor: FunctionDescriptor, vararg arguments: Any): Any? =
        Linker.nativeLinker().downcallHandle(library.find(name).get(), descriptor).invokeWithArguments(*arguments)

    private fun check(result: Any?) = check(result == 0) { "wlanapi error $result" }

    /** Version 2 of the interface, the one from Windows Vista on. */
    private fun <T> session(block: (MemorySegment) -> T): T {
        val version = arena.allocate(JAVA_INT)
        val handleOut = arena.allocate(ADDRESS)
        check(call("WlanOpenHandle", FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
            2, MemorySegment.NULL, version, handleOut))
        val handle = handleOut.get(ADDRESS, 0)
        try {
            return block(handle)
        } finally {
            call("WlanCloseHandle", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS), handle, MemorySegment.NULL)
        }
    }

    private fun <T> interfaces(handle: MemorySegment, block: (List<MemorySegment>) -> T): T {
        val listOut = arena.allocate(ADDRESS)
        check(call("WlanEnumInterfaces", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
            handle, MemorySegment.NULL, listOut))
        val list = listOut.get(ADDRESS, 0).reinterpret(8)
        try {
            val count = list.get(JAVA_INT, 0)
            val all = list.reinterpret(8 + count * INTERFACE_BYTES)
            return block(List(count) { all.asSlice(8 + it * INTERFACE_BYTES, INTERFACE_BYTES) })
        } finally {
            free(list)
        }
    }

    /** True when at least one adapter accepted the request. */
    fun connect(profile: String): Boolean = session { handle ->
        // WLAN_CONNECTION_PARAMETERS: mode "profile" (0), its name, no SSID or BSSID list,
        // infrastructure network (1), no flags.
        val parameters = arena.allocate(40, 8)
        parameters.set(ADDRESS, 8, arena.allocateFrom(profile, StandardCharsets.UTF_16LE))
        parameters.set(JAVA_INT, 32, 1)
        interfaces(handle) { adapters ->
            adapters.any {
                call("WlanConnect", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    handle, it, parameters, MemorySegment.NULL) == 0
            }
        }
    }

    fun connectedProfile(): String? = session { handle ->
        interfaces(handle) { adapters ->
            adapters.firstNotNullOfOrNull { adapter ->
                val size = arena.allocate(JAVA_INT)
                val dataOut = arena.allocate(ADDRESS)
                val result = call("WlanQueryInterface",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    handle, adapter, CONNECTION_OPCODE, MemorySegment.NULL, size, dataOut, MemorySegment.NULL)
                if (result != 0) return@firstNotNullOfOrNull null
                val data = dataOut.get(ADDRESS, 0).reinterpret(size.get(JAVA_INT, 0).toLong())
                // WLAN_CONNECTION_ATTRIBUTES: state, mode, then the profile's name.
                name(data, 8).also { free(data) }.takeIf { it.isNotEmpty() }
            }
        }
    }

    fun savedProfiles(): Set<String> = session { handle ->
        interfaces(handle) { adapters ->
            adapters.flatMap { adapter ->
                val listOut = arena.allocate(ADDRESS)
                check(call("WlanGetProfileList", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                    handle, adapter, MemorySegment.NULL, listOut))
                val list = listOut.get(ADDRESS, 0).reinterpret(8)
                val count = list.get(JAVA_INT, 0)
                val all = list.reinterpret(8 + count * PROFILE_BYTES)
                List(count) { name(all, 8 + it * PROFILE_BYTES) }.also { free(list) }
            }.toSet()
        }
    }

    /** A WCHAR[256] field, up to its terminator. */
    private fun name(memory: MemorySegment, offset: Long): String =
        String(memory.asSlice(offset, NAME_CHARS * 2L).toArray(JAVA_BYTE), StandardCharsets.UTF_16LE).substringBefore('\u0000')

    fun state(): WifiState = session { handle ->
        interfaces(handle) { adapters ->
            var radioOn = false
            var connected = false
            adapters.forEach {
                if (radioOn(handle, it)) radioOn = true
                if (it.get(JAVA_INT, INTERFACE_STATE_OFFSET) == CONNECTED) connected = true
            }
            when {
                adapters.isEmpty() -> WifiState.UNKNOWN
                !radioOn -> WifiState.OFF
                !connected -> WifiState.NOT_CONNECTED
                onCameraSubnet() -> WifiState.CAMERA_NETWORK
                else -> WifiState.OTHER_NETWORK
            }
        }
    }

    /** A radio counts as on when one of its PHYs is on both in software and by the hardware switch. */
    private fun radioOn(handle: MemorySegment, guid: MemorySegment): Boolean {
        val size = arena.allocate(JAVA_INT)
        val dataOut = arena.allocate(ADDRESS)
        check(call("WlanQueryInterface",
            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
            handle, guid, RADIO_STATE_OPCODE, MemorySegment.NULL, size, dataOut, MemorySegment.NULL))
        val data = dataOut.get(ADDRESS, 0).reinterpret(size.get(JAVA_INT, 0).toLong())
        val on = (0 until data.get(JAVA_INT, 0)).any { phy ->
            val at = 4L + phy * 12L
            data.get(JAVA_INT, at + 4) == RADIO_ON && data.get(JAVA_INT, at + 8) == RADIO_ON
        }
        free(data)
        return on
    }

    private fun free(memory: MemorySegment) {
        call("WlanFreeMemory", FunctionDescriptor.ofVoid(ADDRESS), memory)
    }
}
