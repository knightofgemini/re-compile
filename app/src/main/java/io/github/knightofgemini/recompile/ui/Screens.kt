package io.github.knightofgemini.recompile.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.knightofgemini.recompile.BuildConfig
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.engine.Cards
import io.github.knightofgemini.recompile.data.Importers

const val TOTAL_IMAGES = 363

@Composable
fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(K.bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("←", Modifier.width(48.dp), onClick = onBack)
            Text(title, color = K.ink, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        }
        content()
    }
}

@Composable
fun Section(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(K.bg2).border(1.dp, K.line, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun Menu(hasGame: Boolean, onResume: () -> Unit, onAi: () -> Unit, onOnline: () -> Unit, onTexts: () -> Unit, onRules: () -> Unit, updateStatus: String?, onCheckUpdates: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(K.bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text("COMPILE", color = K.me, fontFamily = K.disp, fontWeight = FontWeight.Bold, fontSize = 48.sp)
        Text("Main 1 · two rogue AIs, three protocols each", color = K.dim, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        val w = Modifier.widthIn(max = 320.dp).fillMaxWidth()
        if (hasGame) Btn("Resume game", w, onClick = onResume)
        Btn("Play vs AI", w, primary = true, onClick = onAi)
        Btn("Play online", w, onClick = onOnline)
        Btn("Card texts & images", w, onClick = onTexts)
        Btn("How to play", w, onClick = onRules)
        Column(w, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Screen", color = K.dim, fontSize = 13.sp)
            Seg(listOf("auto" to "Auto", "portrait" to "Portrait", "landscape" to "Landscape"), Store.orientation) { Store.saveOrientation(it) }
        }
        Text(
            (if (Store.hasScans) "Card scans in use. " else "") + (if (Store.originals != null) "Original card texts loaded." else "Using built-in placeholder texts."),
            color = K.dim, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
        Text(if (BuildConfig.APP_BUILD > 0) "Build ${BuildConfig.APP_BUILD}" else "Test build", color = K.dim, fontSize = 12.sp)
        Btn("Check for updates", w, onClick = onCheckUpdates)
        updateStatus?.let { Text(it, color = K.dim, fontSize = 12.sp, textAlign = TextAlign.Center) }
    }
}

// ---------- draft ----------
class DraftState(val first: Int, val me: Int) {
    val order = listOf(first, 1 - first, 1 - first, first, first, 1 - first)
    var step by mutableIntStateOf(0)
    val picks = listOf(mutableStateListOf<String>(), mutableStateListOf<String>())
    val done get() = step >= 6
    val turn get() = order.getOrElse(step) { -1 }
    fun pick(p: Int, name: String) { if (!done && turn == p && name !in picks[0] && name !in picks[1]) { picks[p].add(name); step++ } }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Start draft", Modifier.weight(1f), primary = true) { onStart(false) }
                Btn("Random protocols", Modifier.weight(1f)) { onStart(true) }
            }
        }
    }
}

@Composable
fun DraftBoard(d: DraftState, title: String, oppName: String, onBack: () -> Unit, onPick: (String) -> Unit) {
    Page(title, onBack) {
        Text(if (d.turn == d.me) "Your pick" else "$oppName is picking…", color = if (d.turn == d.me) K.me else K.op, fontFamily = K.disp, fontSize = 20.sp)
        Chips("You", d.picks[d.me])
        Chips(oppName, d.picks[1 - d.me])
        val taken = d.picks[0] + d.picks[1]
        for (row in Cards.protocols.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in row) {
                val ok = n !in taken && d.turn == d.me
                val scan = Store.protocolScan(n)
                val mine = n in d.picks[d.me]
                val theirs = n in d.picks[1 - d.me]
                val ring = if (mine) K.me else if (theirs) K.op else K.line
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(K.bg3).border(if (mine || theirs) 2.dp else 1.dp, ring, RoundedCornerShape(10.dp))
                        .alpha(if (n in taken) 0.35f else 1f).clickable(enabled = ok) { onPick(n) },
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

@Composable
private fun Chips(who: String, list: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$who:", color = K.dim, fontSize = 12.sp)
        list.forEach { Text(it, Modifier.clip(RoundedCornerShape(99.dp)).border(1.dp, K.pc(it), RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 3.dp), color = K.ink, fontSize = 13.sp) }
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
                    code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) },
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.bg3).border(1.dp, K.line, RoundedCornerShape(10.dp)).padding(14.dp),
                    textStyle = TextStyle(color = K.ink, fontSize = 22.sp, fontFamily = K.disp, letterSpacing = 4.sp), singleLine = true, cursorBrush = SolidColor(K.me),
                    decorationBox = { inner -> if (code.isEmpty()) Text("CODE", color = K.dim, fontSize = 22.sp, fontFamily = K.disp); inner() },
                )
                Btn("Join", Modifier.fillMaxWidth(), enabled = code.length >= 4) { onJoin(code) }
            }
            Text("Moves travel through a free public server (broker.emqx.io). Anyone who knows the room code could read them; nothing personal is sent.", color = K.dim, fontSize = 12.sp)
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
        RH("On this screen"); RP("Tap any card to zoom in (press and hold while choosing a target). To play, pick face up or face down, then drag a card from your hand onto a highlighted line, or tap the card and then the line.")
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
    }
}

@Composable
fun UpdateDialog(latest: Int, current: Int, onLater: () -> Unit, onInstall: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(onClick = onLater).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp)).background(K.bg2).border(1.dp, K.line, RoundedCornerShape(16.dp)).clickable(enabled = false) {}.padding(20.dp),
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
