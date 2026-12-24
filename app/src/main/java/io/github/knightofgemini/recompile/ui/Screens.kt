package io.github.knightofgemini.recompile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.knightofgemini.recompile.BuildConfig
import io.github.knightofgemini.recompile.R
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.engine.Cards
import io.github.knightofgemini.recompile.engine.C
import io.github.knightofgemini.recompile.engine.Level
import io.github.knightofgemini.recompile.data.Importers

const val TOTAL_IMAGES = 363

@Composable
fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().prismBackdrop().systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 900.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("←", Modifier.width(48.dp), onClick = onBack)
                Text(title, color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            }
            content()
        }
    }
}

// The two rows of card styles for the table, for phones or for tablets
@Composable
fun CardStyleSeg(tablet: Boolean) {
    val v = if (tablet) Store.tabletStyle else Store.phoneStyle
    val save: (String) -> Unit = { if (tablet) Store.saveTabletStyle(it) else Store.savePhoneStyle(it) }
    Seg(listOf("full" to "Full", "strip" to "Strip", "adaptive" to "Fit"), v, save)
    Seg(listOf("native" to "Text", "line" to "Line", "tile" to "Tile"), v, save)
}

// All the app's options in one place (from the main menu, or from the game menu)
@Composable
fun Settings(onBack: () -> Unit, updateStatus: String?, onCheckUpdates: () -> Unit) {
    Page("Settings", onBack) {
        Section {
            Text("Screen", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(listOf("auto" to "Auto", "portrait" to "Portrait", "landscape" to "Landscape"), Store.orientation) { Store.saveOrientation(it) }
            Text("Table", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(listOf("3d" to "3D", "flat" to "Flat"), if (Store.view3d) "3d" else "flat") { Store.saveView3d(it == "3d") }
            Text("Vibration", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(listOf("on" to "On", "off" to "Off"), if (Store.haptics) "on" else "off") { Store.saveHaptics(it == "on") }
            Text("Sounds", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(listOf("on" to "On", "off" to "Off"), if (Store.sound) "on" else "off") { Store.saveSound(it == "on") }
        }
        Section {
            Text("Cards on the table", color = K.ink, fontWeight = FontWeight.Bold)
            if (Store.hasScans) {
                Text("Phone", color = K.dim, fontSize = 13.sp)
                CardStyleSeg(false)
                Text("Tablet", color = K.dim, fontSize = 13.sp)
                CardStyleSeg(true)
            } else Text("Styles are available once the card images are downloaded (Card texts & images).", color = K.dim, fontSize = 13.sp)
        }
        Section {
            Text("Effects", color = K.ink, fontWeight = FontWeight.Bold)
            Text("Card played / effect popup", color = K.dim, fontSize = 13.sp)
            Seg(listOf("banner" to "Banner", "bubble" to "Bubble", "off" to "Off"), Store.popupStyle) { Store.savePopupStyle(it) }
            Text("Effect chains (bar, step numbers, arrows)", color = K.dim, fontSize = 13.sp)
            Seg(listOf("on" to "Show", "off" to "Hide"), if (Store.chainTrail) "on" else "off") { Store.saveChainTrail(it == "on") }
            Text("Opponent's turn recap", color = K.dim, fontSize = 13.sp)
            Seg(listOf("on" to "Show", "off" to "Hide"), if (Store.turnRecap) "on" else "off") { Store.saveTurnRecap(it == "on") }
            Text("Effect speed", color = K.dim, fontSize = 13.sp)
            Seg(listOf("slow" to "Slow", "normal" to "Normal", "fast" to "Fast"), Store.fxSpeed) { Store.saveFxSpeed(it) }
        }
        Section {
            Text("Updates", color = K.ink, fontWeight = FontWeight.Bold)
            Text(if (BuildConfig.APP_BUILD > 0) "Build ${BuildConfig.APP_BUILD}" else "Test build", color = K.dim, fontSize = 13.sp)
            updateStatus?.let { Text(it, color = K.dim, fontSize = 13.sp) }
            Btn("Check for updates", Modifier.fillMaxWidth(), onClick = onCheckUpdates)
        }
    }
}

@Composable
fun Section(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(K.panelShape).spectralPanel().border(1.dp, K.line, K.panelShape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun Menu(hasGame: Boolean, onResume: () -> Unit, onAi: () -> Unit, onOnline: () -> Unit, onTexts: () -> Unit, onRules: () -> Unit, updateStatus: String?, onSettings: () -> Unit,
         hasDraft: Boolean = false, onResumeDraft: () -> Unit = {}, notice: String? = null, hasOnline: Boolean = false, onResumeOnline: () -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxSize().prismBackdrop().systemBarsPadding()) {
        val wide = maxWidth > maxHeight && maxWidth >= 600.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (wide) {
                Row(Modifier.fillMaxWidth().widthIn(max = 1080.dp), horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    MenuHero(Modifier.weight(1f).heightIn(min = 260.dp).aspectRatio(1.15f))
                    MenuActions(hasGame, onResume, hasDraft, onResumeDraft, hasOnline, onResumeOnline, notice, onAi, onOnline, onTexts, onRules, updateStatus, onSettings, Modifier.weight(1f))
                }
            } else {
                MenuHero(Modifier.widthIn(max = 460.dp).fillMaxWidth().aspectRatio(1.38f))
                MenuActions(hasGame, onResume, hasDraft, onResumeDraft, hasOnline, onResumeOnline, notice, onAi, onOnline, onTexts, onRules, updateStatus, onSettings, Modifier.widthIn(max = 460.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MenuHero(modifier: Modifier) {
    Box(modifier.clip(K.panelShape).background(K.bg3).border(1.dp, K.violet.copy(alpha = .55f), K.panelShape)) {
        Image(painterResource(R.drawable.prism_hero), contentDescription = null, modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            K.bg.copy(alpha = .06f), K.bg.copy(alpha = .12f), K.bg.copy(alpha = .94f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("re:compile", color = K.ink, fontWeight = FontWeight.Black, fontSize = 38.sp, letterSpacing = (-1.9).sp, maxLines = 1)
            Box(Modifier.width(75.dp).height(3.dp).background(Brush.horizontalGradient(listOf(K.me, K.violet, K.coral))))
            Text("Main 1", color = K.pearl, fontFamily = K.disp, fontSize = 13.sp, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun MenuActions(hasGame: Boolean, onResume: () -> Unit, hasDraft: Boolean, onResumeDraft: () -> Unit, hasOnline: Boolean, onResumeOnline: () -> Unit, notice: String?, onAi: () -> Unit, onOnline: () -> Unit, onTexts: () -> Unit, onRules: () -> Unit, updateStatus: String?, onSettings: () -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        notice?.let { Text(it, color = K.op, fontSize = 13.sp, modifier = Modifier.fillMaxWidth()) }
        if (hasGame) Btn("Resume game", Modifier.fillMaxWidth(), primary = true, onClick = onResume)
        if (hasOnline) Btn("Rejoin online game", Modifier.fillMaxWidth(), primary = !hasGame, onClick = onResumeOnline)
        if (hasDraft) Btn("Resume draft", Modifier.fillMaxWidth(), primary = !hasGame, onClick = onResumeDraft)
        ModeTile("Play vs AI", "Solo game", K.me, onAi)
        ModeTile("Play online", "Create or join a room", K.violet, onOnline)
        Btn("Card texts & images", Modifier.fillMaxWidth(), onClick = onTexts)
        Btn("How to play", Modifier.fillMaxWidth(), onClick = onRules)
        Btn("Settings", Modifier.fillMaxWidth(), onClick = onSettings)
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                (if (Store.hasScans) "Card scans in use. " else "") + (if (Store.originals != null) "Original card texts loaded." else "Using built-in placeholder texts."),
                color = K.dim, fontSize = 12.sp,
            )
            Text((if (BuildConfig.APP_BUILD > 0) "Build ${BuildConfig.APP_BUILD}" else "Test build") + (updateStatus?.let { " · $it" } ?: ""), color = K.dim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ModeTile(title: String, subtitle: String, accent: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 75.dp).clip(K.panelShape).spectralPanel(accent, .20f)
        .border(1.dp, accent.copy(alpha = .50f), K.panelShape).clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(4.dp).height(38.dp).background(Brush.verticalGradient(listOf(accent, accent.copy(alpha = .10f)))))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = K.ink, fontWeight = FontWeight.Bold, fontSize = 21.sp)
            Text(subtitle, color = K.dim, fontSize = 12.sp)
        }
        Text("→", color = accent, fontSize = 27.sp)
    }
}

// ---------- draft ----------
// Draft as in the Main 3 rulesheet (1-2-2-1): whoever takes 2 protocols places them in the order of their choice.
class DraftState(val first: Int, val me: Int) {
    val order = listOf(first, 1 - first, 1 - first, first, first, 1 - first)
    var step by mutableIntStateOf(0)
    val picks = listOf(mutableStateListOf<String>(), mutableStateListOf<String>())
    var placing by mutableStateOf<Int?>(null) // player who is choosing the order of the 2 protocols just taken
    val done get() = step >= 6 && placing == null
    val turn get() = if (placing != null) -1 else order.getOrElse(step) { -1 }
    // every pick and placement, in order, so a draft against the AI can be saved and rebuilt
    val actions = ArrayList<String>()
    var onChange: (() -> Unit)? = null
    fun pick(p: Int, name: String) {
        if (step >= 6 || turn != p || name !in Cards.protocols || name in picks[0] || name in picks[1]) return
        picks[p].add(name); step++
        if (step == 3 || step == 5) placing = p // second protocol of a pair
        actions.add("p:$p:$name"); onChange?.invoke()
    }
    fun pair(p: Int) = picks[p].takeLast(2)
    fun place(p: Int, swap: Boolean) {
        if (placing != p) return
        if (swap) { val n = picks[p].size; val x = picks[p][n - 1]; picks[p][n - 1] = picks[p][n - 2]; picks[p][n - 2] = x }
        placing = null
        actions.add("o:$p:${if (swap) 1 else 0}"); onChange?.invoke()
    }
    fun encode() = "recompile-draft-1\n$first\n$me\n" + actions.joinToString(";")

    companion object {
        fun decode(text: String?): DraftState? = try {
            val f = text!!.split("\n")
            require(f.size == 4 && f[0] == "recompile-draft-1")
            val d = DraftState(f[1].toInt(), f[2].toInt())
            for (a in f[3].split(";").filter { it.isNotEmpty() }) {
                val (k, p, v) = a.split(":")
                val n = d.actions.size
                if (k == "p") d.pick(p.toInt(), v) else d.place(p.toInt(), v == "1")
                require(d.actions.size == n + 1) // every saved action must still be legal
            }
            d
        } catch (_: Exception) { null }
    }
    fun free() = Cards.protocols.filter { it !in picks[0] && it !in picks[1] }
}

@Composable
fun DraftSetup(onBack: () -> Unit, onStart: (random: Boolean) -> Unit) {
    Page("Draft", onBack) {
        Section {
            Text("Who drafts first? (and plays first)", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(listOf("0" to "Me", "1" to "Opponent", "r" to "Random"), Store.firstPref) { Store.saveFirst(it) }
            Text("Control phase", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(listOf("1" to "On", "0" to "Off"), if (Store.control) "1" else "0") { Store.saveControl(it == "1") }
            Text("AI level", color = K.ink, fontWeight = FontWeight.Bold)
            Seg(Level.entries.map { it.key to it.label }, Store.aiLevel) { Store.saveAiLevel(it) }
            Text(when (Level.of(Store.aiLevel)) {
                Level.EASY -> "Often misses the best move. Drafts at random."
                Level.NORMAL -> "Looks ahead to your next turn. Drafts the protocols that win most often."
                Level.HARD -> "Looks ahead to your next turn and to your best answer. Always drafts the strongest protocol left."
            } + " The AI never sees your hand, your deck or your face-down cards.", color = K.dim, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Start draft", Modifier.weight(1f), primary = true) { onStart(false) }
                Btn("Random protocols", Modifier.weight(1f)) { onStart(true) }
            }
        }
    }
}

@Composable
fun DraftBoard(d: DraftState, title: String, oppName: String, onBack: () -> Unit, onPlace: (Boolean) -> Unit = {}, onPick: (String) -> Unit) {
    // a tap on a protocol opens its 6 cards; the pick is made from there (Pick button), so a stray tap picks nothing
    var open by remember { mutableStateOf<String?>(null) }
    open?.let { n ->
        val taken = n in d.picks[0] || n in d.picks[1]
        ProtocolSheet(n, canPick = !taken && d.turn == d.me,
            note = when { n in d.picks[d.me] -> "You took this protocol."; taken -> "$oppName took this protocol."; d.turn != d.me -> "Not your pick yet."; else -> null },
            onPick = { open = null; onPick(n) }, onClose = { open = null })
    }
    // the opponent's pick can come while a sheet is open: its Pick button then turns off by itself
    Page(title, onBack) {
        val placingMe = d.placing == d.me
        Text(
            when { placingMe -> "Place your two new protocols"; d.placing != null -> "$oppName is placing protocols…"; d.turn == d.me -> "Your pick"; else -> "$oppName is picking…" },
            color = if (placingMe || d.turn == d.me) K.me else K.op, fontFamily = K.disp, fontSize = 20.sp,
        )
        if (placingMe) {
            val (a, b) = d.pair(d.me).let { it[0] to it[1] }
            val before = d.picks[d.me].dropLast(2)
            Text("Left to right on your side:", color = K.dim, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn((before + listOf(a, b)).joinToString(" · "), Modifier.weight(1f), primary = true) { onPlace(false) }
                Btn((before + listOf(b, a)).joinToString(" · "), Modifier.weight(1f)) { onPlace(true) }
            }
        }
        Chips("You", d.picks[d.me])
        Chips(oppName, d.picks[1 - d.me])
        val taken = d.picks[0] + d.picks[1]
        val cols = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 900) 4 else 3
        for (row in Cards.protocols.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in row) {
                val scan = Store.protocolScan(n)
                val mine = n in d.picks[d.me]
                val theirs = n in d.picks[1 - d.me]
                val ring = if (mine) K.me else if (theirs) K.op else K.pc(n).copy(alpha = .4f)
                Box(
                    Modifier.weight(1f).clip(K.shape).spectralPanel(K.pc(n), .20f).border(if (mine || theirs) 2.dp else 1.dp, ring, K.shape)
                        .alpha(if (n in taken) 0.35f else 1f).clickable { open = n },
                ) {
                    if (scan != null) {
                        androidx.compose.foundation.Image(scan, n, Modifier.fillMaxWidth().aspectRatio(scan.width.toFloat() / scan.height),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        if (mine || theirs) Text(if (mine) "YOU" else "OPP", Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(ring).padding(horizontal = 5.dp, vertical = 1.dp),
                            color = K.dark, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    } else Row {
                        Box(Modifier.width(4.dp).heightIn(min = 64.dp).background(K.pc(n)))
                        Column(Modifier.padding(8.dp)) {
                            Text(n, color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(K.tags[n] ?: "", color = K.dim, fontSize = 11.sp, lineHeight = 13.sp)
                        }
                    }
                }
            }
        }
        if (Store.cardScanCount > 0 && Cards.protocols.any { Store.protocolScan(it) == null })
            Text("Download the card images again in Card texts & images to see the protocol cards here.", color = K.dim, fontSize = 12.sp)
    }
}

// The 6 cards of a protocol (scans if downloaded, otherwise the app's texts), with Pick and Back.
@Composable
fun ProtocolSheet(name: String, canPick: Boolean, note: String?, onPick: () -> Unit, onClose: () -> Unit) {
    var zoom by remember { mutableStateOf<String?>(null) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (zoom != null) zoom = null else onClose() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(K.bg.copy(alpha = .97f))) {
            val cols = if (maxWidth >= 640.dp) 6 else 3
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 1100.dp).align(Alignment.TopCenter),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(6.dp, 30.dp).background(K.pc(name)))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Text(K.tags[name] ?: "", color = K.dim, fontSize = 12.sp)
                    }
                }
                Text("Tap a card to read it whole.", color = K.dim, fontSize = 12.sp)
                val ids = Cards.list.filter { it.protocol == name }.sortedBy { it.value }.map { it.id }
                for (row in ids.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (id in row) Box(Modifier.weight(1f).aspectRatio(750f / 1050f).clip(RoundedCornerShape(8.dp)).border(1.dp, K.pc(name).copy(alpha = .5f), RoundedCornerShape(8.dp))
                        .clickable { zoom = id }) { HandFace(C(0, id, 0, true)) }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
                note?.let { Text(it, color = K.dim, fontSize = 13.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Back", Modifier.weight(1f), onClick = onClose)
                    Btn("Pick $name", Modifier.weight(1f), primary = true, enabled = canPick, onClick = onPick)
                }
            }
            zoom?.let { id ->
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .75f)).clickable { zoom = null }.padding(16.dp), contentAlignment = Alignment.Center) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { ZoomCard(id, inHand = true, up = true, covered = false, foot = "Tap to close") }
                }
            }
        }
    }
}

@Composable
private fun Chips(who: String, list: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$who:", color = K.dim, fontSize = 12.sp)
        list.forEach { Text(it, Modifier.clip(K.shape).spectralPanel(K.pc(it), .14f).border(1.dp, K.pc(it), K.shape).padding(horizontal = 10.dp, vertical = 3.dp), color = K.ink, fontSize = 13.sp) }
    }
}

// ---------- online lobby ----------
@Composable
fun OnlineLobby(status: String?, room: String?, connected: Boolean, onBack: () -> Unit, onCreate: () -> Unit, onJoin: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    Page("Play online", onBack) {
        if (room == null) {
            Section {
                Text("Create a room", color = K.ink, fontWeight = FontWeight.Bold)
                Text("You get a code to send to your opponent. The draft settings (who goes first, Control phase) are yours.", color = K.dim)
                Btn("Create room", Modifier.fillMaxWidth(), primary = true, onClick = onCreate)
            }
            Section {
                Text("Join a room", color = K.ink, fontWeight = FontWeight.Bold)
                BasicTextField(
                    code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(io.github.knightofgemini.recompile.net.Online.CODE_LENGTH) },
                    Modifier.fillMaxWidth().clip(K.shape).background(K.bg3).border(1.dp, K.line, K.shape).padding(14.dp),
                    textStyle = TextStyle(color = K.ink, fontSize = 22.sp, fontFamily = K.disp, letterSpacing = 4.sp), singleLine = true, cursorBrush = SolidColor(K.me),
                    decorationBox = { inner -> if (code.isEmpty()) Text("CODE", color = K.dim, fontSize = 22.sp, fontFamily = K.disp); inner() },
                )
                Btn("Join", Modifier.fillMaxWidth(), enabled = code.length == io.github.knightofgemini.recompile.net.Online.CODE_LENGTH) { onJoin(code) }
            }
            Text("Moves travel through a free public server (broker.emqx.io), encrypted with the room code: only the two phones in the room can read them. Nothing personal is sent. If an app is closed during a game, Rejoin online game in the menu brings it back to the same game.", color = K.dim, fontSize = 12.sp)
        } else {
            Section {
                Text("Room code", color = K.dim)
                Text(room, color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = 6.sp)
                Text(if (connected) "Connected to the server" else "Connecting…", color = if (connected) K.me else K.dim)
                status?.let { Text(it, color = K.ink) }
            }
        }
    }
}

// ---------- rules ----------
@Composable
fun Rules(onBack: () -> Unit) {
    Page("How to play", onBack) {
        RH("Goal"); RP("Compile all three of your protocols before the opponent does.")
        RH("Setup"); RP("Players draft 3 protocols each (1-2-2-1). Your deck is the 18 cards of your protocols. Each protocol sits in one of the three lines, facing the opponent's.")
        RH("Your turn")
        RP("Start – your Start effects happen.\nControl – if you lead in 2 or more lines, you take the Control token.\nCompile – if a line has 10+ of your points and more than the opponent's, you must compile it. That is your whole action.\nAction – play 1 card, or refresh (draw up to 5).\nCache – discard down to 5 cards.\nEnd – your End effects happen.")
        RH("Playing cards"); RP("Face-up: only in a line whose protocol (yours or the opponent's) matches the card. Its middle text happens at once. Face-down: any line, worth 2, no text.")
        RH("Covered cards"); RP("A new card covers the last one in that stack. Top text works while face-up, even covered. Bottom text only works while uncovered. Effects only touch uncovered cards unless they say otherwise.")
        RH("Reading a card")
        Text("T · Top – always on while the card is face-up, even when covered.", color = K.zt)
        Text("M · Middle – happens once, when the card is played face-up, flipped face-up or uncovered.", color = K.zm)
        Text("B · Bottom – on only while the card is face-up and uncovered.", color = K.zb)
        RP("Dimmed or struck-through zones are currently off. A glowing card is the one whose effect is happening, and its zone lights up.")
        RH("Optional: no Control"); RP("Before the draft you can switch the Control phase off: nobody takes the Control token and protocols are never rearranged by it.")
        RH("Compiling"); RP("All cards in that line (both sides) are deleted and your protocol flips to Compiled. Compiling it again draws the top card of the opponent's deck. With Control, you may rearrange protocols when you compile or refresh.")
        RH("On this screen"); RP("Tap any card to zoom in (press and hold while choosing a target). To play, drag a card from your hand onto a lit line: the upper half plays it face-up, the lower half face-down. Or tap the card, pick face up or face down, then tap the line. While you choose, the line totals show what the move would make them (6→11). If a move isn't allowed, the panel says why. To delete, flip or return a card, tap it, then Confirm.")
    }
}

@Composable
private fun RH(t: String) = Text(t, color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 17.sp)

@Composable
private fun RP(t: String) = Text(t, color = K.ink)

@Composable
fun Bar(progress: Float?) {
    if (progress == null) return
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)).background(K.bg3)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(K.me))
    }
}

