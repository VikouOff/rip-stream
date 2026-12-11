package online.vikou.ripstream.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import online.vikou.ripstream.BuildConfig
import online.vikou.ripstream.Job
import online.vikou.ripstream.Source
import online.vikou.ripstream.ThemeMode

@Composable
fun Root(state: AppState) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Poll the server only while the app is on screen; the workers handle the background.
    LaunchedEffect(state.connected) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { state.refresh(); delay(if (state.jobs.any { it.isActive }) 2_500 else 10_000) }
        }
    }
    Box(Modifier.fillMaxSize().background(P.bg)) {
        if (!state.connected) {
            ConnectScreen(state)
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                Box(Modifier.weight(1f)) {
                    when (state.tab) {
                        Tab.Home -> HomeScreen(state)
                        Tab.Queue -> QueueScreen(state)
                        Tab.Settings -> SettingsScreen(state)
                    }
                }
                Divider()
                Row(Modifier.fillMaxWidth().background(P.bg).windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 6.dp)) {
                    TabItem(Icon.Home, "Home", state.tab == Tab.Home) { state.tab = Tab.Home }
                    TabItem(Icon.Queue, "Queue", state.tab == Tab.Queue) { state.tab = Tab.Queue }
                    TabItem(Icon.Settings, "Settings", state.tab == Tab.Settings) { state.tab = Tab.Settings }
                }
            }
        }
    }
}

@Composable
private fun Screen(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
            .padding(horizontal = 24.dp).padding(top = 20.dp, bottom = 28.dp),
        content = content,
    )
}

@Composable
private fun Header(left: String, right: String?, rightDot: Color? = null) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        T(left, Type.dots, modifier = Modifier.weight(1f))
        if (right != null) {
            if (rightDot != null) { Dot(rightDot); Spacer(Modifier.width(8.dp)) }
            T(right, Type.small.copy(fontSize = 12.sp), P.muted)
        }
    }
}

// ----------------------------------------------------------------- Connect
@Composable
fun ConnectScreen(state: AppState) {
    val s by state.prefs.settings.collectAsState()
    var server by remember { mutableStateOf(s.serverUrl) }
    var navidrome by remember { mutableStateOf(s.navidromeUrl) }
    var user by remember { mutableStateOf(s.username) }
    var pw by remember { mutableStateOf("") }
    var arl by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(s.backend) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)) {
        Screen {
            Header("RIP STREAM", null)
            Spacer(Modifier.height(24.dp))
            T("Connect", Type.display)
            T(if (mode == "lidarr") "your Lidarr." else "your server.", Type.display, P.muted)
            Spacer(Modifier.height(20.dp))
            Segmented(listOf("ripstream" to "Rip Stream server", "lidarr" to "Lidarr"), mode) { mode = it; err = null }
            Spacer(Modifier.height(14.dp))
            if (mode == "lidarr") { LidarrConnect(state); return@Screen }
            Card(padding = 0.dp) {
                Column {
                    Field("Server", server, { server = it }, mono = true)
                    Divider()
                    Field("Navidrome user", user, { user = it })
                    Divider()
                    Field("Password", pw, { pw = it }, secret = true)
                    Divider()
                    Field("Deezer ARL (optional)", arl, { arl = it }, secret = true)
                    if (advanced) {
                        Divider()
                        Field("Navidrome address as the server sees it (empty = server default)", navidrome, { navidrome = it }, mono = true)
                    }
                }
            }
            T(
                "The ARL is the \"arl\" cookie on deezer.com, needed to download from Deezer. Without it you can still use YouTube, SoundCloud, Qobuz or Tidal (Settings → Sources). Encrypted on this phone, only sent to your server.",
                Type.small, P.muted, Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp),
            )
            T(
                if (advanced) "Hide advanced" else "Advanced",
                Type.label, P.fg,
                Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable { advanced = !advanced }.padding(4.dp),
            )
            if (err != null) {
                Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 6.dp)) { Dot() }
                    Spacer(Modifier.width(10.dp))
                    T(err!!, Type.small, P.fg)
                }
            }
            Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
            PillButton(
                if (busy) "Connecting…" else "Connect",
                enabled = !busy && user.isNotBlank() && pw.isNotBlank(),
                onClick = {
                    busy = true; err = null
                    scope.launch {
                        state.prefs.update { it.copy(backend = "ripstream") }
                        err = state.connect(user, pw, arl, server, navidrome); busy = false
                    }
                },
            )
        }
    }
}

