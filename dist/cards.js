/** Original card catalogue. Effect identifiers are interpreted by engine.js. */
const card=(id,name,kind,color,icon,cost,power,description,effect=null)=>Object.freeze({
 id,name,kind,color,icon,cost,power,description,effect:effect?Object.freeze(effect):null
});
const I='IMPULSO',S='SCHERMO',D='DISTURBO',A='amber',T='teal',V='violet';
export const LIBRARY=Object.freeze([
 card('flare','Flare',I,A,'✦',1,2,'Nessun effetto.'),
 card('vector','Vettore',I,A,'⟐',2,5,'Nessun effetto.'),
 card('orbit','Orbita',I,A,'◉',1,1,'+1 a tutte le altre tue unità nel nodo.',{type:'boostAll',amount:1}),
 card('prism','Prisma',I,A,'△',2,3,'Se la potenza avversaria nel nodo era superiore alla tua prima della giocata, questa unità ottiene +2.',{type:'comeback',amount:2}),
 card('forge','Forgia',I,A,'✧',2,3,'Scegli un’altra tua unità nel nodo: ottiene +2.',{type:'boostOne',side:'ally',amount:2}),
 card('meridian','Meridiano',I,A,'⊕',3,5,'Se è la tua prima unità nel nodo, ottiene +2.',{type:'firstUnit',amount:2}),
 card('aegis','Aegis',S,T,'⬡',1,2,'Scudo su questa unità.',{type:'shieldSelf'}),
 card('vault','Volta',S,T,'▣',2,4,'Scudo su questa unità.',{type:'shieldSelf'}),
 card('echo','Eco',S,T,'◈',1,1,'Pesca una carta aggiuntiva.',{type:'draw',amount:1}),
 card('bastion','Bastione',S,T,'⛨',1,1,'Dai Scudo a un’altra tua unità non protetta nel nodo. Se non ce ne sono, proteggi questa unità.',{type:'shieldOne',side:'ally-unshielded'}),
 card('archive','Archivio',S,T,'▤',2,3,'Pesca due carte aggiuntive.',{type:'draw',amount:2}),
 card('restore','Ripristino',S,T,'⌁',2,3,'Scegli una tua unità sotto la potenza base nel nodo: recupera fino a 2 punti.',{type:'restoreOne',side:'ally-weakened',amount:2}),
 card('glitch','Glitch',D,V,'≋',1,1,'Scegli un’unità avversaria nel nodo: perde 2 potenza.',{type:'damageOne',side:'enemy',amount:2}),
 card('void','Vuoto',D,V,'◌',2,3,'Scegli un’unità avversaria nel nodo: perde 3 potenza.',{type:'damageOne',side:'enemy',amount:3}),
 card('mirror','Specchio',D,V,'◇',1,1,'Se nel nodo è presente almeno un nemico, questa unità ottiene +2.',{type:'mirror',amount:2}),
 card('fracture','Frattura',D,V,'ϟ',1,2,'Rimuovi tutti gli Scudi delle unità avversarie nel nodo.',{type:'stripShields'}),
 card('distortion','Distorsione',D,V,'≀',2,3,'Ogni unità avversaria nel nodo perde 1 potenza.',{type:'damageAll',amount:1}),
 card('anomaly','Anomalia',D,V,'✺',3,4,'Ogni unità avversaria nel nodo perde 2 potenza.',{type:'damageAll',amount:2}),
]);
export const CARD_BY_ID=Object.freeze(Object.fromEntries(LIBRARY.map(c=>[c.id,c])));
const choices=[
 {id:'balanced',name:'Equilibrato',description:'Una risposta per ogni situazione.',focus:['flare','vector','aegis','echo','glitch','mirror']},
 {id:'impulse',name:'Impulso',description:'Potenza e sinergie per conquistare i nodi.',focus:LIBRARY.filter(c=>c.kind===I).map(c=>c.id)},
 {id:'shield',name:'Schermo',description:'Protezione, recupero e risorse.',focus:LIBRARY.filter(c=>c.kind===S).map(c=>c.id)},
 {id:'disruption',name:'Disturbo',description:'Indebolisci le unità avversarie.',focus:LIBRARY.filter(c=>c.kind===D).map(c=>c.id)}
];
export const DECKS=Object.freeze(choices.map(d=>Object.freeze({
 id:d.id,name:d.name,description:d.description, cards:Object.freeze(LIBRARY.flatMap(c=>Array(d.focus.includes(c.id)?2:1).fill(c.id)))
})));
export const DECK_BY_ID=Object.freeze(Object.fromEntries(DECKS.map(d=>[d.id,d])));
