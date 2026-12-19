export const LIBRARY = [
 {id:'flare',name:'Flare',kind:'IMPULSO',color:'amber',icon:'✦',cost:1,power:2,description:'Stabile. Senza effetti aggiuntivi.'},
 {id:'vector',name:'Vettore',kind:'IMPULSO',color:'amber',icon:'⟐',cost:2,power:5,description:'Potenza elevata per conquistare un nodo.'},
 {id:'orbit',name:'Orbita',kind:'IMPULSO',color:'amber',icon:'◉',cost:1,power:1,effect:'boost',description:'Dà +1 a tutte le altre tue unità nel nodo.'},
 {id:'aegis',name:'Aegis',kind:'SCHERMO',color:'teal',icon:'⬡',cost:1,power:2,effect:'shield',description:'Protegge questa unità dal prossimo disturbo.'},
 {id:'vault',name:'Volta',kind:'SCHERMO',color:'teal',icon:'▣',cost:2,power:4,effect:'shield',description:'Protegge questa unità dal prossimo disturbo.'},
 {id:'echo',name:'Eco',kind:'SCHERMO',color:'teal',icon:'◈',cost:1,power:1,effect:'draw',description:'Pesca una carta aggiuntiva.'},
 {id:'glitch',name:'Glitch',kind:'DISTURBO',color:'violet',icon:'≋',cost:1,power:1,effect:'jam',description:'Sottrae 2 di potenza all’unità avversaria più forte nel nodo.'},
 {id:'void',name:'Vuoto',kind:'DISTURBO',color:'violet',icon:'◌',cost:2,power:3,effect:'jam2',description:'Sottrae 3 di potenza all’unità avversaria più forte nel nodo.'},
 {id:'mirror',name:'Specchio',kind:'DISTURBO',color:'violet',icon:'◇',cost:1,power:1,effect:'mirror',description:'Se il nemico è presente nel nodo, ottiene +2.'},
];
export const NODES=[{name:'Iris',subtitle:'Gateway',icon:'◉'},{name:'Nexus',subtitle:'Core',icon:'⬡'},{name:'Halo',subtitle:'Relay',icon:'◎'}];
export const MAX_CARDS=3, MAX_ROUNDS=6, TARGET=10;
const clone=x=>JSON.parse(JSON.stringify(x));
export function buildDeck(random=Math.random) {
 const cards=LIBRARY.flatMap(c=>Array.from({length:3},(_,i)=>({...c,uid:c.id+'-'+i})));
 for(let i=cards.length-1;i>0;i--){const j=Math.floor(random()*(i+1));[cards[i],cards[j]]=[cards[j],cards[i]];}
 return cards;
}
const draw=(p,n)=>{while(n--&&p.deck.length&&p.hand.length<7)p.hand.push(p.deck.pop());};
export function createGame(difficulty='normal',random=Math.random){
 const players=[0,1].map(()=>({energy:2,score:0,hand:[],deck:buildDeck(random)}));
 players.forEach(p=>draw(p,4));
 return {players,nodes:NODES.map(()=>[[],[]]),round:1,active:0,first:0,ended:[false,false],winner:null,over:false,difficulty,log:['Round 1 · Tocca a te.'],lastRound:null};
}
export function total(s,node,p){return s.nodes[node][p].reduce((a,c)=>a+c.power,0)}
export function legal(s,p){if(s.over||s.active!==p||s.ended[p])return[];return s.players[p].hand.flatMap(c=>c.cost<=s.players[p].energy?s.nodes.flatMap((n,i)=>n[p].length<MAX_CARDS?[{uid:c.uid,node:i}]:[]):[])}
export function play(s,p,uid,node){
 if(!legal(s,p).some(m=>m.uid===uid&&m.node===node))return false;
 const player=s.players[p];const i=player.hand.findIndex(c=>c.uid===uid),c=player.hand.splice(i,1)[0], lane=s.nodes[node], own=lane[p], enemy=lane[1-p];
 player.energy-=c.cost;
 if(c.effect==='boost')own.forEach(x=>x.power++);
 if(c.effect==='shield')c.shield=true;
 if(c.effect==='draw')draw(player,1);
 if(c.effect==='mirror'&&enemy.length)c.power+=2;
 if(c.effect==='jam'||c.effect==='jam2'){
   const strongest=enemy.slice().sort((a,b)=>b.power-a.power)[0];
   if(strongest){if(strongest.shield)strongest.shield=false;else strongest.power=Math.max(0,strongest.power-(c.effect==='jam'?2:3));}
 }
 own.push(c);s.log.push((p===0?'Tu':'IA')+' · '+c.name+' → '+NODES[node].name);return true;
}
export function endTurn(s,p){
 if(s.over||s.active!==p||s.ended[p])return false;
 s.ended[p]=true;
 if(!s.ended[1-p]){s.active=1-p;return true;}
 const result=s.nodes.map((_,i)=>Math.sign(total(s,i,0)-total(s,i,1)));
 result.forEach(r=>{if(r)s.players[r>0?0:1].score++;});
 s.lastRound={round:s.round,result};
 s.log.push('Round '+s.round+' concluso · '+s.players[0].score+' – '+s.players[1].score);
 if(s.round===MAX_ROUNDS||s.players.some(p=>p.score>=TARGET)){
   s.over=true;s.winner=Math.sign(s.players[0].score-s.players[1].score);return true;
 }
 s.round++;s.first=1-s.first;s.active=s.first;s.ended=[false,false];
 // A new signal cycle begins with empty nodes.
 s.nodes=NODES.map(()=>[[],[]]);s.players.forEach(p=>{p.energy=2;draw(p,2);});
 s.log.push('Round '+s.round+' · '+(s.active===0?'Tocca a te.':'Turno avversario.'));return true;
}
function utility(s,p){let u=0;for(let i=0;i<3;i++){let d=total(s,i,p)-total(s,i,1-p);u+=Math.sign(d)*4+Math.max(-5,Math.min(5,d))*.45;}return u}
export function chooseAi(s,random=Math.random){
 const moves=legal(s,1);if(!moves.length)return null;
 if(s.difficulty==='easy')return moves[Math.floor(random()*moves.length)];
 const rated=moves.map(m=>{const t=clone(s),c=t.players[1].hand.find(x=>x.uid===m.uid);play(t,1,m.uid,m.node);let val=utility(t,1)+t.players[1].energy*.55+(c.effect==='draw'?.3:0);
 if(s.difficulty==='hard'){const further=legal(t,1);val=Math.max(val,...further.map(n=>{const u=clone(t);play(u,1,n.uid,n.node);return utility(u,1)+u.players[1].energy*.55}));}
 return {...m,val:val+random()*.08};}).sort((a,b)=>b.val-a.val);return rated[0];
}