@Composable
private fun ColumnScope.LidarrConnect(state: AppState) {
    val s by state.prefs.settings.collectAsState()
    var url by remember { mutableStateOf(s.lidarrUrl.ifBlank { "http://" }) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Card(padding = 0.dp) {
        Column {
            Field("Lidarr address", url, { url = it }, mono = true)
            Divider()
            Field("API key", key, { key = it }, secret = true)
        }
    }
    T(
        "No Rip Stream server needed: shared links are read on this phone and added to Lidarr, which downloads them with your indexers and download client. " +
            "The API key is in Lidarr → Settings → General → Security. Address: what you open in the browser, e.g. http://192.168.1.10:8686 (with its URL base, e.g. /lidarr, if you set one).",
        Type.small, P.muted, Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp),
    )
    if (err != null) {
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 6.dp)) { Dot() }
            Spacer(Modifier.width(10.dp))
            T(err!!, Type.small, P.fg)
        }
    }
    Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
    PillButton(
        if (busy) "Connecting…" else "Connect to Lidarr",
        enabled = !busy && url.length > 8 && key.isNotBlank(),
        onClick = { busy = true; err = null; scope.launch { err = state.connectLidarr(url, key); busy = false } },
    )
}

// ----------------------------------------------------------------- Home
private fun platformOf(text: String): String? {
    val t = text.lowercase()
    return listOf(
        "spotify" to "Spotify", "deezer" to "Deezer", "music.youtube" to "YouTube Music",
        "youtu" to "YouTube", "music.apple" to "Apple Music", "tidal" to "Tidal",
        "soundcloud" to "SoundCloud", "bandcamp" to "Bandcamp", "shazam" to "Shazam",
        "qobuz" to "Qobuz", "amazon" to "Amazon Music",
        "tiktok" to "TikTok", "instagram" to "Instagram", "instagr.am" to "Instagram",
        "facebook" to "Facebook", "fb.watch" to "Facebook", "snapchat" to "Snapchat",
        "twitter.com" to "X", "x.com/" to "X", "t.co/" to "X", "reddit" to "Reddit", "redd.it" to "Reddit",
        "twitch.tv" to "Twitch",
    ).let { l -> if ("youtube.com/shorts/" in t) listOf("youtube.com/shorts/" to "YouTube Shorts") + l else l }
        .firstOrNull { t.contains(it.first) }?.second ?: if (t.contains("http")) "Link" else null
}

