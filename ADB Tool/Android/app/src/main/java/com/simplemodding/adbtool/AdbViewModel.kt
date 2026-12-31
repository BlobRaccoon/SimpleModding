package com.simplemodding.adbtool

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

enum class Screen { Pair, Devices, Install, Terminal }

enum class Kind { Info, Ok, Warn, Error }

data class LogLine(val text: String, val kind: Kind = Kind.Info)

/** An APK waiting for the person to confirm (from "Open with" or an itch.io download). */
data class PendingApk(val uri: Uri, val name: String)

private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]|\u001B\\][^\u0007]*\u0007")

/** The interactive shell on one headset. */
class Terminal(private val manager: AdbManager) {
    var text by mutableStateOf("")
        private set
    var alive by mutableStateOf(false)
        private set

    val history = ArrayList<String>()
    private var out: OutputStream? = null
    private var stream: AdbStream? = null
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "adb-shell-writer").apply { isDaemon = true } }

    @Synchronized
    fun append(s: String) {
        var t = text + s
        if (t.length > 120_000) t = t.takeLast(100_000)
        text = t
    }

    fun clear() {
        synchronized(this) { text = "" }
    }

    fun start() {
        if (alive) return
        alive = true
        thread(isDaemon = true, name = "adb-shell-reader") {
            try {
                val s = manager.openStream("shell:")
                stream = s
                out = s.openOutputStream()
                val reader = InputStreamReader(s.openInputStream(), Charsets.UTF_8)
                val buf = CharArray(4096)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    append(String(buf, 0, n).replace(ANSI, "").replace("\r", ""))
                }
            } catch (e: Exception) {
                append("\n[shell error: ${e.message ?: e.javaClass.simpleName}]\n")
            } finally {
                alive = false
                append("\n[shell closed]\n")
            }
        }
    }

    fun send(line: String) {
        writer.execute {
            try {
                val o = out
                if (o == null) {
                    append("[the shell is not ready yet]\n")
                } else {
                    o.write((line + "\n").toByteArray(Charsets.UTF_8))
                    o.flush()
                }
            } catch (e: Exception) {
                append("[could not send: ${e.message ?: e.javaClass.simpleName}]\n")
            }
        }
    }

    fun stop() {
        runCatching { stream?.close() }
        alive = false
    }
}

/** A connected headset. */
class Headset(val host: String, val port: Int, val manager: AdbManager) {
    var model by mutableStateOf("")
    var codename by mutableStateOf("")
    var androidVersion by mutableStateOf("")
    var alive by mutableStateOf(true)
    val terminal = Terminal(manager)

    val address: String get() = "$host:$port"
    val title: String
        get() = when (codename) {
            "hollywood" -> "Meta Quest 2"
            "eureka" -> "Meta Quest 3"
            "panther" -> "Meta Quest 3S"
            "seacliff" -> "Meta Quest Pro"
            else -> model.ifBlank { "Android device" }
        }
    val image: Int
        get() = when (codename) {
            "hollywood" -> R.drawable.quest_2
            "eureka" -> R.drawable.quest_3
            "panther" -> R.drawable.quest_3s
            "seacliff" -> R.drawable.quest_pro
            else -> R.drawable.headset
        }
}

private class HelpEntry(val usage: String, val text: String)

private const val HELP_PAGE_SIZE = 5
private val HELP = listOf(
    HelpEntry("help [page]", "Show this list. Example: help 2 shows the second page."),
    HelpEntry("clear", "Clear the screen."),
    HelpEntry("exit", "Close the terminal."),
    HelpEntry("install", "Go to the Install tab to put an APK from this phone onto the headset."),
    HelpEntry("uninstall <package>", "Remove an app. Example: uninstall com.example.app"),
    HelpEntry("apps", "List the apps you installed."),
    HelpEntry("battery", "Show battery level and charging state."),
    HelpEntry("info", "Show model, Android version and free storage."),
    HelpEntry("ls /sdcard", "Any other command runs on the headset itself. This one lists its storage."),
    HelpEntry("getprop ro.product.model", "Another headset command: prints the model name."),
    HelpEntry("reboot", "Restart the headset. Only use it when you mean to."),
)