@Composable
fun TextsAndImages(
    onBack: () -> Unit, imgMsg: Pair<String, Boolean>?, txtMsg: Pair<String, Boolean>?, progress: Float?,
    onImgDownload: () -> Unit, onImgDownloadAll: () -> Unit, onImgFile: () -> Unit, onImgClear: () -> Unit, onTxtDownload: () -> Unit, onTxtFile: () -> Unit, onTxtClear: () -> Unit,
    codexMsg: Pair<String, Boolean>? = null, onCodexFile: () -> Unit = {}, onCodexClear: () -> Unit = {},
) {
    Page("Card texts & images", onBack) {
        Text("Card images", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Section {
            val v = Store.scanVersion
            val main1 = Importers.main1Ids()
            val m1 = main1.count { Store.have[it] == true }
            Text(if (Store.hasScans) "Main 1 images on this phone: $m1 of ${main1.size} (cards, both sides of the protocols, card back, Control).\nAll images (every set): ${Store.totalImages} of $TOTAL_IMAGES."
                else "Cards are drawn by the app. Download the scans of the real cards below.", color = if (Store.hasScans) K.me else K.dim)
            if (v < 0) Text("")
            Bar(progress)
        }
        Section {
            Text("Download card images", color = K.ink, fontWeight = FontWeight.Bold)
            Text("Scans from the Tabletop Simulator mod, kept on this phone. Images already downloaded are skipped, so you can stop and continue later.", color = K.dim)
            Btn("Main 1 (about 90 MB)", Modifier.fillMaxWidth(), primary = true, enabled = progress == null, onClick = onImgDownload)
            Btn("All sets: Main 1-3, Aux 1-3 (about 350 MB)", Modifier.fillMaxWidth(), enabled = progress == null, onClick = onImgDownloadAll)
            Text("Better on Wi-Fi. The other sets are not playable yet: their images are ready for when they are added.", color = K.dim, fontSize = 12.sp)
        }
        Section {
            Text("Load a Tabletop Simulator mod", color = K.ink, fontWeight = FontWeight.Bold)
            Text("Choose the mod's .json file (Documents › My Games › Tabletop Simulator › Mods › Workshop). The app reads where the card images are and downloads them.", color = K.dim)
            Btn("Choose mod file", Modifier.fillMaxWidth(), enabled = progress == null, onClick = onImgFile)
        }
        Btn("Remove card images", Modifier.fillMaxWidth(), onClick = onImgClear)
        imgMsg?.let { Text(it.first, color = if (it.second) K.me else K.op) }
        Text("Card texts", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Section {
            Text(if (Store.originals != null) "Original texts are in use for all 72 cards." else "Cards currently show built-in placeholder texts. Import the originals with one of the options below.",
                color = if (Store.originals != null) K.me else K.dim)
        }
        Section {
            Text("Download from the online database", color = K.ink, fontWeight = FontWeight.Bold)
            Text("Gets the card list from the Compile Card Database (ryanascherr.github.io/compile) and stores it on this phone.", color = K.dim)
            Btn("Download texts", Modifier.fillMaxWidth(), primary = true, onClick = onTxtDownload)
        }
        Section {
            Text("Load a file", color = K.ink, fontWeight = FontWeight.Bold)
            Text("Choose the database's script.js, or a JSON list of cards with protocol, value, top, middle and bottom.", color = K.dim)
            Btn("Choose file", Modifier.fillMaxWidth(), onClick = onTxtFile)
        }
        Btn("Remove imported texts", Modifier.fillMaxWidth(), onClick = onTxtClear)
        txtMsg?.let { Text(it.first, color = if (it.second) K.me else K.op) }
        Text("Official errata", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Section {
            val n = Store.officialErrata?.size ?: 0
            Text(if (n > 0) "Official errata in use for $n cards (Compile Codex${Store.codexRevision?.let { ", revision $it" } ?: ""})."
                else "Errata are shown in the app's own words. Load the Compile Codex to use the official text.", color = if (n > 0) K.me else K.dim)
            Text("Choose the Compile Codex PDF: the app reads the errata from it and shows them on the cards and in the texts.", color = K.dim)
            Btn("Choose Codex PDF", Modifier.fillMaxWidth(), primary = n == 0, onClick = onCodexFile)
            if (n > 0) Btn("Remove official errata", Modifier.fillMaxWidth(), onClick = onCodexClear)
        }
        codexMsg?.let { Text(it.first, color = if (it.second) K.me else K.op) }
    }
}

@Composable
fun UpdateDialog(latest: Int, current: Int, onLater: () -> Unit, onInstall: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = onLater).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).clip(K.panelShape).spectralPanel().border(1.dp, K.line, K.panelShape).clickable(enabled = false) {}.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("New version available", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("Build $latest is out (you have build $current). Download and install it now?", color = K.dim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Later", Modifier.weight(1f), onClick = onLater)
                Btn("Install", Modifier.weight(1f), primary = true, onClick = onInstall)
            }
        }
    }
}