@Composable
fun HomeScreen(state: AppState) {
    val clipboard = LocalClipboardManager.current
    var input by remember(state.pendingInput) { mutableStateOf(state.pendingInput) }
    var clip by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val c = clipboard.getText()?.text?.trim()
        clip = c?.takeIf { it.contains("http") && state.jobs.none { j -> j.input == it } }
    }

    Screen {
        Header("RIP STREAM", if (state.error == null) "online" else "offline", if (state.error == null) P.fg else P.accent)
        Spacer(Modifier.height(32.dp))
        T(if (state.lidarrMode) "Share a link." else "Paste a link.", Type.display)
        T(if (state.lidarrMode) "Lidarr gets it." else "Get the FLAC.", Type.display, P.muted)
        Spacer(Modifier.height(26.dp))

        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp)).background(P.surface)
                .border(1.dp, P.line, RoundedCornerShape(18.dp)).padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (input.isEmpty()) T("Any music link, or Artist - Title", Type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), P.muted, maxLines = 1)
                BasicTextField(
                    input, { input = it }, singleLine = true,
                    textStyle = Type.body.copy(color = P.fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
                    cursorBrush = SolidColor(P.accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Link to rip" },
                )
            }
            IconButton(Icon.Paste, "Paste", { clipboard.getText()?.text?.let { input = it } }, background = P.bg)
        }
        Spacer(Modifier.height(14.dp))
        if (state.lidarrMode) {
            T("Artists and albums are added to Lidarr; a song or playlist adds the albums it's on.",
                Type.small.copy(fontSize = 12.sp), P.muted)
        } else SourcePicker(state, state.ripSource) { id ->
            if (state.available(id)) state.ripSource = id
            else { state.sourceMessage = "Connect ${Source.name(id)} first"; state.tab = Tab.Settings }
        }
        if (input.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            PillButton(if (state.lidarrMode) "Add to Lidarr" else "Rip it", { state.rip(input); input = "" })
        }

        val c = clip
        if (c != null && input.isBlank()) {
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(P.fg).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("In your clipboard", Type.small.copy(fontSize = 12.sp), P.bg.copy(alpha = 0.6f), Modifier.weight(1f))
                    T((platformOf(c) ?: "").uppercase(), Type.dots.copy(fontSize = 13.sp), P.bg.copy(alpha = 0.6f))
                }
                Spacer(Modifier.height(12.dp))
                T(c, Type.body, P.bg, maxLines = 2)
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(P.bg)
                        .clickable(role = Role.Button) { state.rip(c); clip = null },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) { Dot(); Spacer(Modifier.width(10.dp)); T(if (state.lidarrMode) "Add to Lidarr" else "Rip it", Type.body, P.fg) }
            }
        }

        if (state.jobs.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 4.dp)) {
                T("Recent", Type.label, P.muted, Modifier.weight(1f))
                T("Queue", Type.label, P.muted, Modifier.clickable { state.tab = Tab.Queue })
            }
            state.jobs.take(6).forEachIndexed { i, j ->
                JobRow(j)
                if (i < minOf(5, state.jobs.size - 1)) Divider()
            }
        } else {
            T(
                if (state.lidarrMode) "Tip: in Spotify, YouTube or any music app, tap Share, then Rip Stream. It's added to Lidarr and you're told when it's in your library."
                else "Tip: in Spotify, YouTube or any music app, tap Share, then Rip Stream. It rips in the background and tells you when it's done.",
                Type.small, P.muted, Modifier.padding(top = 30.dp),
            )
        }

        state.freeBytes?.let { free ->
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth()) {
                T(if (state.lidarrMode) "Lidarr storage" else "Server storage", Type.small, P.muted, Modifier.weight(1f))
                T("${free / 1_073_741_824} GB free", Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun JobRow(j: Job) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(j.label, Type.body, maxLines = 1)
            val sub = listOfNotNull(
                j.site.ifBlank { null }?.let { "From $it" } ?: platformOf(j.input),
                j.kind.ifBlank { null }?.takeIf { j.site.isBlank() || it != "video" }?.replaceFirstChar { it.uppercase() },
                when { j.paused -> "Paused"; j.status == "queued" -> "Waiting"
                    j.status == "running" -> if (j.source == "lidarr") "Downloading" else "Ripping"
                    j.status == "wanted" -> "Wanted in Lidarr"
                    j.status == "failed" -> "Failed"; j.status == "cancelled" -> "Cancelled"
                    j.missing.isNotEmpty() -> "${j.missing.size} not found"
                    j.kind == "video" && j.status == "done" -> "No song"; else -> null },
            ).joinToString(" · ")
            T(sub, Type.small.copy(fontSize = 12.5.sp), P.muted, maxLines = 1)
        }
        Spacer(Modifier.width(12.dp))
        when {
            j.status == "failed" -> Dot(P.accent, 8.dp)
            j.status == "cancelled" -> T("—", Type.dots.copy(fontSize = 16.sp), P.muted)
            j.kind == "video" && j.status == "done" -> T("—", Type.dots.copy(fontSize = 16.sp), P.muted)
            j.total > 0 -> T("${j.done}/${j.total}", Type.dots.copy(fontSize = 16.sp, letterSpacing = 0.sp))
            j.status == "done" -> T("OK", Type.dots.copy(fontSize = 16.sp))
            else -> Dot(P.muted, 8.dp)
        }
    }
}

