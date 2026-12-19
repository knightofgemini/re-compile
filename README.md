# Compile per Android

App per giocare a **Compile: Main 1** sul telefono contro un avversario controllato dal computer. Include il draft dei protocolli e tutte le 72 carte dei 12 protocolli. L'interfaccia è in inglese.

## Scaricare l'APK

Ogni push su GitHub avvia la compilazione automatica dell'app.

1. Apri la scheda **Actions** del repository e scegli l'ultima esecuzione di *Build Android APK*.
2. In fondo alla pagina, sotto **Artifacts**, scarica `compile-apk`: è uno zip che contiene `compile-debug.apk`.
3. Installa l'APK sul telefono, consentendo l'installazione da origini sconosciute.

Per ricompilare senza fare modifiche: *Actions → Build Android APK → Run workflow*.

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
| `.github/workflows/android.yml` | Compila l'APK con Capacitor |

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