class AdbViewModel(app: Application) : AndroidViewModel(app) {
    var screen by mutableStateOf(Screen.Pair)
    val headsets = mutableStateListOf<Headset>()
    var terminalHeadset by mutableStateOf<Headset?>(null)

    // Pairing page
    val pairLog = mutableStateListOf<LogLine>()
    var busy by mutableStateOf(false)

    // Install page
    val installLog = mutableStateListOf<LogLine>()
    var installProgress by mutableStateOf<Float?>(null)
    var targetHost by mutableStateOf<String?>(null)
    var pendingApk by mutableStateOf<PendingApk?>(null)
    var downloading by mutableStateOf(false)

    val installing: Boolean get() = installProgress != null

    private val context get() = getApplication<Application>()

    private fun pairSay(text: String, kind: Kind = Kind.Info) {
        pairLog.add(LogLine(text, kind))
    }

    private fun installSay(text: String, kind: Kind = Kind.Info) {
        installLog.add(LogLine(text, kind))
        while (installLog.size > 200) installLog.removeAt(0)
    }

    // ---------------------------------------------------------------- pairing

    fun pair(code: String, manualPairing: String, manualConnectPort: String) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            pairLog.clear()
            try {
                doPair(code.trim(), manualPairing.trim(), manualConnectPort.trim())
            } catch (e: Exception) {
                pairSay(friendly(e), Kind.Error)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun doPair(code: String, manualPairing: String, manualConnectPort: String) {
        if (!Regex("^[0-9]{6}$").matches(code)) {
            pairSay("The pairing code is the 6 digits shown on the headset.", Kind.Warn)
            return
        }

        val host: String
        val port: Int
        if (manualPairing.isNotEmpty()) {
            val parts = manualPairing.split(":")
            val p = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size != 2 || p == null) {
                pairSay("Type the address as ip:port, for example 192.168.1.20:37215.", Kind.Warn)
                return
            }
            host = parts[0]
            port = p
        } else {
            pairSay("Looking for the pairing screen on your Wi-Fi...")
            val hit = discoverServices(context, SERVICE_PAIRING, 25_000, true).firstOrNull()
            if (hit == null) {
                pairSay(
                    "Could not find the pairing screen. On the headset, open Wireless debugging and choose " +
                        "'Pair device with pairing code', keep that screen open, and check the phone is on the same Wi-Fi.",
                    Kind.Error,
                )
                return
            }
            host = hit.host
            port = hit.port
        }

        pairSay("Found the headset at $host. Pairing...")
        val manager = withContext(Dispatchers.IO) { AdbManager(context) }
        try {
            val ok = withContext(Dispatchers.IO) { manager.pair(host, port, code) }
            if (!ok) throw IllegalStateException("The headset refused the code.")
        } catch (e: Exception) {
            pairSay(
                "Pairing failed. Check the code is still the one on screen (it changes each time you open it). " +
                    "(${e.message ?: e.javaClass.simpleName})",
                Kind.Error,
            )
            return
        }
        pairSay("Paired.", Kind.Ok)

        var connectPort = manualConnectPort.toIntOrNull()
        if (connectPort == null) {
            pairSay("Looking for the connection port...")
            connectPort = discoverServices(context, SERVICE_CONNECT, 20_000, true, onlyHost = host).firstOrNull()?.port
        }
        if (connectPort == null) {
            pairSay(
                "Paired, but the connection port was not found. Make sure Wireless debugging is switched on, " +
                    "then press 'Connect to a paired headset'.",
                Kind.Warn,
            )
            return
        }

        val headset = connectAndRegister(manager, host, connectPort)
        pairSay("Connected to ${headset.title}.", Kind.Ok)
        openTerminal(headset)
    }