// ----------------------------------------------------------------- Queue
@Composable
fun QueueScreen(state: AppState) {
    val a = state.active
    val scope = rememberCoroutineScope()
    Screen {
        val offline = state.error != null
        Header("QUEUE", when { offline -> "offline"; a == null -> "Idle"; a.paused -> "Paused"; state.lidarrMode -> "Lidarr"; else -> "Ripping" },
            if (a != null || offline) P.accent else P.muted)
        if (a == null && offline) {
            // the phone can't see the server: jobs keep running there, new shares wait for the network
            Spacer(Modifier.height(32.dp))
            T(if (state.lidarrMode) "Can't reach Lidarr." else "Can't reach the server.", Type.display)
            T("Downloads keep going there.", Type.display, P.muted)
        } else if (a == null) {
            Spacer(Modifier.height(32.dp))
            T(if (state.lidarrMode) "Nothing downloading." else "Nothing ripping.", Type.display)
            T(if (state.lidarrMode && state.jobs.any { it.status == "wanted" }) "Lidarr is searching." else "Share a link to start.", Type.display, P.muted)
        } else {
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                val pct = if (a.total > 0) "${(a.progress * 100).toInt()}%" else "…"
                T(pct, Type.bigDots, modifier = Modifier.weight(1f))
                if (a.total > 0) T("${a.done} of ${a.total}", Type.small, P.muted)
            }
            Spacer(Modifier.height(22.dp))
            T(a.label, Type.title, maxLines = 2)
            T(if (a.status == "queued") "Waiting for the queue" else a.current.ifBlank { "Working" }.let { "Now: $it" }, Type.small, P.muted, Modifier.padding(top = 4.dp), maxLines = 1)
            if (a.total > 0) {
                Spacer(Modifier.height(18.dp))
                DotGrid(total = a.total, done = a.done, failed = 0)
            }
            Spacer(Modifier.height(20.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(if (P.isDark) P.surface else Color(0xFF0A0A0A)).padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                (if (a.paused) a.log.takeLast(4) + online.vikou.ripstream.LogLine("info", "‖ paused") else a.log.takeLast(5)).forEachIndexed { i, l ->
                    val last = i == minOf(4, a.log.size - 1)
                    T(
                        l.text, Type.small.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 19.sp),
                        when { l.type == "error" -> Color(0xFFFF6B6B); last -> Color(0xFFF4F4F2); else -> Color(0xFF8F8F8C) },
                        maxLines = 1,
                    )
                }
            }
        }

        if (a != null) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (a.status == "running" && !state.lidarrMode) {
                    PillButton(
                        if (a.paused) "Resume" else "Pause",
                        { scope.launch { state.control(a, if (a.paused) "resume" else "pause") } },
                        Modifier.weight(1f), filled = false, dot = false, height = 48.dp,
                    )
                }
                PillButton(if (state.lidarrMode) "Remove from list" else "Cancel", { scope.launch { state.control(a, "cancel") } },
                    Modifier.weight(1f), filled = false, dot = false, height = 48.dp)
            }
        }

        val others = state.jobs.filter { it.id != a?.id }
        if (others.isNotEmpty()) {
            SectionLabel("History")
            others.forEachIndexed { i, j ->
                Box(Modifier.clickable { scope.launch { state.toggleDetails(j) } }) { JobRow(j) }
                state.expanded?.takeIf { it.id == j.id }?.let {
                    JobDetails(it)
                    if (state.lidarrMode) T("Remove from list", Type.small, P.accent,
                        Modifier.clickable(role = Role.Button) { scope.launch { state.control(it, "cancel") } }.padding(bottom = 12.dp))
                }
                if (i < others.size - 1) Divider()
            }
        }
        state.error?.let { T(it, Type.small, P.accent, Modifier.padding(top = 16.dp)) }
    }
}

@Composable
private fun JobDetails(j: Job) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        if (j.summary.isNotBlank()) T(j.summary.replaceFirstChar { it.uppercase() }, Type.small, P.muted)
        if (j.playlist.isNotBlank()) T("Playlist: ${j.playlist}", Type.small, P.muted)
        if (j.error.isNotBlank()) T(j.error, Type.small, P.accent)
        if (j.missing.isNotEmpty()) {
            T(if (j.source == "lidarr") "Not found in Lidarr" else "Not found on ${online.vikou.ripstream.Source.name(j.source)}", Type.label, P.fg, Modifier.padding(top = 10.dp, bottom = 4.dp))
            j.missing.forEach { m ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(P.accent, 5.dp); Spacer(Modifier.width(10.dp)); T(m, Type.small, maxLines = 1)
                }
            }
        }
        T(j.input, Type.small.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace), P.muted, Modifier.padding(top = 10.dp), maxLines = 2)
    }
}

