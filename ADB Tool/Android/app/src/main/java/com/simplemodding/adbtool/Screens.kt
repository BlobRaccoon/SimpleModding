package com.simplemodding.adbtool

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ shell of the app

@Composable
fun AppRoot(vm: AdbViewModel) {
    BackHandler(enabled = vm.screen == Screen.Terminal) { vm.closeTerminal() }

    Column(Modifier.fillMaxSize().background(Ink)) {
        Header()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (vm.screen) {
                Screen.Pair -> PairScreen(vm)
                Screen.Devices -> DevicesScreen(vm)
                Screen.Install -> InstallScreen(vm)
                Screen.Terminal -> {
                    val h = vm.terminalHeadset
                    if (h != null) TerminalScreen(vm, h) else DevicesScreen(vm)
                }
            }
        }
        if (vm.screen != Screen.Terminal) NavBar(vm)
    }

    vm.pendingApk?.let { apk ->
        val target = vm.targetHeadset()
        AlertDialog(
            onDismissRequest = { vm.declinePending() },
            containerColor = Surface200,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("Install this app?") },
            text = {
                Text(
                    if (target == null) "${apk.name}\n\nNo headset is connected yet. Pair one first."
                    else "${apk.name}\n\nIt will be installed onto ${target.title}.",
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.confirmPending() }, enabled = target != null) {
                    Text("Yes, install", color = if (target != null) Accent else Surface400)
                }
            },
            dismissButton = { TextButton(onClick = { vm.declinePending() }) { Text("No", color = TextPrimary) } },
        )
    }
}

