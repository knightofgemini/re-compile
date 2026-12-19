# Compile per Android

App per giocare a **Compile: Main 1** sul telefono contro un avversario controllato dal computer. Include il draft dei protocolli e tutte le 72 carte dei 12 protocolli. L'interfaccia è in inglese.

## Scaricare l'APK

Link fisso all'ultima versione: **https://github.com/knightofgemini/re-compile/releases/download/latest/Compile.apk**

## Aggiornamenti

Funzionano come in Digital Gate:

1. ogni push su `main` prova il motore, costruisce l'APK e lo pubblica nella release **latest** (`Compile · build N`);
2. all'avvio l'app controlla quella release: se la build è più recente della sua, mostra *New version available*;
3. con *Install* l'APK si scarica dal browser del telefono e si installa sopra l'app.

Tutti gli APK sono firmati con la stessa chiave (`android-keys/debug.keystore`), quindi ogni versione si installa sopra la precedente. **Non cambiare la chiave.**

I push su altri rami costruiscono soltanto, senza pubblicare (l'APK resta negli artifact dell'esecuzione). Per un APK di prova senza toccare *latest*: *Actions → App (build and publish) → Run workflow* con **prova** attivo; esce nella pre-release *prova* e non mostra avvisi di aggiornamento.

## Testi delle carte

L'app contiene dei testi provvisori, scritti con parole proprie ma con la stessa meccanica delle carte. Per avere i testi originali, dall'app apri **Card texts**:

- **Download texts** scarica il database delle carte da ryanascherr.github.io/compile;
- **Choose file** carica lo `script.js` di quel database, oppure un JSON di carte con `protocol`, `value`, `top`, `middle` e `bottom`.

Una volta importati gli originali, i testi provvisori non vengono più mostrati.

## Struttura

| Percorso | Contenuto |
| --- | --- |
| `src/engine.js` | Motore: regole, effetti delle 72 carte, IA |
| `src/ui.js`, `src/index.src.html` | Interfaccia mobile |
| `src/cards-placeholder.json` | Valori delle carte e testi provvisori |
| `scripts/build.mjs` | Crea `www/index.html`, un'unica pagina con tutto dentro |
| `tests/engine.test.js` | Migliaia di partite automatiche per controllare il motore |
| `.github/workflows/build.yml` | Prova, compila e pubblica l'APK |
| `android-keys/debug.keystore` | Chiave fissa di firma degli APK |

## Sviluppo sul PC (facoltativo)

Serve Node.js 24 o superiore.

```
npm install
npm test          # prova il motore
npm run build     # crea www/index.html, che si può aprire nel browser
```

Per lavorare all'app Android con Android Studio: `npx cap add android`, poi `npm run android` e `npx cap open android`.

## Prossimi passi

- Gioco online tra due telefoni con un codice stanza.
- Salvataggio della partita in corso.