// ----------------------------------------------------------------- Settings
@Composable
fun SettingsScreen(state: AppState) {
    val s by state.prefs.settings.collectAsState()
    val update = state.prefs::update
    Screen {
        Header("SETTINGS", (Presets.firstOrNull { it.id == s.theme }?.name ?: "Custom"), P.accent)
        Spacer(Modifier.height(12.dp))
        T("Make it yours.", Type.display.copy(fontSize = 34.sp))

        SectionLabel("Appearance")
        Segmented(
            listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
            s.mode,
        ) { m -> update { it.copy(mode = m, theme = if (it.theme == "custom") "mono" else it.theme) } }

        SectionLabel("Theme")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val dark = P.isDark
            Presets.forEach { p ->
                val pal = if (dark) p.dark else p.light
                ThemeSwatch(p.name, s.theme == p.id, Brush.linearGradient(listOf(pal.bg, pal.bg)), pal.accent) {
                    update { it.copy(theme = p.id) }
                }
            }
            ThemeSwatch(
                "Custom", s.theme == "custom",
                Brush.sweepGradient(CustomAccents.map { Color(it) } + Color(CustomAccents[0])), P.fg,
            ) { update { it.copy(theme = "custom") } }
        }
        if (s.theme == "custom") {
            Spacer(Modifier.height(12.dp))
            Card {
                Column {
                    T("Background", Type.small.copy(fontSize = 12.sp), P.muted)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CustomBackgrounds.forEach { (id, pal) ->
                            Chip(id.replaceFirstChar { it.uppercase() }, s.customBg == id, pal.bg) { update { it.copy(customBg = id) } }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    T("Accent", Type.small.copy(fontSize = 12.sp), P.muted)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CustomAccents.forEach { c ->
                            Chip("Accent", s.customAccent == c, Color(c), inner = true) { update { it.copy(customAccent = c) } }
                        }
                    }
                }
            }
        }

        SectionLabel("When a link is shared")
        Card(padding = 0.dp) {
            Column {
                Toggle("Rip automatically", "No confirmation, straight to the queue", s.autoRip) { v -> update { it.copy(autoRip = v) } }
                Divider()
                Toggle("Notify when done", "Including when the playlist is ready", s.notify) { v -> update { it.copy(notify = v) } }
                Divider()
                Toggle("Wi-Fi only", "Hold shares until you're on Wi-Fi", s.wifiOnly) { v -> update { it.copy(wifiOnly = v) } }
                if (!state.lidarrMode || s.plUrl.isNotBlank()) {
                    Divider()
                    Toggle("Public playlists", "Visible to everyone on Navidrome", s.publicPlaylists) { v -> update { it.copy(publicPlaylists = v) } }
                }
            }
        }

        if (state.lidarrMode) LidarrSection(state) else SourcesSection(state)

        SectionLabel(if (state.lidarrMode) "Lidarr" else "Server")
        Card(padding = 0.dp) {
            Column {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(if (state.error == null) P.fg else P.accent, 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        if (state.lidarrMode) {
                            T("Lidarr ${state.lidarrVersion} · ${if (state.error == null) "connected" else "offline"}", Type.body)
                            T(s.lidarrUrl.removePrefix("http://"), Type.small.copy(fontSize = 12.sp), P.muted)
                        } else {
                            T("${s.username} · ${if (state.error == null) "connected" else "offline"}", Type.body)
                            T(s.serverUrl.removePrefix("http://"), Type.small.copy(fontSize = 12.sp), P.muted)
                        }
                    }
                }
                Divider()
                Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { state.signOut() }.padding(16.dp)) {
                    T(if (state.lidarrMode) "Disconnect (switch to Rip Stream or another Lidarr)" else "Sign out (switch to Lidarr or another server)", Type.body, P.accent)
                }
            }
        }
        T("Rip Stream ${BuildConfig.VERSION_NAME}", Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 20.dp))
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ThemeSwatch(name: String, selected: Boolean, fill: Brush, accent: Color, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .then(if (selected) Modifier.border(2.dp, P.fg, RoundedCornerShape(18.dp)).padding(4.dp) else Modifier)
                .clip(RoundedCornerShape(if (selected) 14.dp else 18.dp)).background(fill)
                .border(1.dp, P.line, RoundedCornerShape(if (selected) 14.dp else 18.dp)),
            contentAlignment = Alignment.Center,
        ) { Dot(accent, 14.dp) }
        T(name, Type.small.copy(fontSize = 12.sp), if (selected) P.fg else P.muted, Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, color: Color, inner: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(if (inner) 40.dp else 44.dp).clip(CircleShape)
            .then(if (selected) Modifier.border(2.dp, P.fg, CircleShape) else Modifier.border(1.dp, P.line, CircleShape))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(if (inner) 22.dp else if (selected) 34.dp else 44.dp).clip(CircleShape).background(color))
    }
}


