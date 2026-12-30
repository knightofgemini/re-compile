package io.github.knightofgemini.recompile

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import io.github.knightofgemini.recompile.data.Importers
import io.github.knightofgemini.recompile.data.Store
import io.github.knightofgemini.recompile.data.Updates
import io.github.knightofgemini.recompile.engine.Ai
import io.github.knightofgemini.recompile.engine.Level
import io.github.knightofgemini.recompile.engine.Cards
import io.github.knightofgemini.recompile.engine.S
import io.github.knightofgemini.recompile.game.GameController
import io.github.knightofgemini.recompile.game.SavedGame
import io.github.knightofgemini.recompile.game.SavedOnline
import io.github.knightofgemini.recompile.net.Online
import io.github.knightofgemini.recompile.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    private var screen by mutableStateOf("menu")
    private var game by mutableStateOf<GameController?>(null)
    private val motion = Motion()
    private var draft by mutableStateOf<DraftState?>(null)
    private var online: Online? = null
    private var onlineRoom by mutableStateOf<String?>(null)
    private var onlineStatus by mutableStateOf<String?>(null)
    private var onlineJob: Job? = null
    private var onlineSetup: Pair<Int, Boolean>? = null // seed, control
    private var lastFirst = 0 // who went first in the last online game (the rematch swaps it)
    private var rematchAsked = false
    // an online game left by closing the app, that the menu offers to rejoin
    private var onlineSave by mutableStateOf(false)
    private var update by mutableStateOf<Updates.Result.Available?>(null)
    private var updateStatus by mutableStateOf<String?>(null)
    private var lastCheck = 0L
    private var dismissed = 0
    private var imgMsg by mutableStateOf<Pair<String, Boolean>?>(null)
    private var txtMsg by mutableStateOf<Pair<String, Boolean>?>(null)
    private var codexMsg by mutableStateOf<Pair<String, Boolean>?>(null)
    private var progress by mutableStateOf<Float?>(null)
    private var menuNotice by mutableStateOf<String?>(null)
    private var settingsBack = "menu" // where Back from Settings goes
    // replay of the opponent's last turn: its own copy of the game and its own animations
    private var replayG by mutableStateOf<GameController?>(null)
    private val replayMotion = Motion()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Store.tablet = resources.configuration.smallestScreenWidthDp >= 600
        Sfx.init(this)
        setContent { Root() }
        // a game or draft against the AI left open (the app was closed, or Android stopped it in the background)
        if (intent?.getStringExtra("demo") == null) restoreSaved(savedInstanceState?.getString("screen"))
        // Used by the emulator check (screenshots): demo=game starts a game where the AI also plays your side.
        intent?.getStringExtra("style")?.let { Store.savePhoneStyle(it); Store.saveTabletStyle(it) }
        when (intent?.getStringExtra("demo")) {
            "game" -> { val a = Cards.protocols.shuffled(); startGame(listOf(a.take(3), a.subList(3, 6)), 0, 12345, true, 0, listOf("You", "AI"), null, auto = true) }
            // one line compiled in front of you: line 0-2, by 0 (you) or 1 (the AI), at = moment (ms) to stop the effect at
            "compile" -> compileDemo(intent!!.getIntExtra("line", 0), intent!!.getIntExtra("by", 0), intent!!.getIntExtra("at", -1), intent!!.getBooleanExtra("auto", true))
            // the bar of the first turn, by 0 (you) or 1 (the AI), at = moment (ms) to stop it at
            "turn" -> {
                val at = intent!!.getIntExtra("at", -1)
                if (at >= 0) io.github.knightofgemini.recompile.ui.TurnFx.hold = at.toFloat()
                startGame(listOf(listOf("Death", "Gravity", "Water"), listOf("Life", "Light", "Metal")), intent!!.getIntExtra("by", 0), 5, true, 0, listOf("You", "AI"), null)
            }
            "texts" -> screen = "texts"
            "rules" -> screen = "rules"
            "setup" -> screen = "setup"
            // downloads the scans, shows the draft for a while, then a demo game with the scans
            "scans" -> lifecycleScope.launch {
                try { Importers.importSheets(Importers.main1Sheets(this@MainActivity)) { progress = it } } catch (_: Exception) {}
                Store.saveFirst("0"); startAiDraft(false)
                delay(if (intent?.getStringExtra("style") != null) 1000 else 40000)
                val a = Cards.protocols.shuffled(); startGame(listOf(a.take(3), a.subList(3, 6)), 0, 777, true, 0, listOf("You", "AI"), null, auto = true)
            }
        }
    }

    private fun compileDemo(line: Int, by: Int, at: Int, auto: Boolean) {
        if (at >= 0) io.github.knightofgemini.recompile.ui.CompileFx.hold = at.toFloat()
        val s = S.newGame(5, listOf(listOf("Death", "Gravity", "Water"), listOf("Life", "Light", "Metal")), by, listOf("You", "AI"), true)
        for (p in 0..1) for (l in 0..2) {
            val mine = (s.players[p].deck + s.players[p].hand).filter { it.def.protocol == s.players[p].protocols[l].name }.sortedBy { it.def.value }
            val go = if (l == line && p == by) mine.takeLast(3) else mine.filter { it.def.value in 2..5 }.take(2)
            go.forEachIndexed { i, c -> s.players[p].deck.remove(c); s.players[p].hand.remove(c); c.up = l == line && p == by || i == 1; s.players[p].lines[l].add(c) }
        }
        val g = GameController(s, 0, null, auto)
        motion.reset(); game = g; screen = "game"
        lifecycleScope.launch { delay(4000); g.start(lifecycleScope) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", screen)
    }

    // Rebuilds the saved draft and game against the AI. If Android had stopped the app while one of them was on
    // screen, it opens again on it; otherwise the menu offers Resume.
    private fun restoreSaved(wasOn: String?) {
        onlineSave = Store.savedOnline != null
        DraftState.decode(Store.savedDraft)?.let { d ->
            if (d.me != 0) return@let
            watchDraft(d)
            draft = d
            if (wasOn == "draft") screen = "draft"
            if (d.done) finishDraft() else aiPickIfNeeded()
        } ?: Store.saveDraft(null)
        if (draft?.done == true) return
        val sg = SavedGame.decode(Store.savedGame)
        if (sg == null) { if (Store.savedGame != null) { Store.saveGame(null); menuNotice = "Your saved game couldn't be read, so it was removed." }; return }
        if (sg.rules != SavedGame.RULES) { Store.saveGame(null); menuNotice = "Your saved game was made with an older version of the rules and couldn't be resumed."; return }
        startGame(sg.protocols, sg.first, sg.seed, sg.control, sg.me, sg.names, null, saved = sg)
        if (game != null && wasOn != "game") screen = if (wasOn == "draft" && draft != null) "draft" else "menu"
    }

    private fun watchDraft(d: DraftState) { d.onChange = { if (online == null && draft === d) Store.saveDraft(d.encode()) } }

    // Like Digital Gate: look for a new build when the app opens and every time it comes back to the
    // foreground (at most every 5 minutes); "Check for updates" in the menu checks at once.
    override fun onResume() {
        super.onResume()
        if (intent?.getStringExtra("demo") != null) return // emulator screenshots
        if (System.currentTimeMillis() - lastCheck > 5 * 60_000L) checkUpdates(manual = false)
    }

    private fun checkUpdates(manual: Boolean) {
        lastCheck = System.currentTimeMillis()
        if (manual) updateStatus = "Checking…"
        lifecycleScope.launch {
            if (!manual) delay(1200)
            when (val r = Updates.check()) {
                is Updates.Result.Available -> { updateStatus = "Build ${r.latest} is available."; if (manual || r.latest != dismissed) update = r }
                is Updates.Result.UpToDate -> updateStatus = "Up to date (build ${Updates.build})."
                is Updates.Result.Failed -> updateStatus = "Couldn't check for updates: ${r.reason}"
                Updates.Result.TestBuild -> updateStatus = "Test build: no update check."
            }
        }
    }

    @Composable
    private fun Root() {
        LaunchedEffect(Store.orientation) {
            requestedOrientation = when (Store.orientation) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        val pickTts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importTts(it) } }
        val pickTexts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importTextsFile(it) } }
        val pickCodex = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importCodex(it) } }
        BackHandler(enabled = screen != "menu" || replayG != null) { leaveScreen() }
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val base = androidx.compose.ui.platform.LocalDensity.current
        val minDp = minOf(conf.screenWidthDp, conf.screenHeightDp)
        // tablets: scale the whole interface so cards, text and buttons are comfortable on a big screen
        val uiScale = if (minDp >= 600) (minDp / 700f).coerceIn(1f, 1.4f) else 1f
        SideEffect { Store.tablet = minDp >= 600 }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density * uiScale, base.fontScale),
        ) {
        Box(Modifier.fillMaxSize()) {
            when (screen) {
                "menu" -> Menu(
                    hasGame = game?.finished == false,
                    onResume = { screen = "game" },
                    hasDraft = draft != null && online == null,
                    onResumeDraft = { screen = "draft" },
                    hasOnline = onlineSave && game?.isOnline != true,
                    onResumeOnline = { resumeOnline() },
                    notice = menuNotice,
                    onAi = { screen = "setup" },
                    onOnline = { screen = "online" },
                    onTexts = { screen = "texts" },
                    onRules = { screen = "rules" },
                    updateStatus = updateStatus,
                    onSettings = { settingsBack = "menu"; screen = "settings" },
                )
                "setup" -> DraftSetup(onBack = { screen = "menu" }) { random -> startAiDraft(random) }
                "draft" -> draft?.let { d ->
                    DraftBoard(d, if (online != null) "Online draft" else "Draft", if (online != null) "Opponent" else "AI", onBack = { leaveScreen() }, onPlace = { swap -> localPlace(swap) }) { n -> localPick(n) }
                }
                "online" -> OnlineLobby(onlineStatus, onlineRoom, online?.connected == true, onBack = { leaveScreen() }, onCreate = { createRoom() }, onJoin = { joinRoom(it) })
                "texts" -> TextsAndImages(
                    onBack = { screen = "menu" }, imgMsg = imgMsg, txtMsg = txtMsg, progress = progress,
                    onImgDownload = { importDefaultScans(false) },
                    onImgDownloadAll = { importDefaultScans(true) },
                    onImgFile = { pickTts.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onImgClear = { Store.clearScans(); imgMsg = Pair("Card images removed.", true) },
                    onTxtDownload = { downloadTexts() },
                    onTxtFile = { pickTexts.launch(arrayOf("*/*")) },
                    onTxtClear = { Store.saveTexts(null); txtMsg = Pair("Imported texts removed.", true) },
                    codexMsg = codexMsg,
                    onCodexFile = { pickCodex.launch(arrayOf("application/pdf", "*/*")) },
                    onCodexClear = { Store.saveErrata(null, null); codexMsg = Pair("Official errata removed.", true) },
                )
                "rules" -> Rules { screen = "menu" }
                "settings" -> Settings(onBack = { screen = settingsBack }, updateStatus = updateStatus, onCheckUpdates = { checkUpdates(manual = true) })
                "game" -> game?.let { g ->
                    val r = replayG
                    if (r != null) GameScreen(r, replayMotion, onMenu = {}, onNewGame = {}, onCloseReplay = { closeReplay() })
                    else GameScreen(g, motion, onMenu = { screen = "menu" }, onNewGame = { newGameAfter(g) }, onSettings = { settingsBack = "game"; screen = "settings" },
                        onReplay = { startReplay(g) })
                }
            }
            update?.let { u ->
                UpdateDialog(u.latest, Updates.build, onLater = { dismissed = u.latest; update = null }) {
                    update = null
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.url)))
                }
            }
        }
        }
    }

    private fun startReplay(g: GameController) {
        val r = g.replayOfLastTurn() ?: return
        replayMotion.reset()
        replayG = r
        r.start(lifecycleScope) // replays the game up to that turn at once, then shows the turn
        replayMotion.catchUpTo(r.replayStartEv)
    }

    private fun closeReplay() { replayG?.stop(); replayG = null }

    private fun leaveScreen() {
        if (replayG != null) { closeReplay(); return }
        when (screen) {
            "draft", "online" -> { if (online == null && screen == "draft") Store.saveDraft(null); stopOnline(); draft = null; screen = "menu" }
            "settings" -> screen = settingsBack
            else -> screen = "menu"
        }
    }

    // ---------- vs AI ----------
    private fun pickFirst() = when (Store.firstPref) { "0" -> 0; "1" -> 1; else -> Random.nextInt(2) }

    private fun startAiDraft(random: Boolean) {
        stopOnline()
        val first = pickFirst()
        Store.saveDraft(null)
        if (random) {
            val a = Cards.protocols.shuffled()
            startGame(listOf(a.take(3), a.subList(3, 6)), first, Random.nextInt(), Store.control, me = 0, names = listOf("You", "AI"), online = null)
            return
        }
        val d = DraftState(first, me = 0)
        watchDraft(d)
        draft = d
        screen = "draft"
        Store.saveDraft(d.encode())
        aiPickIfNeeded()
    }

    private fun aiPickIfNeeded() {
        val d = draft ?: return
        if (d.done) { finishDraft(); return }
        if (online != null) return
        if (d.placing == 1) { d.place(1, Random.nextBoolean()); aiPickIfNeeded(); return }
        if (d.turn == 1) lifecycleScope.launch { delay(550); d.pick(1, Ai.draftPick(d.free(), Level.of(Store.aiLevel))); aiPickIfNeeded() }
    }

    private fun localPlace(swap: Boolean) {
        val d = draft ?: return
        if (d.placing != d.me) return
        d.place(d.me, swap)
        online?.send("ORDER", if (swap) "1" else "0")
        if (online == null) aiPickIfNeeded() else if (d.done) finishDraft()
    }

    private fun localPick(name: String) {
        val d = draft ?: return
        if (d.turn != d.me) return
        d.pick(d.me, name)
        online?.send("PICK", name)
        if (online == null) aiPickIfNeeded() else if (d.done) finishDraft()
    }

    private fun finishDraft() {
        val d = draft ?: return
        val o = online
        if (o != null) {
            val (seed, control) = onlineSetup ?: return
            val names = if (o.host) listOf("You", "Opponent") else listOf("Opponent", "You")
            startGame(listOf(d.picks[0].toList(), d.picks[1].toList()), d.first, seed, control, d.me, names, o)
        } else { Store.saveDraft(null); startGame(listOf(d.picks[0].toList(), d.picks[1].toList()), d.first, Random.nextInt(), Store.control, 0, listOf("You", "AI"), null) }
        draft = null
    }

    private fun startGame(protocols: List<List<String>>, first: Int, seed: Int, control: Boolean, me: Int, names: List<String>, online: Online?, auto: Boolean = false, saved: SavedGame? = null) {
        game?.stop(keepOnline = online != null) // a rematch keeps the same room
        val s = S.newGame(seed, protocols, first, names, control)
        val g = GameController(s, me, online, auto)
        val level = saved?.level ?: Store.aiLevel
        g.level = Level.of(level)
        if (online == null && !auto) {
            // games against the AI are saved at every choice; the save is removed when the game ends
            g.saver = { answers, at, digest ->
                Store.saveGame(SavedGame(SavedGame.RULES, BuildConfig.APP_BUILD, seed, protocols, first, control, me, names, answers, at, digest, level).encode())
            }
            g.onFinished = { Store.saveGame(null) }
            if (saved == null) Store.saveGame(SavedGame(SavedGame.RULES, BuildConfig.APP_BUILD, seed, protocols, first, control, me, names, emptyList(), 0, SavedGame.digest(s), level).encode())
        }
        if (online != null) {
            // online games are saved too, with the room, so a closed app can rejoin the room and the game
            lastFirst = first; rematchAsked = false
            fun keep(answers: List<String>, at: Int, digest: String) = Store.saveOnline(SavedOnline(online.room, online.host, online.state(),
                SavedGame(SavedGame.RULES, BuildConfig.APP_BUILD, seed, protocols, first, control, me, names, answers, at, digest)).encode())
            g.saver = { answers, at, digest -> keep(answers, at, digest) }
            g.onFinished = { Store.saveOnline(null); onlineSave = false }
            if (saved == null) keep(emptyList(), 0, SavedGame.digest(s))
            onlineSave = true
        }
        saved?.let { g.restore(it) }
        motion.reset()
        game = g
        screen = "game"
        g.start(lifecycleScope)
        if (saved != null) {
            if (g.restoreFailed != null) {
                g.stop(); game = null; screen = "menu"
                if (online != null) { Store.saveOnline(null); onlineSave = false; stopOnline() } else Store.saveGame(null)
                menuNotice = "Your saved game couldn't be resumed (it was made with a different version of the app), so it was removed."
            } else motion.catchUp(s)
        }
    }

    private fun newGameAfter(g: GameController) {
        if (g.isOnline) rematch(g) else screen = "setup"
    }

    // Rematch in the same room: each phone asks; when both have, the room's creator deals a new draft
    // (the other player drafts and plays first this time).
    private fun rematch(g: GameController) {
        val o = online ?: return
        if (rematchAsked) return
        rematchAsked = true
        g.note = if (o.peerWantsRematch) "Starting the rematch…" else "Rematch asked. Waiting for your opponent…"
        o.send("REMATCH")
        onlineJob?.cancel()
        onlineJob = lifecycleScope.launch {
            while (true) { val m = o.next(); if (m.kind == "REMATCH") break }
            o.peerWantsRematch = false
            if (o.host) {
                val first = 1 - lastFirst
                val seed = Random.nextInt()
                onlineSetup = Pair(seed, Store.control)
                o.send("START", seed.toString(), first.toString(), if (Store.control) "1" else "0", Online.PROTOCOL.toString(), SavedGame.RULES.toString())
                beginOnlineDraft(o, first, me = 0)
            } else {
                var start: Online.Msg
                while (true) { start = o.next(); if (start.kind == "START") break }
                onlineSetup = Pair(start.data[0].toInt(), start.data[2] == "1")
                beginOnlineDraft(o, start.data[1].toInt(), me = 1)
            }
        }
    }

    // Rejoins the room and the game of an online game left by closing the app.
    private fun resumeOnline() {
        val so = SavedOnline.decode(Store.savedOnline)
        if (so == null || so.game.rules != SavedGame.RULES) {
            Store.saveOnline(null); onlineSave = false
            menuNotice = "Your online game couldn't be resumed (it was made with a different version of the app), so it was removed."
            return
        }
        stopOnline()
        val o = Online(so.room, so.host, so.roomState)
        online = o; onlineRoom = so.room
        o.start()
        val sg = so.game
        onlineSetup = Pair(sg.seed, sg.control)
        startGame(sg.protocols, sg.first, sg.seed, sg.control, sg.me, sg.names, o, saved = sg)
    }

    // ---------- online ----------
    // the player leaves the room: the other phone is told, and the room's saved game is dropped
    private fun stopOnline() {
        onlineJob?.cancel()
        online?.let { it.stop(leave = true); Store.saveOnline(null); onlineSave = false }
        online = null; onlineRoom = null; onlineStatus = null
    }

    private fun createRoom() {
        stopOnline()
        val room = Online.newRoom()
        val o = Online(room, host = true)
        online = o; onlineRoom = room
        onlineStatus = "Waiting for your opponent to join with this code…"
        o.start()
        onlineJob = lifecycleScope.launch {
            var hello: Online.Msg
            while (true) { hello = o.next(); if (hello.kind == "HELLO") break }
            if (!sameVersion(hello.data.getOrNull(1), hello.data.getOrNull(2))) {
                o.send("NOPE", Online.PROTOCOL.toString(), SavedGame.RULES.toString())
                onlineStatus = VERSION_MISMATCH
                return@launch
            }
            val first = pickFirst() // 0 = host
            val seed = Random.nextInt()
            onlineSetup = Pair(seed, Store.control)
            o.send("START", seed.toString(), first.toString(), if (Store.control) "1" else "0", Online.PROTOCOL.toString(), SavedGame.RULES.toString())
            beginOnlineDraft(o, first, me = 0)
        }
    }

    private fun joinRoom(code: String) {
        stopOnline()
        val o = Online(code, host = false)
        online = o; onlineRoom = code
        onlineStatus = "Joining…"
        o.start()
        o.send("HELLO", "guest", Online.PROTOCOL.toString(), SavedGame.RULES.toString())
        onlineJob = lifecycleScope.launch {
            var start: Online.Msg
            while (true) { start = o.next(); if (start.kind == "START" || start.kind == "NOPE") break }
            if (start.kind == "NOPE" || !sameVersion(start.data.getOrNull(3), start.data.getOrNull(4))) { onlineStatus = VERSION_MISMATCH; return@launch }
            val seed = start.data[0].toInt()
            val first = start.data[1].toInt()
            onlineSetup = Pair(seed, start.data[2] == "1")
            beginOnlineDraft(o, first, me = 1)
        }
    }

    // both phones must speak the same messages and play the same rules
    private fun sameVersion(protocol: String?, rules: String?) = protocol == Online.PROTOCOL.toString() && rules == SavedGame.RULES.toString()
    private val VERSION_MISMATCH = "Your opponent's app is a different version. Install the same build on both phones, then make a new room."

    private suspend fun beginOnlineDraft(o: Online, first: Int, me: Int) {
        val d = DraftState(first, me)
        draft = d
        screen = "draft"
        while (!d.done) {
            if (d.turn == me || d.placing == me) { delay(150); continue }
            val m = o.next()
            if (m.kind == "PICK") d.pick(1 - me, m.data[0])
            else if (m.kind == "ORDER") d.place(1 - me, m.data[0] == "1")
        }
        if (draft === d) finishDraft()
    }

    // ---------- imports ----------
    private fun importDefaultScans(all: Boolean) = runImport { Importers.importSheets(if (all) Importers.allSheets(this) else Importers.main1Sheets(this)) { progress = it } }

    private fun importTts(uri: Uri) = runImport {
        val text = withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) } }
        Importers.importSheets(Importers.sheetsFromTTS(text)) { progress = it }
    }

    private fun runImport(block: suspend () -> Int) {
        imgMsg = Pair("Downloading…", true)
        progress = 0f
        lifecycleScope.launch {
            try {
                val n = block()
                imgMsg = Pair(if (n == 0) "All these images were already on this phone." else "Done: $n images saved on this phone.", true)
            } catch (e: Exception) {
                imgMsg = Pair("Import failed: " + (e.message ?: e.toString()), false)
            }
            progress = null
        }
    }

    private fun downloadTexts() {
        txtMsg = Pair("Downloading…", true)
        lifecycleScope.launch {
            txtMsg = try { Store.saveTexts(Importers.downloadTexts()); Pair("Done: original texts imported.", true) }
            catch (e: Exception) { Pair("Download failed: " + (e.message ?: e.toString()), false) }
        }
    }

    private fun importCodex(uri: Uri) {
        codexMsg = Pair("Reading the Codex…", true)
        lifecycleScope.launch {
            codexMsg = try {
                val bytes = withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
                val r = Importers.readCodex(this@MainActivity, bytes)
                Store.saveErrata(r.revision, r.errata)
                Pair("Done: official errata for ${r.errata.size} cards" + (r.revision?.let { " (revision $it)" } ?: "") + ".", true)
            } catch (e: Exception) { Pair("Couldn't read the Codex: " + (e.message ?: e.toString()), false) }
        }
    }

    private fun importTextsFile(uri: Uri) {
        lifecycleScope.launch {
            txtMsg = try {
                val text = withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) } }
                Store.saveTexts(Importers.parseTexts(text)); Pair("Done: original texts imported.", true)
            } catch (e: Exception) { Pair(e.message ?: e.toString(), false) }
        }
    }
}
