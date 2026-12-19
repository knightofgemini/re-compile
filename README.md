# re:compile — prototipo 0.1.0

Gioco di carte strategico originale per smartphone. Il prototipo statico permette
partite offline (una volta caricati i file) contro IA algoritmica con tre difficoltà.
Non contiene materiale o carte di giochi commerciali. Non è un'implementazione
di Compile. Nome e bilanciamento sono provvisori.

## Sviluppo locale
- Node.js per i test: `npm test`.
- Avvia `python3 -m http.server 8000` da `dist` e apri il relativo indirizzo.
- Motore puro: dist/engine.js; UI mobile: dist/app.js e dist/style.css.
- Non sono richiesti servizi o chiavi API per la modalità singola.

## Roadmap
1. Test su smartphone, UI e miglioramento del bilanciamento.
2. Motore multiplayer autorevole lato server, stanze private, riconnessione e test.
3. Eventuale app Android installabile (valutare PWA o wrapper nativo).