@Composable
fun LidarrSection(state: AppState) {
    val s by state.prefs.settings.collectAsState()
    val update = state.prefs::update
    LaunchedEffect(Unit) { if (state.lidarrRoots.isEmpty()) state.loadLidarrOptions() }

    SectionLabel("Adding to Lidarr")
    Card {
        Column {
            T("Root folder", Type.small.copy(fontSize = 12.sp), P.muted)
            state.lidarrRoots.forEach { r ->
                ChoiceRow(r.path, "${r.freeBytes / 1_073_741_824} GB free", s.lidarrRoot == r.path) { update { it.copy(lidarrRoot = r.path) } }
            }
            Spacer(Modifier.height(12.dp))
            T("Quality profile", Type.small.copy(fontSize = 12.sp), P.muted)
            state.lidarrQualities.forEach { q ->
                ChoiceRow(q.name, null, s.lidarrQuality == q.id) { update { it.copy(lidarrQuality = q.id) } }
            }
            Spacer(Modifier.height(12.dp))
            T("Metadata profile", Type.small.copy(fontSize = 12.sp), P.muted)
            state.lidarrMetadatas.forEach { m ->
                ChoiceRow(m.name, null, s.lidarrMetadata == m.id) { update { it.copy(lidarrMetadata = m.id) } }
            }
            if (state.lidarrRoots.isEmpty()) T("Loading from Lidarr…", Type.small, P.muted)
        }
    }
    SectionLabel("When you share an artist")
    Segmented(listOf("all" to "All", "latest" to "Latest", "future" to "New only", "none" to "Just add"), s.lidarrArtistMonitor) { v ->
        update { it.copy(lidarrArtistMonitor = v) }
    }
    T(when (s.lidarrArtistMonitor) {
        "all" -> "Every album is monitored and searched."
        "latest" -> "Only the latest album is downloaded; new releases too."
        "future" -> "Nothing now, but every new release is downloaded."
        else -> "The artist is added to Lidarr, nothing is downloaded."
    } + " Songs and albums always download their album; a playlist adds every album it contains.",
        Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 6.dp))
    PlaylistServerSection(state)
}