    /** For a headset that already trusts this phone: no code needed. */
    fun connectPaired() {
        if (busy) return
        viewModelScope.launch {
            busy = true
            pairLog.clear()
            try {
                pairSay("Looking for headsets with Wireless debugging on...")
                val hits = discoverServices(context, SERVICE_CONNECT, 6_000, false)
                if (hits.isEmpty()) {
                    pairSay(
                        "No headsets found. Switch on Wireless debugging on the headset and use the same Wi-Fi as this phone.",
                        Kind.Warn,
                    )
                    return@launch
                }
                var last: Headset? = null
                for (hit in hits) {
                    try {
                        val manager = withContext(Dispatchers.IO) { AdbManager(context) }
                        last = connectAndRegister(manager, hit.host, hit.port)
                        pairSay("Connected to ${last.title} (${hit.host}).", Kind.Ok)
                    } catch (e: Exception) {
                        pairSay("${hit.host}: ${friendly(e)}", Kind.Error)
                    }
                }
                if (last != null && hits.size == 1) openTerminal(last)
                else if (last != null) screen = Screen.Devices
            } finally {
                busy = false
            }
        }
    }

    private suspend fun connectAndRegister(manager: AdbManager, host: String, port: Int): Headset {
        val connected = withContext(Dispatchers.IO) { manager.connect(host, port) }
        if (!connected && !manager.isConnected) throw IllegalStateException("Could not connect to $host:$port.")
        val headset = Headset(host, port, manager)
        withContext(Dispatchers.IO) {
            runCatching { headset.model = manager.shell("getprop ro.product.model") }
            runCatching { headset.codename = manager.shell("getprop ro.product.device") }
            runCatching { headset.androidVersion = manager.shell("getprop ro.build.version.release") }
        }
        headsets.filter { it.host == host }.forEach {
            it.terminal.stop()
            runCatching { it.manager.close() }
            headsets.remove(it)
        }
        headsets.add(headset)
        if (targetHost == null) targetHost = host
        return headset
    }

    private fun friendly(e: Exception): String = when {
        e is AdbPairingRequiredException ->
            "The headset does not know this phone yet. Pair it with a code first."
        e.message?.contains("imed out", ignoreCase = true) == true ->
            "The headset did not answer. Check Wireless debugging is on and both devices share the Wi-Fi."
        else -> e.message ?: e.javaClass.simpleName
    }

    // ---------------------------------------------------------------- devices

