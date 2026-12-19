import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createGame,buildDeck,endTurn,play,legal,chooseAi,total,applyCommand,publicView,DECKS,LIBRARY,RULES,MAX_ENERGY,MAX_ROUNDS,MAX_CARDS,TARGET} from '../dist/engine.js';
import {CARD_BY_ID} from '../dist/cards.js';

function seeded(seed){
 let x=seed>>>0;
 return ()=>{x=(Math.imul(x,1664525)+1013904223)>>>0;return x/4294967296;};
}
function unit(id,uid,extra={}){const c=CARD_BY_ID[id];return {...c,uid,basePower:c.power,shield:false,...extra};}
function setup(id,allies=[],enemies=[]){
 const s=createGame('normal',seeded(10));
 s.players[0].hand=[unit(id,'card')];s.nodes[0]=[allies,enemies];return s;
}
function use(s,targetUid=null){assert.equal(play(s,0,'card',0,targetUid),true);}
function inventory(s,p){return [...s.players[p].hand,...s.players[p].deck,...s.players[p].discard,...s.nodes.flatMap(l=>l[p])];}
function assertInvariant(s){
 for(let p=0;p<2;p++){const x=s.players[p],all=inventory(s,p);assert.equal(all.length,24);
 assert.equal(new Set(all.map(c=>c.uid)).size,24);assert.ok(x.energy>=0&&x.energy<=MAX_ENERGY);assert.ok(x.hand.length<=RULES.handLimit);
 assert.ok(all.every(c=>c.power>=0&&Number.isInteger(c.power)));
 for(const l of s.nodes)assert.ok(l[p].length<=MAX_CARDS);}
 assert.ok(s.round>=1&&s.round<=MAX_ROUNDS);
 if(!s.over){assert.equal(s.ended[s.active],false);assert.equal(s.winner,null);}
}
test('catalogo originale: 18 carte uniche, 4 mazzi da 24, copie e valori legali',()=>{
 assert.equal(LIBRARY.length,18);assert.equal(new Set(LIBRARY.map(c=>c.id)).size,18);assert.equal(DECKS.length,4);
 for(const d of DECKS){assert.equal(d.cards.length,24);assert.ok(d.cards.every(id=>CARD_BY_ID[id]));assert.equal(new Set(d.cards).size,18);assert.ok(d.cards.every(id=>d.cards.filter(x=>x===id).length<=2));
 const a=buildDeck(seeded(5),d.id,0),b=buildDeck(seeded(5),d.id,0),c=buildDeck(seeded(5),d.id,1);
 assert.deepEqual(a,b);assert.equal(a.length,24);assert.ok(a.every(x=>!c.some(y=>x.uid===y.uid)));}
 assert.ok(LIBRARY.every(c=>c.cost>=1&&c.cost<=MAX_ENERGY&&c.power>0));
});
test('inizializzazione, vincoli sul turno, energia, capienza e UID',()=>{
 let s=createGame('normal',seeded(5),['impulse','shield']);assert.equal(s.players[0].hand.length,RULES.startingHand);
 assert.equal(s.players[0].deckId,'impulse');assert.equal(s.players[1].deckId,'shield');assertInvariant(s);
 let c=s.players[0].hand[0];assert.equal(play(s,1,s.players[1].hand[0].uid,0),false);
 assert.equal(play(s,0,c.uid,99),false);assert.equal(play(s,0,c.uid,0),true);
 assert.equal(s.players[0].energy,MAX_ENERGY-c.cost);assert.equal(play(s,0,c.uid,0),false);assertInvariant(s);
 s=setup('vector');s.players[0].energy=1;assert.equal(legal(s,0).length,0);assert.equal(play(s,0,'card',0),false);
 s=setup('flare',[unit('flare','a'),unit('aegis','b'),unit('orbit','c')]);assert.equal(legal(s,0).some(m=>m.node===0),false);
 assert.deepEqual(legal(s,2),[]);
});
test('effetti base: potenziamento globale, scudo, specchio e pescata',()=>{
 let s=setup('orbit',[unit('flare','a'),unit('flare','b')]);use(s);assert.equal(total(s,0,0),7);
 s=setup('aegis');use(s);assert.equal(s.nodes[0][0][0].shield,true);
 s=setup('vault');use(s);assert.equal(s.nodes[0][0][0].shield,true);
 s=setup('mirror',[],[unit('flare','e')]);use(s);assert.equal(total(s,0,0),3);
 s=setup('mirror');use(s);assert.equal(total(s,0,0),1);
 s=setup('echo');let n=s.players[0].deck.length;use(s);assert.equal(s.players[0].hand.length,1);assert.equal(s.players[0].deck.length,n-1);
});
test('Prisma e Meridiano verificano il campo prima della giocata',()=>{
 let s=setup('prism',[unit('flare','a')],[unit('vector','e')]);use(s);assert.equal(s.nodes[0][0].at(-1).power,5);
 s=setup('prism',[],[]);use(s);assert.equal(s.nodes[0][0].at(-1).power,3);
 s=setup('meridian');use(s);assert.equal(total(s,0,0),7);
 s=setup('meridian',[unit('flare','a')]);use(s);assert.equal(s.nodes[0][0].at(-1).power,5);
});
test('bersagli multiple: validazione strict e nessuna mutazione su rifiuto',()=>{
 let s=setup('glitch',[unit('aegis','ally')],[unit('vector','e1'),unit('flare','e2')]);
 const before=JSON.stringify(s);assert.deepEqual(legal(s,0).filter(m=>m.node===0).map(m=>m.targetUid),['e1','e2']);
 for(const id of [null,'ally','unknown'])assert.equal(play(s,0,'card',0,id),false);
 assert.equal(JSON.stringify(s),before);
 use(s,'e2');assert.equal(s.nodes[0][1][0].power,5);assert.equal(s.nodes[0][1][1].power,0);
 s=setup('void');assert.ok(legal(s,0).find(m=>m.node===0&&m.targetUid===null));use(s);assert.equal(total(s,0,0),3);
});
test('Forgia, Bastione e Ripristino: scelta alleata e casi senza bersaglio',()=>{
 let s=setup('forge',[unit('flare','a'),unit('aegis','b')]);use(s,'b');assert.equal(s.nodes[0][0][0].power,2);assert.equal(s.nodes[0][0][1].power,4);
 s=setup('bastion',[unit('aegis','a',{shield:true}),unit('flare','b')]);
 assert.deepEqual(legal(s,0).filter(m=>m.node===0).map(m=>m.targetUid),['b']);use(s,'b');assert.equal(s.nodes[0][0][1].shield,true);assert.equal(s.nodes[0][0].at(-1).shield,false);
 s=setup('bastion',[unit('aegis','a',{shield:true})]);use(s);assert.equal(s.nodes[0][0].at(-1).shield,true);
 s=setup('restore',[unit('flare','a',{power:0}),unit('aegis','b')]);
 assert.deepEqual(legal(s,0).filter(m=>m.node===0).map(m=>m.targetUid),['a']);use(s,'a');assert.equal(s.nodes[0][0][0].power,2);
 s=setup('restore',[unit('flare','a',{power:1})]);use(s,'a');assert.equal(s.nodes[0][0][0].power,2);
});
test('disturbo: scudi, danno ad area, rimozione dello scudo e limite zero',()=>{
 let s=setup('glitch',[],[unit('aegis','e',{shield:true})]);use(s,'e');assert.equal(s.nodes[0][1][0].power,2);assert.equal(s.nodes[0][1][0].shield,false);
 s=setup('anomaly',[],[unit('flare','e',{power:1}),unit('vault','f',{shield:true})]);use(s);assert.deepEqual(s.nodes[0][1].map(x=>[x.power,x.shield]),[[0,false],[4,false]]);
 s=setup('distortion',[],[unit('flare','e'),unit('flare','f')]);use(s);assert.equal(total(s,0,1),2);
 s=setup('fracture',[],[unit('aegis','e',{shield:true}),unit('vault','f',{shield:true})]);use(s);assert.equal(total(s,0,1),6);assert.ok(s.nodes[0][1].every(c=>!c.shield));
});
test('Archivio: capienza della mano e mazzo esaurito',()=>{
 let s=setup('archive');s.players[0].hand.push(...Array.from({length:6},(_,i)=>unit('flare','h'+i)));let n=s.players[0].deck.length;use(s);assert.equal(s.players[0].hand.length,RULES.handLimit);assert.equal(s.players[0].deck.length,n-1);
 s=setup('archive');s.players[0].deck=[];use(s);assert.equal(s.players[0].hand.length,0);
});
test('fine round: punteggio, totali salvati, scarti, alternanza, energia',()=>{
 let s=createGame('normal',seeded(3));let first=legal(s,0).find(x=>x.node===0);assert.ok(first);play(s,0,first.uid,first.node,first.targetUid);
 assert.equal(s.active,1);const second=legal(s,1).find(x=>x.node===1);play(s,1,second.uid,second.node,second.targetUid);
 assert.equal(s.active,0);assert.equal(endTurn(s,0),true);assert.equal(endTurn(s,0),false);
 assert.equal(endTurn(s,1),true);assert.deepEqual(s.players.map(p=>p.score),[1,1]);
 assert.equal(s.round,2);assert.equal(s.active,1);assert.equal(s.nodes.flat(2).length,0);
 assert.equal(s.players[0].discard.length,1);assert.equal(s.players[1].discard.length,1);
 assert.deepEqual(s.lastRound.result,[1,-1,0]);assert.deepEqual(s.lastRound.scores,[1,1]);assert.ok(s.players.every(p=>p.energy===MAX_ENERGY));assertInvariant(s);
});
test('fine partita per target e al sesto round, pareggio e blocco delle mosse',()=>{
 let s=createGame('normal',seeded(4));s.players[0].score=TARGET-1;s.nodes[0][0].push(unit('flare','win'));endTurn(s,0);endTurn(s,1);assert.equal(s.over,true);assert.equal(s.winner,1);assert.equal(endTurn(s,0),false);assert.deepEqual(legal(s,0),[]);
 s=createGame('normal',seeded(4));while(!s.over){endTurn(s,s.active);}
 assert.equal(s.round,MAX_ROUNDS);assert.equal(s.winner,0);assert.equal(s.over,true);
});
test('comandi autoritativi, revisione, determinismo e proiezioni private',()=>{
 const s=createGame('normal',seeded(23));const move=legal(s,0)[0],cmd={type:'play',player:0,expectedRevision:0,...move};
 const before=JSON.stringify(s);const a=applyCommand(s,cmd),b=applyCommand(s,cmd);
 assert.equal(a.ok,true);assert.deepEqual(a.state,b.state);assert.equal(JSON.stringify(s),before);assert.equal(a.state.revision,1);
 assert.equal(applyCommand(a.state,cmd).error,'STALE_REVISION');assert.equal(applyCommand(s,{...cmd,player:1}).error,'ILLEGAL_ACTION');
 assert.equal(applyCommand(s,{...cmd,player:7}).error,'INVALID_PLAYER');assert.equal(applyCommand(s,{...cmd,type:'bad'}).error,'ILLEGAL_ACTION');
 const v=publicView(a.state,0);assert.equal('deck' in v.players[0],false);assert.equal('deck' in v.players[1],false);assert.equal('hand' in v.players[1],false);assert.deepEqual(v.players[0].hand,a.state.players[0].hand);assert.equal(v.players[1].handCount,a.state.players[1].hand.length);
 const other=publicView(a.state,1);assert.equal('hand' in other.players[0],false);assert.ok('hand' in other.players[1]);
 v.players[0].hand.length=0;assert.notEqual(a.state.players[0].hand.length,0);
});
test('azioni alternate: Ripristino reagisce al disturbo, il passaggio è definitivo',()=>{
 const s=createGame('normal',seeded(88));
 s.players[0].hand=[unit('flare','a'),unit('restore','r')];s.players[1].hand=[unit('glitch','j'),unit('flare','f')];
 assert.equal(play(s,0,'a',0),true);assert.equal(s.active,1);
 assert.equal(play(s,0,'r',0,'a'),false);
 assert.equal(play(s,1,'j',0,'a'),true);assert.equal(s.active,0);assert.equal(s.nodes[0][0][0].power,0);
 assert.equal(play(s,0,'r',0,'a'),true);assert.equal(s.nodes[0][0][0].power,2);assert.equal(s.active,1);
 assert.equal(endTurn(s,1),true);assert.equal(s.active,0);assert.deepEqual(legal(s,1),[]);
 assert.equal(endTurn(s,0),true);assert.equal(s.round,2);assert.deepEqual(s.lastRound.result,[1,0,0]);
});
test('300 partite riproducibili: tutte le difficoltà, tutti i mazzi, zero azioni illegali e conservazione delle carte',()=>{
 let outcomes={easy:[0,0,0],normal:[0,0,0],hard:[0,0,0]};
 for(const d of Object.keys(outcomes))for(let k=0;k<100;k++){
  const random=seeded(k+991),decks=[DECKS[k%4].id,DECKS[Math.floor(k/4)%4].id];
  let s=createGame(d,random,decks);let actions=0;
  while(!s.over&&actions++<180){
   const p=s.active,choices=legal(s,p);
   const m=p?chooseAi(s,random,p):choices[Math.floor(random()*choices.length)];
   const r=applyCommand(s,{type:m?'play':'endTurn',player:p,expectedRevision:s.revision,...(m??{})});assert.equal(r.ok,true);
   assert.equal(r.state.revision,s.revision+1);s=r.state;assertInvariant(s);
  }
  assert.ok(s.over);assert.ok(s.round<=MAX_ROUNDS);assert.ok([-1,0,1].includes(s.winner));
  outcomes[d][s.winner+1]++;
 }
 console.log('Esiti (vittorie IA, pareggi, vittorie giocatore casuale):',JSON.stringify(outcomes));
});