/** Lidarr has no playlists: the app rebuilds shared playlists on the Subsonic server (Navidrome…) that plays Lidarr's music. */
@Composable
private fun PlaylistServerSection(state: AppState) {
    val s by state.prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()
    SectionLabel("Playlists")
    if (s.plUrl.isNotBlank()) {
        Card(padding = 0.dp) {
            Column {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(P.fg, 8.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("${s.plServer.ifBlank { "Music server" }} · ${s.plUser}", Type.body)
                        T(s.plUrl.removePrefix("http://").removePrefix("https://"), Type.small.copy(fontSize = 12.sp), P.muted)
                    }
                }
                Divider()
                Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { state.disconnectPlaylistServer() }.padding(16.dp)) {
                    T("Disconnect", Type.body, P.accent)
                }
            }
        }
        T("Shared playlists are created there with the same name and order, and filled in as Lidarr's albums arrive.",
            Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 6.dp))
        return
    }
    var url by remember { mutableStateOf(state.suggestedPlaylistServer()) }
    var user by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    Card(padding = 0.dp) {
        Column {
            Field("Navidrome address", url, { url = it }, mono = true)
            Divider()
            Field("Username", user, { user = it })
            Divider()
            Field("Password", pw, { pw = it }, secret = true)
        }
    }
    T("Lidarr has no playlists. Add the music server that plays Lidarr's folder (Navidrome, or any Subsonic server: Gonic, Airsonic, Ampache…) " +
        "and shared playlists are rebuilt there, in order, as the albums arrive. Optional; the password stays encrypted on this phone.",
        Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 6.dp, bottom = 10.dp))
    if (err != null) T(err!!, Type.small, P.accent, Modifier.padding(bottom = 10.dp))
    PillButton(if (busy) "Checking…" else "Connect", {
        busy = true; err = null
        scope.launch { err = state.connectPlaylistServer(url, user, pw); busy = false; if (err == null) pw = "" }
    }, enabled = !busy && url.length > 8 && user.isNotBlank() && pw.isNotBlank(), filled = false)
}

@Composable
private fun ChoiceRow(name: String, hint: String?, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton, onClick = onClick)
        .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp).clip(CircleShape).border(2.dp, if (selected) P.fg else P.line, CircleShape),
            contentAlignment = Alignment.Center) { if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(P.accent)) }
        Spacer(Modifier.width(12.dp))
        T(name, Type.body, modifier = Modifier.weight(1f), maxLines = 1)
        if (hint != null) T(hint, Type.small.copy(fontSize = 12.sp), P.muted)
    }
}

/** Row of download sources. Unavailable ones (account not connected) are dimmed. */
@Composable
fun SourcePicker(state: AppState, selected: String, onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        T("From", Type.small, P.muted, Modifier.padding(end = 2.dp))
        Source.ALL.forEach { id ->
            val on = id == selected
            val ok = state.available(id)
            Row(
                Modifier.height(36.dp).clip(CircleShape)
                    .background(if (on) P.fg else P.surface)
                    .border(1.dp, if (on) P.fg else P.line, CircleShape)
                    .clickable(role = Role.Button) { onPick(id) }
                    .padding(horizontal = 14.dp)
                    .semantics { contentDescription = "Download from ${Source.name(id)}" + if (ok) "" else ", not connected" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (on) { Dot(P.accent, 6.dp); Spacer(Modifier.width(8.dp)) }
                T(Source.name(id) + if (ok) "" else " +", Type.small.copy(fontSize = 13.sp),
                    when { on -> P.bg; ok -> P.fg; else -> P.muted })
            }
        }
    }
    val info = state.sources.firstOrNull { it.id == selected }
    if (info != null) T(info.quality, Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 6.dp))
}

