# Fase 2 — motore e carte (v0.2.0)

## Regole provvisorie

Ciascun giocatore sceglie un mazzo di 24 carte (18 carte distinte, 6 in duplice copia).
Mano iniziale: 4 carte. Limite mano: 7. Energia: 3 per round. Si gioca in tre
nodi, con un massimo di 3 unità per giocatore in ciascun nodo. Dopo una giocata, il turno passa all’altro giocatore, salvo che abbia già passato.
Passare esclude altre azioni per il round corrente. Chi gioca per primo cambia a ogni round.

Una carta si schiera in un nodo, pagando il costo. L'effetto viene risolto prima
dell'inserimento della nuova unità, così “altre unità” e “prima unità” hanno
un significato univoco. Alcuni effetti ammettono la scelta di un bersaglio;
se nessun bersaglio è valido, la carta resta giocabile e l'effetto specifico
non si applica (Bastione protegge invece sé stesso). Uno Scudo assorbe una
riduzione di potenza e poi scompare. La potenza non diventa negativa.

Quando entrambi hanno passato, ogni nodo con una maggioranza di potenza assegna un
punto al giocatore in vantaggio. La parità non assegna punti. Le carte in campo
vanno negli scarti, l'energia torna a 3 e si pescano fino a due carte rispettando
il limite della mano. Vince chi ha più punti quando almeno un giocatore arriva
a 10 punti o si conclude il sesto round. Punteggio identico: pareggio.

## Contratto del motore

- `createGame(difficulty, random, [deck0, deck1])`: lo stato contiene schemaVersion,
  revisione, due giocatori, nodi, eventi e risultato del round.
- `legal(state, player)`: elenca le mosse valide come `{uid,node,targetUid}`.
  targetUid è null se non serve un bersaglio.
- `applyCommand(state, command)`: transizione pura e atomica; comandi
  `play` e `endTurn`, player e expectedRevision obbligatori. Per play sono
  richiesti uid e node, con targetUid se necessario.
- Una revisione errata è respinta senza cambiare lo stato; una revisione corretta
  non basta, la mossa deve essere legale.
- `publicView(state, player)`: non restituisce l'ordine dei mazzi né la mano
  avversaria. La modalità singola usa il motore in locale.

La futura versione online dovrà comunque associare il giocatore alla sessione
autenticata, validare tutte le mosse sul server e inviare solo la vista autorizzata.
Non costituisce ancora una soluzione multiplayer sicura. Le etichette dei messaggi
sono per la modalità locale; gli eventi strutturati sono la base per le future
etichette specifiche di ciascun giocatore.

## Verifica manuale su smartphone

1. Aprire il catalogo, cambiare filtro e controllare il numero di copie per mazzo.
2. Selezionare un mazzo e iniziare una partita. Scegliere una carta e un nodo.
3. Usare Glitch, Vuoto, Forgia o Ripristino quando sono disponibili più bersagli.
   Annullare la scelta e verificare che energia e mano non cambino.
4. Confermare il bersaglio; verificare la potenza, lo Scudo e il registro.
5. Passare, attendere che l’IA passi a sua volta e controllare il riepilogo dei tre nodi.
6. Completare una partita e provare la rivincita.

## Test e limiti

I test simulano 300 partite con seed riproducibili, tre difficoltà, tutti i mazzi
e controllo della conservazione delle 24 carte per giocatore a ogni azione.
Verificano gli effetti, le revisioni, gli scarti, la fine della partita e la
riservatezza delle proiezioni. Nei test l'avversario umano è simulato con scelte
casuali; il risultato non misura la qualità strategica contro utenti reali.
Il livello Difficile non è ancora validato come superiore a Intermedio.
Bilanciamento, UX su dispositivi fisici, persistenza, multiplayer e APK restano da realizzare.