    fun refreshDevices() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                headsets.toList().forEach { h -> h.alive = h.manager.isConnected }
            }
        }
    }

    fun disconnect(h: Headset) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                h.terminal.stop()
                runCatching { h.manager.disconnect() }
                runCatching { h.manager.close() }
            }
            headsets.remove(h)
            if (terminalHeadset == h) terminalHeadset = null
            if (targetHost == h.host) targetHost = headsets.firstOrNull()?.host
            if (screen == Screen.Terminal) screen = Screen.Devices
        }
    }

    fun targetHeadset(): Headset? = headsets.firstOrNull { it.host == targetHost && it.alive } ?: headsets.firstOrNull { it.alive }

    // ---------------------------------------------------------------- terminal

    fun openTerminal(h: Headset) {
        terminalHeadset = h
        screen = Screen.Terminal
        if (!h.terminal.alive) {
            h.terminal.clear()
            h.terminal.append("Connected to ${h.title}. Type help to see the commands.\n")
            h.terminal.start()
        }
    }

    fun closeTerminal() {
        screen = Screen.Devices
    }

    fun runTerminalLine(h: Headset, raw: String) {
        val line = raw.trim()
        if (line.isEmpty()) return
        val t = h.terminal
        t.history.add(line)
        val parts = line.split(Regex("\\s+"))
        val rest = parts.drop(1)
        when (parts[0].lowercase()) {
            "help" -> {
                t.append("$ $line\n")
                t.append(helpPage(rest.firstOrNull()))
            }
            "clear" -> t.clear()
            "exit" -> closeTerminal()
            "install" -> {
                t.append("$ $line\nOpening the Install tab...\n")
                targetHost = h.host
                screen = Screen.Install
            }
            "apps" -> t.send("pm list packages -3")
            "battery" -> t.send("dumpsys battery | grep -E 'level|status|powered|temperature'")
            "info" -> t.send("getprop ro.product.model; getprop ro.build.version.release; getprop ro.product.device; df -h /sdcard | tail -n 1")
            "uninstall" -> {
                if (rest.size != 1 || !Regex("^[A-Za-z0-9._]+$").matches(rest[0])) {
                    t.append("$ $line\nUsage: uninstall com.example.app\n")
                } else {
                    t.send("pm uninstall ${rest[0]}")
                }
            }
            else -> t.send(line)
        }
    }

    private fun helpPage(arg: String?): String {
        val pages = (HELP.size + HELP_PAGE_SIZE - 1) / HELP_PAGE_SIZE
        val page = if (arg == null) 1 else arg.toIntOrNull()
        if (page == null || page < 1 || page > pages) return "There are $pages pages. Try: help 1 to help $pages\n"
        val sb = StringBuilder("Commands (page $page of $pages)\n")
        HELP.drop((page - 1) * HELP_PAGE_SIZE).take(HELP_PAGE_SIZE).forEach {
            sb.append("  ${it.usage}\n      ${it.text}\n")
        }
        if (page < pages) sb.append("Type help ${page + 1} for more.\n")
        return sb.toString()
    }

    // ---------------------------------------------------------------- install

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0 && c.moveToFirst()) return c.getString(i)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "app.apk"
    }

    private fun sizeOf(uri: Uri): Long {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex(OpenableColumns.SIZE)
                    if (i >= 0 && c.moveToFirst() && !c.isNull(i)) return c.getLong(i)
                }
            }
        }
        val path = uri.path
        return if (path != null) File(path).length() else -1L
    }

    fun offerApk(uri: Uri) {
        pendingApk = PendingApk(uri, displayName(uri))
        screen = Screen.Install
    }

    fun confirmPending() {
        val p = pendingApk ?: return
        pendingApk = null
        installUri(p.uri)
    }

    fun declinePending() {
        pendingApk?.let { cleanupIfCached(it.uri) }
        pendingApk = null
    }

    private fun cleanupIfCached(uri: Uri) {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return)
            if (f.absolutePath.startsWith(context.cacheDir.absolutePath)) f.delete()
        }
    }

    fun installUri(uri: Uri) {
        if (installing) return
        val h = targetHeadset()
        if (h == null) {
            installSay("Connect a headset first (Pair tab).", Kind.Warn)
            return
        }
        viewModelScope.launch {
            installProgress = 0f
            try {
                withContext(Dispatchers.IO) { installBlocking(h, uri) }
            } catch (e: Exception) {
                installSay("Install failed: ${e.message ?: e.javaClass.simpleName}", Kind.Error)
                h.alive = h.manager.isConnected
            } finally {
                installProgress = null
                cleanupIfCached(uri)
            }
        }
    }

    private fun installBlocking(h: Headset, source: Uri) {
        var uri = source
        var name = displayName(uri)

        if (name.endsWith(".zip", ignoreCase = true)) {
            installSay("Looking inside $name...")
            val extracted = extractSingleApk(uri)
            uri = Uri.fromFile(extracted)
            name = extracted.name
        }
        val size = sizeOf(uri)
        if (size <= 0) throw IllegalStateException("Could not read $name.")

        installSay("Installing $name (${size / 1024 / 1024} MB) onto ${h.title}...")
        val stream = h.manager.openStream("exec:cmd package install -r -S $size")
        try {
            val out = stream.openOutputStream()
            val input: InputStream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open $name.")
            input.use {
                val buf = ByteArray(64 * 1024)
                var sent = 0L
                var lastUi = 0L
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    sent += n
                    val now = System.currentTimeMillis()
                    if (now - lastUi > 120) {
                        installProgress = (sent.toFloat() / size).coerceIn(0f, 1f)
                        lastUi = now
                    }
                }
            }
            out.flush()
            installProgress = 1f
            val result = stream.openInputStream().readBytes().toString(Charsets.UTF_8).replace("\r", "").trim()
            if (result.contains("Success")) {
                installSay("Installed $name.", Kind.Ok)
            } else {
                val hint = when {
                    result.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") ->
                        "A copy signed with a different key is already installed. Uninstall it first (uninstall <package> in the terminal). This erases its data."
                    result.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE") -> "The headset is out of storage space."
                    result.contains("INSTALL_FAILED_NO_MATCHING_ABIS") || result.contains("INSTALL_FAILED_OLDER_SDK") ->
                        "This APK is not built for Quest."
                    result.contains("INSTALL_FAILED_VERSION_DOWNGRADE") ->
                        "A newer version is already installed."
                    else -> ""
                }
                installSay("Install failed: ${result.ifBlank { "no answer from the headset" }}", Kind.Error)
                if (hint.isNotEmpty()) installSay(hint, Kind.Warn)
            }
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun extractSingleApk(zip: Uri): File {
        val dir = File(context.cacheDir, "install").apply { mkdirs() }
        var result: File? = null
        var count = 0
        val input = context.contentResolver.openInputStream(zip) ?: throw IllegalStateException("Could not open the zip.")
        ZipInputStream(input).use { z ->
            while (true) {
                val entry = z.nextEntry ?: break
                if (entry.isDirectory || !entry.name.endsWith(".apk", ignoreCase = true)) continue
                count++
                if (count > 1) throw IllegalStateException("The zip holds more than one APK. Unzip it and pick the one you want.")
                val f = File(dir, entry.name.substringAfterLast('/'))
                f.outputStream().use { o -> z.copyTo(o) }
                result = f
            }
        }
        return result ?: throw IllegalStateException("There is no APK inside that zip.")
    }

    // ---------------------------------------------------------------- itch.io downloads

    fun downloadFromBrowser(url: String, userAgent: String?, disposition: String?, mime: String?) {
        if (downloading) return
        viewModelScope.launch {
            downloading = true
            try {
                val name = URLUtil.guessFileName(url, disposition, mime)
                val lower = name.lowercase()
                if (!lower.endsWith(".apk") && !lower.endsWith(".zip")) {
                    installSay("That download ($name) is not an APK or a zip, so it was skipped.", Kind.Warn)
                    return@launch
                }
                installSay("Downloading $name...")
                val file = withContext(Dispatchers.IO) { download(url, userAgent, name) }
                installSay("Downloaded $name.", Kind.Ok)
                pendingApk = PendingApk(Uri.fromFile(file), name)
            } catch (e: Exception) {
                installSay("Download failed: ${e.message ?: e.javaClass.simpleName}", Kind.Error)
            } finally {
                downloading = false
            }
        }
    }

    private fun download(url: String, userAgent: String?, name: String): File {
        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val file = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        if (userAgent != null) conn.setRequestProperty("User-Agent", userAgent)
        CookieManager.getInstance().getCookie(url)?.let { conn.setRequestProperty("Cookie", it) }
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("The server answered ${conn.responseCode}.")
            conn.inputStream.use { i -> file.outputStream().use { o -> i.copyTo(o) } }
        } finally {
            conn.disconnect()
        }
        return file
    }

    override fun onCleared() {
        headsets.forEach {
            it.terminal.stop()
            runCatching { it.manager.close() }
        }
        super.onCleared()
    }
}