@Composable
fun SourcesSection(state: AppState) {
    val s by state.prefs.settings.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { state.refreshSources() }
    fun connected(id: String) = state.sources.firstOrNull { it.id == id }?.available == true
    fun shared(id: String) = state.sources.firstOrNull { it.id == id }?.shared == true

    SectionLabel("Download from")
    SourcePicker(state, state.defaultSource) { id ->
        if (state.available(id)) state.setDefaultSource(id)
        else state.sourceMessage = "Connect ${Source.name(id)} below first"
    }
    T(if (s.source.isBlank()) "Server default (set at install). Used for shares and on Home; tap another to change it. Everything is matched by title and artist, whatever app the link comes from."
      else "Used for shares and as the default on Home. Everything is matched by title and artist, whatever app the link comes from.",
        Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 6.dp, bottom = if (s.source.isBlank()) 10.dp else 2.dp))
    if (s.source.isNotBlank() && s.source != state.serverDefault) {
        T("Use the server default (${Source.name(state.serverDefault)})", Type.small, P.accent,
            Modifier.clickable(role = Role.Button) { state.setDefaultSource("") }.padding(vertical = 8.dp))
    }

    Card(padding = 0.dp) {
        Column {
            SourceRow("Deezer", when {
                    shared("deezer") -> "Server account (set up by the admin)"
                    connected("deezer") -> "Connected with your ARL"
                    else -> "No ARL: sign out and add one to use Deezer" }, connected("deezer"))
            Divider()
            // Qobuz: email + password, checked by the server
            var email by remember(s.qobuzEmail) { mutableStateOf(s.qobuzEmail) }
            var pw by remember { mutableStateOf("") }
            if (shared("qobuz")) {
                SourceRow("Qobuz", "Server account (set up by the admin)", true)
            } else if (connected("qobuz")) {
                SourceRow("Qobuz", "Connected as ${s.qobuzEmail}", true, "Disconnect") { scope.launch { state.disconnectQobuz() } }
            } else {
                Column(Modifier.padding(16.dp)) {
                    T("Qobuz", Type.body)
                    T("Hi-res FLAC. Needs a paid Studio or Sublime plan.", Type.small.copy(fontSize = 12.sp), P.muted)
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, P.line, RoundedCornerShape(16.dp))) {
                        Field("Qobuz email", email, { email = it })
                        Divider()
                        Field("Qobuz password", pw, { pw = it }, secret = true)
                    }
                    Spacer(Modifier.height(10.dp))
                    PillButton(if (state.sourceBusy == "qobuz") "Checking…" else "Connect Qobuz",
                        { scope.launch { state.connectQobuz(email, pw); pw = "" } },
                        enabled = email.isNotBlank() && pw.isNotBlank() && state.sourceBusy == null, height = 46.dp)
                }
            }
            Divider()
            if (shared("tidal")) {
                SourceRow("Tidal", "Server account (set up by the admin)", true)
            } else if (connected("tidal")) {
                SourceRow("Tidal", "Connected", true, "Disconnect") { scope.launch { state.disconnectTidal() } }
            } else {
                Column(Modifier.padding(16.dp)) {
                    T("Tidal", Type.body)
                    T("FLAC, up to 24-bit with HiFi Plus. Needs a paid plan; you log in on tidal.com.",
                        Type.small.copy(fontSize = 12.sp), P.muted)
                    Spacer(Modifier.height(10.dp))
                    PillButton(if (state.sourceBusy == "tidal") "Waiting for Tidal…" else "Connect Tidal",
                        { scope.launch { state.connectTidal() } }, enabled = state.sourceBusy == null, height = 46.dp)
                }
            }
            Divider()
            SourceRow("YouTube", "Free, no account. Lossy (~160 kbps), saved as MP3.", true)
            Divider()
            SourceRow("SoundCloud", "Free, no account. Lossy 128 kbps, saved as MP3; label tracks are often blocked (DRM) or 30 s previews.", true)
        }
    }
    state.sourceMessage?.let { T(it, Type.small, P.accent, Modifier.padding(top = 8.dp)) }

    SectionLabel("Format")
    Segmented(listOf("flac" to "FLAC only", "flac+mp3" to "FLAC + MP3", "mp3" to "MP3 only"), s.format) { v ->
        state.prefs.update { it.copy(format = v) }
    }
    T(when (s.format) {
        "flac" -> "Lossless only. A song that only comes as MP3 is skipped (YouTube and SoundCloud are never used)."
        "mp3" -> "MP3 320 kbps from every source: smaller files."
        else -> "FLAC when the source has it, else MP3 (YouTube, SoundCloud and free Deezer)."
    }, Type.small.copy(fontSize = 12.sp), P.muted, Modifier.padding(top = 6.dp, bottom = 10.dp))
    Card(padding = 0.dp) {
        Toggle("Try other sources", "A song not found on ${Source.name(state.defaultSource)} is looked for on your other sources, " +
            "then YouTube and SoundCloud${if (s.format == "flac") " (not with FLAC only)" else ""}", s.fallback) { v ->
            state.prefs.update { it.copy(fallback = v) }
        }
    }
}

@Composable
private fun SourceRow(name: String, hint: String, ok: Boolean, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(if (ok) P.fg else P.line, 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            T(name, Type.body)
            T(hint, Type.small.copy(fontSize = 12.sp), P.muted)
        }
        if (action != null) T(action, Type.small, P.accent, Modifier.clickable(role = Role.Button, onClick = onAction).padding(8.dp))
    }
}