@Composable
private fun Header() {
    Row(
        Modifier.fillMaxWidth().stripes().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painterResource(R.drawable.logo),
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
        )
        Column(Modifier.padding(start = 12.dp)) {
            Text("SIMPLE MODDING", color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 18.sp, letterSpacing = 0.5.sp)
            Text("ADB Tool", color = TextMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NavBar(vm: AdbViewModel) {
    Row(Modifier.fillMaxWidth().background(Surface100)) {
        listOf(Screen.Pair to "Pair", Screen.Devices to "Devices", Screen.Install to "Install").forEach { (s, label) ->
            val selected = vm.screen == s
            Column(
                Modifier.weight(1f).clickable { vm.screen = s }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.width(28.dp).height(3.dp).background(if (selected) Accent else Surface100))
                Spacer(Modifier.height(8.dp))
                Text(
                    label.uppercase(),
                    color = if (selected) Accent else TextMuted,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 1.sp,
                )
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 24.sp)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, color = TextMuted, fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier)
}

// ------------------------------------------------------------------ pair

@Composable
private fun PairScreen(vm: AdbViewModel) {
    var code by rememberSaveable { mutableStateOf("") }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var manualPair by rememberSaveable { mutableStateOf("") }
    var manualConnect by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Title("Pair a headset")
        Body(
            "On your Quest, open Settings, then System, then Developer, then Wireless debugging, and choose " +
                "'Pair device with pairing code'. Leave that screen open, then type the code here. " +
                "You do not need the IP address or port.",
        )
        OutlinedTextField(
            value = code,
            onValueChange = { v -> code = v.filter { it.isDigit() }.take(6) },
            label = { Text("6-digit pairing code") },
            singleLine = true,
            enabled = !vm.busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (code.length == 6) vm.pair(code, manualPair, manualConnect) }),
            textStyle = TextStyle(fontFamily = Mono, fontSize = 24.sp, letterSpacing = 4.sp),
            colors = fieldColors(),
            shape = ButtonShape,
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(
            if (vm.busy) "Working..." else "Pair and connect",
            onClick = { vm.pair(code, manualPair, manualConnect) },
            enabled = code.length == 6 && !vm.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        GhostButton(
            "Connect to a paired headset",
            onClick = { vm.connectPaired() },
            enabled = !vm.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Surface300)
        LogBox(vm.pairLog)

        Text(
            if (advanced) "Advanced  (hide)" else "Advanced",
            color = TextMuted,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            modifier = Modifier.clickable { advanced = !advanced }.padding(vertical = 4.dp),
        )
        if (advanced) {
            Body("Only needed if the phone cannot find the headset by itself. Both are shown on the headset.")
            OutlinedTextField(
                value = manualPair,
                onValueChange = { manualPair = it.trim() },
                label = { Text("Pairing address (ip:port)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                colors = fieldColors(),
                shape = ButtonShape,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = manualConnect,
                onValueChange = { manualConnect = it.filter { c -> c.isDigit() }.take(5) },
                label = { Text("Connection port (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = fieldColors(),
                shape = ButtonShape,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ------------------------------------------------------------------ devices

@Composable
private fun DevicesScreen(vm: AdbViewModel) {
    // Keep the status labels honest: check the connections every few seconds while this page is open.
    LaunchedEffect(Unit) {
        while (true) {
            vm.refreshDevices()
            delay(4000)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Title("Devices")
        vm.notice?.let { Body(it) }
        if (vm.headsets.isEmpty()) {
            Body("No headset is connected. Go to the Pair tab to connect one.")
        }
        vm.headsets.forEach { h -> DeviceCard(vm, h) }
    }
}

@Composable
private fun DeviceCard(vm: AdbViewModel, h: Headset) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().background(Surface100, shape).border(1.dp, Surface300, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(h.image), contentDescription = h.title, modifier = Modifier.size(56.dp), contentScale = ContentScale.Fit)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(h.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    buildString {
                        append(h.address)
                        if (h.androidVersion.isNotBlank()) append("  ·  Android ${h.androidVersion}")
                    },
                    color = TextMuted,
                    fontFamily = Mono,
                    fontSize = 12.sp,
                )
            }
            if (h.alive) StatusLabel("CONNECTED", Accent) else StatusLabel("OFFLINE", Danger)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Terminal", onClick = { vm.openTerminal(h) }, modifier = Modifier.weight(1f))
            if (!h.alive) GhostButton("Reconnect", onClick = { vm.reconnect(h) }, modifier = Modifier.weight(1f))
            GhostButton("Disconnect", onClick = { vm.disconnect(h) }, danger = true, modifier = Modifier.weight(1f))
        }
    }
}

// ------------------------------------------------------------------ install

private const val ITCH_HOME = "https://itch.io/games/platform-android"

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InstallScreen(vm: AdbViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var web by remember { mutableStateOf<WebView?>(null) }
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.installUri(uri)
    }

    BackHandler(enabled = tab == 1 && web?.canGoBack() == true) { web?.goBack() }
    DisposableEffect(Unit) { onDispose { web?.destroy(); web = null } }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title("Install apps")

        LaunchedEffect(Unit) { vm.refreshDevices() }
        val targets = vm.headsets.toList()
        if (targets.isEmpty()) {
            Body("Pair a headset first, then you can put APKs on it.")
        } else if (targets.size > 1) {
            Text("INSTALL TO", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                targets.forEach { h ->
                    Chip(h.title, selected = vm.targetHeadset() == h) { vm.targetHost = h.host }
                }
            }
        } else {
            Body("Installing to ${targets[0].title}.")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("From this phone", selected = tab == 0) { tab = 0 }
            Chip("Search itch.io", selected = tab == 1) { tab = 1 }
        }

        vm.installProgress?.let { p ->
            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Surface300)
        }

        if (tab == 0) {
            Body("Choose an APK (or a zip with one APK inside). You can also open an APK from your Files app and pick this app.")
            PrimaryButton(
                if (vm.installing) "Installing..." else "Choose an APK",
                onClick = { picker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/octet-stream", "*/*")) },
                enabled = !vm.installing && targets.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            )
            LogBox(vm.installLog)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search itch.io") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, capitalization = KeyboardCapitalization.None),
                    keyboardActions = KeyboardActions(onSearch = { web?.loadUrl(itchUrl(query)) }),
                    colors = fieldColors(),
                    shape = ButtonShape,
                    modifier = Modifier.weight(1f),
                )
                GhostButton("Go", onClick = { web?.loadUrl(itchUrl(query)) })
            }
            if (vm.downloading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Surface300)
            LogBox(vm.installLog.takeLast(3))
            Box(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, Surface300, RoundedCornerShape(8.dp)),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = {
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
                            setDownloadListener { url, userAgent, disposition, mime, _ ->
                                vm.downloadFromBrowser(url, userAgent, disposition, mime)
                            }
                            loadUrl(ITCH_HOME)
                            web = this
                        }
                    },
                )
            }
        }
    }
}

private fun itchUrl(query: String): String =
    if (query.isBlank()) ITCH_HOME else "https://itch.io/search?q=" + Uri.encode(query.trim())

// ------------------------------------------------------------------ terminal

@Composable
private fun TerminalScreen(vm: AdbViewModel, h: Headset) {
    var input by remember { mutableStateOf("") }
    var historyIndex by remember { mutableIntStateOf(-1) }
    val scroll = rememberScrollState()
    val text = h.terminal.text

    LaunchedEffect(text.length) { scroll.scrollTo(scroll.maxValue) }

    fun submit() {
        if (input.isBlank()) return
        vm.runTerminalLine(h, input)
        input = ""
        historyIndex = -1
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Back", onClick = { vm.closeTerminal() })
            Column(Modifier.weight(1f)) {
                Text(h.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(h.address, color = TextMuted, fontFamily = Mono, fontSize = 11.sp)
            }
            if (h.terminal.alive) StatusLabel("LIVE", Accent) else StatusLabel("CLOSED", Danger)
        }

        Box(
            Modifier.weight(1f).fillMaxWidth()
                .background(Ink, RoundedCornerShape(8.dp))
                .border(1.dp, Surface300, RoundedCornerShape(8.dp))
                .padding(10.dp),
        ) {
            SelectionContainer {
                Text(
                    text,
                    color = TextPrimary,
                    fontFamily = Mono,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.fillMaxSize().verticalScroll(scroll),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("type a command, or help", fontFamily = Mono) },
                singleLine = true,
                textStyle = TextStyle(fontFamily = Mono, fontSize = 14.sp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                colors = fieldColors(),
                shape = ButtonShape,
                modifier = Modifier.weight(1f),
            )
            PrimaryButton("Send", onClick = { submit() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Previous", modifier = Modifier.weight(1f), onClick = {
                val hist = h.terminal.history
                if (hist.isNotEmpty()) {
                    historyIndex = if (historyIndex < 0) hist.size - 1 else maxOf(0, historyIndex - 1)
                    input = hist[historyIndex]
                }
            })
            GhostButton("Next", modifier = Modifier.weight(1f), onClick = {
                val hist = h.terminal.history
                if (historyIndex >= 0) {
                    historyIndex++
                    if (historyIndex >= hist.size) {
                        historyIndex = -1
                        input = ""
                    } else {
                        input = hist[historyIndex]
                    }
                }
            })
            GhostButton("Clear", modifier = Modifier.weight(1f), onClick = { h.terminal.clear() })
        }
    }
}
