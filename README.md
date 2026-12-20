# Compile per Android

App Android nativa (Kotlin + Jetpack Compose) per giocare a **Compile: Main 1** contro l'IA o online tra due telefoni. Contiene il draft dei protocolli, tutte le 72 carte dei 12 protocolli e le zone TOP/MID/BOT delle carte. Le carte si trascinano sulle linee e sono animate: flip in 3D, spostamenti, distruzioni. Funziona in verticale e in orizzontale. L'interfaccia è in inglese.

## Scaricare l'APK

Link fisso all'ultima versione: **https://github.com/knightofgemini/re-compile/releases/download/latest/Compile.apk**

## Aggiornamenti

Funzionano come in Digital Gate:

1. ogni push su `main` prova il motore, costruisce l'APK e lo pubblica nella release **latest** (`Compile · build N`);
2. all'avvio l'app controlla quella release: se la build è più recente della sua, mostra *New version available*;
3. con *Install* l'APK si scarica dal browser del telefono e si installa sopra l'app.

Tutti gli APK sono firmati con la stessa chiave (`android-keys/debug.keystore`) e hanno lo stesso identificativo della versione precedente, quindi ogni versione si installa sopra l'altra. **Non cambiare la chiave né l'identificativo.**

I push su altri rami costruiscono soltanto, senza pubblicare. Per un APK di prova senza toccare *latest*: *Actions → App (build and publish) → Run workflow* con **prova** attivo; esce nella pre-release *prova* e non mostra avvisi di aggiornamento.

## Prova sull'emulatore

*Actions → Emulator check (screenshots) → Run workflow*: avvia l'app su un emulatore Android, fa una partita dimostrativa (l'IA gioca per entrambi), in verticale e in orizzontale, e salva le schermate nel ramo `shots`.

## Testi e immagini delle carte

L'app contiene testi provvisori scritti con parole proprie, con la stessa meccanica delle carte. Da **Card texts & images**:

- **Download texts** / **Choose file**: importa i testi originali dal database di ryanascherr.github.io/compile (o dal suo `script.js`). Dopo l'importazione i testi provvisori non si vedono più.
- **Download images** / **Choose mod file**: scarica le scansioni delle 72 carte (i fogli usati dalla mod di Tabletop Simulator) oppure le legge dal file `.json` della mod. Vengono ritagliate e salvate solo sul telefono: nel repository non ci sono immagini.

## Online

*Play online*: chi crea la stanza riceve un codice da mandare all'avversario, che lo inserisce in *Join*. Le mosse passano da un server MQTT pubblico e gratuito (`broker.emqx.io`): ogni telefono calcola la partita da solo con lo stesso seme e si scambiano solo le scelte. Se la connessione cade, i messaggi mancanti vengono rimandati.

## Struttura

| Percorso | Contenuto |
| --- | --- |
| `app/src/main/java/.../engine/` | Motore: regole, effetti delle 72 carte, IA |
| `app/src/main/java/.../ui/` | Interfaccia (Compose): menu, draft, tavolo, animazioni |
| `app/src/main/java/.../game/` | Svolgimento della partita (giocatore, IA, avversario online) |
| `app/src/main/java/.../net/` | Gioco online (MQTT) |
| `app/src/main/java/.../data/` | Impostazioni, testi, scansioni, aggiornamenti |
| `app/src/test/` | Test del motore (migliaia di partite, replay identico per l'online) |
| `.github/workflows/build.yml` | Test, compilazione e pubblicazione dell'APK |
| `.github/workflows/emulator.yml` | Schermate dall'emulatore |
| `android-keys/debug.keystore` | Chiave fissa di firma degli APK |
| `web/` | Versione web/Capacitor precedente (non più pubblicata) |

## Sviluppo sul PC (facoltativo)

Con Android Studio: apri la cartella del repository. Da riga di comando, con Gradle 8.11 e JDK 17: `gradle :app:testDebugUnitTest` e `gradle :app:assembleDebug`.
