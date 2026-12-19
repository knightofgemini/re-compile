import {LIBRARY,CARD_BY_ID,DECKS,DECK_BY_ID} from './cards.js';
export {LIBRARY,DECKS,DECK_BY_ID};
export const NODES=Object.freeze([
 Object.freeze({name:'Iris',subtitle:'Gateway',icon:'◉'}),
 Object.freeze({name:'Nexus',subtitle:'Core',icon:'⬡'}),
 Object.freeze({name:'Halo',subtitle:'Relay',icon:'◎'})
]);
export const RULES=Object.freeze({energy:3,handLimit:7,startingHand:4,roundDraw:2,maxCards:3,maxRounds:6,target:10,version:2});
export const MAX_CARDS=RULES.maxCards,MAX_ROUNDS=RULES.maxRounds,TARGET=RULES.target,MAX_ENERGY=RULES.energy;
const clone=x=>JSON.parse(JSON.stringify(x));
const playerOk=p=>p===0||p===1;
function chooseDeck(id){return Object.hasOwn(DECK_BY_ID,id)?DECK_BY_ID[id]:DECK_BY_ID.balanced;}
export function buildDeck(random=Math.random,deckId='balanced',player=0){
 const preset=chooseDeck(deckId);
 const cards=preset.cards.map((id,i)=>({...CARD_BY_ID[id],basePower:CARD_BY_ID[id].power,shield:false,uid:'p'+player+'-'+i}));
 for(let i=cards.length-1;i>0;i--){const j=Math.floor(random()*(i+1));[cards[i],cards[j]]=[cards[j],cards[i]];}
 return cards;
}
function draw(p,n){let count=0;while(n--&&p.deck.length&&p.hand.length<RULES.handLimit){p.hand.push(p.deck.pop());count++;}return count;}
function label(p){return p===0?'Tu':'IA';}
function record(s,type,message,details={}){s.log.push(message);s.events.push({type,round:s.round,revision:s.revision,...details,message});}
function emptyNodes(){return NODES.map(()=>[[],[]]);}
export function createGame(difficulty='normal',random=Math.random,deckIds=['balanced','balanced']){
 if(!['easy','normal','hard'].includes(difficulty))difficulty='normal';
 const players=[0,1].map(p=>{const deckId=chooseDeck(deckIds?.[p]).id;return {energy:MAX_ENERGY,score:0,hand:[],deck:buildDeck(random,deckId,p),discard:[],deckId};});
 players.forEach(p=>draw(p,RULES.startingHand));
 const s={schemaVersion:RULES.version,revision:0,players,nodes:emptyNodes(),round:1,active:0,first:0,ended:[false,false],winner:null,over:false,difficulty,log:[],events:[],lastRound:null};
 record(s,'roundStart','Round 1 · Tocca a te.',{first:0});return s;
}
export function total(s,node,p){return s.nodes[node][p].reduce((a,c)=>a+c.power,0);}
function availableTargets(c,lane,p){
 const side=c.effect?.side;
 if(!side)return [null];
 let units=side==='enemy'?lane[1-p]:lane[p];
 if(side==='ally-unshielded')units=units.filter(x=>!x.shield);
 if(side==='ally-weakened')units=units.filter(x=>x.power<x.basePower);
 return units.length?units.map(x=>x.uid):[null];
}
export function legal(s,p){
 if(!playerOk(p)||s.over||s.active!==p||s.ended[p])return [];
 return s.players[p].hand.flatMap(c=>c.cost<=s.players[p].energy?s.nodes.flatMap((lane,node)=>
 lane[p].length<MAX_CARDS?availableTargets(c,lane,p).map(targetUid=>({uid:c.uid,node,targetUid})):[]):[]);
}
function damage(c,amount){if(c.shield){c.shield=false;return c.name+': Scudo assorbito';}const before=c.power;c.power=Math.max(0,c.power-amount);return c.name+': −'+(before-c.power)+' potenza';}
function resolveEffect(s,p,c,lane,target,preTotal){
 const effect=c.effect;if(!effect)return [];
 const own=lane[p],enemy=lane[1-p],changes=[],amount=effect.amount??0;
 switch(effect.type){
  case 'boostAll': own.forEach(x=>{x.power+=amount;changes.push(x.name+': +'+amount+' potenza');});break;
  case 'boostOne': if(target){target.power+=amount;changes.push(target.name+': +'+amount+' potenza');}break;
  case 'comeback': if(preTotal[1-p]>preTotal[p]){c.power+=amount;changes.push(c.name+': +'+amount+' potenza');}break;
  case 'firstUnit': if(!own.length){c.power+=amount;changes.push(c.name+': +'+amount+' potenza');}break;
  case 'shieldSelf': c.shield=true;changes.push(c.name+': Scudo');break;
  case 'shieldOne': {const unit=target??c;unit.shield=true;changes.push(unit.name+': Scudo');break;}
  case 'restoreOne': if(target){const before=target.power;target.power=Math.min(target.basePower,target.power+amount);changes.push(target.name+': +'+(target.power-before)+' potenza recuperata');}break;
  case 'draw': {const count=draw(s.players[p],amount);changes.push(label(p)+': '+count+' carte pescate');break;}
  case 'damageOne': if(target)changes.push(damage(target,amount));break;
  case 'damageAll': enemy.forEach(x=>changes.push(damage(x,amount)));break;
  case 'stripShields': enemy.filter(x=>x.shield).forEach(x=>{x.shield=false;changes.push(x.name+': Scudo rimosso');});break;
  case 'mirror': if(enemy.length){c.power+=amount;changes.push(c.name+': +'+amount+' potenza');}break;
  default: throw Error('Effetto non riconosciuto: '+effect.type);
 }
 return changes;
}
export function play(s,p,uid,node,targetUid=null){
 if(!legal(s,p).some(m=>m.uid===uid&&m.node===node&&m.targetUid===targetUid))return false;
 const player=s.players[p],i=player.hand.findIndex(c=>c.uid===uid),c=player.hand.splice(i,1)[0],lane=s.nodes[node];
 const target=targetUid===null?null:lane.flat().find(x=>x.uid===targetUid);
 const preTotal=[total(s,node,0),total(s,node,1)];
 player.energy-=c.cost;
 const changes=resolveEffect(s,p,c,lane,target,preTotal);
 lane[p].push(c);s.revision++;
 record(s,'play',label(p)+' · '+c.name+' → '+NODES[node].name+(changes.length?' · '+changes.join('; '):''),{
  player:p,cardUid:c.uid,cardId:c.id,node,targetUid,changes
 });
 if(!s.ended[1-p])s.active=1-p;
 return true;
}
export function endTurn(s,p){
 if(!playerOk(p)||s.over||s.active!==p||s.ended[p])return false;
 s.revision++;s.ended[p]=true;record(s,'pass',label(p)+' · passa il round',{player:p});
 if(!s.ended[1-p]){s.active=1-p;return true;}
 const totals=s.nodes.map((_,i)=>[total(s,i,0),total(s,i,1)]);
 const result=totals.map(([a,b])=>Math.sign(a-b));
 result.forEach(r=>{if(r)s.players[r>0?0:1].score++;});
 s.lastRound={round:s.round,result,totals,scores:s.players.map(x=>x.score)};
 record(s,'roundEnd','Round '+s.round+' concluso · '+s.players[0].score+' – '+s.players[1].score,{result,totals,scores:s.lastRound.scores});
 if(s.round===MAX_ROUNDS||s.players.some(p=>p.score>=TARGET)){
  s.over=true;s.winner=Math.sign(s.players[0].score-s.players[1].score);
  record(s,'gameEnd','Partita conclusa',{winner:s.winner});return true;
 }
 for(const lane of s.nodes)for(const p of [0,1])s.players[p].discard.push(...lane[p]);
 s.round++;s.first=1-s.first;s.active=s.first;s.ended=[false,false];s.nodes=emptyNodes();
 s.players.forEach(p=>{p.energy=MAX_ENERGY;draw(p,RULES.roundDraw);});
 record(s,'roundStart','Round '+s.round+' · '+(s.active===0?'Tocca a te.':'Turno avversario.'),{first:s.first});return true;
}
/** Pure authoritative command transition. A stale or illegal input never changes the original state. */
export function applyCommand(state,command){
 if(!command||command.expectedRevision!==state.revision)return {ok:false,error:'STALE_REVISION',state};
 if(!playerOk(command.player))return {ok:false,error:'INVALID_PLAYER',state};
 const next=clone(state);
 const ok=command.type==='play'?play(next,command.player,command.uid,command.node,command.targetUid??null):
 command.type==='endTurn'?endTurn(next,command.player):false;
 return ok?{ok:true,state:next}:{ok:false,error:'ILLEGAL_ACTION',state};
}
/** Safe per-player projection; private deck order and rival hand are excluded. */
export function publicView(state,p){
 if(!playerOk(p))throw Error('Invalid viewer');
 const {players,...rest}=clone(state);
 return {...rest,players:players.map((x,i)=>({energy:x.energy,score:x.score,deckId:x.deckId,handCount:x.hand.length,deckCount:x.deck.length,
  discard:x.discard,...(i===p?{hand:x.hand}:{})}))};
}
function utility(s,p){let u=0;for(let i=0;i<3;i++){const d=total(s,i,p)-total(s,i,1-p);u+=Math.sign(d)*4+Math.max(-6,Math.min(6,d))*.45;}return u}
export function chooseAi(s,random=Math.random,p=1){
 const moves=legal(s,p);if(!moves.length)return null;
 if(s.difficulty==='easy')return moves[Math.floor(random()*moves.length)];
 // Evaluate only known cards, not the contents of the opponent's hand or the next draw.
 const originalIds=new Set(s.players[p].hand.map(c=>c.uid));
 const searchState={...s,events:[],log:[]};
 const rated=moves.map(m=>{
  const t=clone(searchState),c=t.players[p].hand.find(x=>x.uid===m.uid);
  play(t,p,m.uid,m.node,m.targetUid);
  const evalState=x=>utility(x,p)+x.players[p].energy*.55+(x.players[p].hand.length-s.players[p].hand.length)*.13;
  let val=evalState(t)+(c.effect?.type==='draw'?.25:0);
  if(s.difficulty==='hard'){
   // Plan a potential next action, without treating it as an actual turn.
   const planning={...t,active:p};
   const further=legal(planning,p).filter(n=>originalIds.has(n.uid));
   // Bounded one-step lookahead; drawn cards are not inspected.
   for(const n of further){const u=clone(planning);play(u,p,n.uid,n.node,n.targetUid);val=Math.max(val,evalState(u));}
  }
  return {...m,val:val+random()*.08};
 }).sort((a,b)=>b.val-a.val);
 const {uid,node,targetUid}=rated[0];return {uid,node,targetUid};
}
