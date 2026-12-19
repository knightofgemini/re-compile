# re:compile — prototipo 0.2.0

Duello di carte strategico originale, pensato per smartphone. Non è una
riproduzione di Compile: carte, regole, effetti e grafica sono originali.
Il nome e il bilanciamento sono provvisori.

## Avviare il prototipo

- Installare Python 3 e Node.js (per i test).
- Dalla radice del repository: `npm start`.
- Aprire http://localhost:8000 nel browser.
- Eseguire i test con `npm test`. Non occorrono dipendenze npm o servizi esterni.

## Fase 2

- 18 carte originali in tre famiglie; 4 mazzi predefiniti da 24 carte, selezionabili per entrambi i giocatori.
- 3 energia per round, azioni alternate, 3 nodi, effetti con bersagli espliciti, Scudi, ripristino,
  danni diretti e ad area, potenziamenti e pescate.
- Catalogo filtrabile, indicatori dei bersagli, scarti e resoconto del round.
- Motore deterministico con revisione monotona e comandi validati. La funzione
  publicView elimina l'ordine del mazzo e la mano avversaria.
- 13 test automatici, tra cui 300 partite simulate riproducibili.

## Struttura

- `dist/cards.js`: definizioni originali e composizione dei mazzi.
- `dist/engine.js`: motore di gioco, effetto/bersaglio, comandi, vista per giocatore e IA provvisoria.
- `dist/app.js`, `dist/style.css`, `dist/index.html`: interfaccia web.
- `tests/engine.test.js`: test deterministici.
- `docs/FASE-2.md`: regole, contratto del motore e piano di verifica.

## Roadmap

1. Fase 1: primo prototipo.
2. Fase 2: motore, carte e bersagli.
3. Fase 3: bilanciamento e strategia dell'IA.
4. Fase 4: multiplayer con server autorevole, stanze e riconnessione.
5. Fase 5: interfaccia grafica finale, animazioni.
6. Fase 6: applicazione Android installabile.

Il multiplayer, la persistenza delle partite e l'APK non sono ancora implementati.
