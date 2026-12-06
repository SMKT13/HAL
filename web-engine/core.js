(function(root){
'use strict';
const finite=x=>typeof x==='number'&&Number.isFinite(x);
const value=x=>x===null||x===undefined||(typeof x==='string'&&!x.trim())?null:(Number.isFinite(Number(x))?Number(x):null);
const validDate=s=>{if(typeof s!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(s))return false;const d=new Date(s+'T00:00:00Z');return Number.isFinite(d.getTime())&&d.toISOString().slice(0,10)===s;};
function validate(legs){
 if(!Array.isArray(legs)||!legs.length)throw Error('Add at least one long futures or put position.');
 for(const l of legs){
  if(!['FUT','PE'].includes(l.type)||!validDate(l.expiry))throw Error('Check the contract type and expiry date.');
  if(!Number.isInteger(l.lots)||l.lots<=0||l.lots>10000)throw Error('Lots must be a positive whole number.');
  if(!Number.isInteger(l.lotSize)||l.lotSize<=0||l.lotSize>100000)throw Error('Enter the verified units per lot for every leg.');
  if(!finite(l.entry)||l.entry<=0||l.entry>10000000)throw Error('Enter a positive entry price or premium.');
  if(l.type==='PE'&&(!finite(l.strike)||l.strike<=0))throw Error('Enter a positive put strike.');
  if(l.manual!==null&&(!finite(l.manual)||l.manual<0))throw Error('Manual marks cannot be negative.');
 }
 return legs;
}
// Preserve legacy saved marks, but never value expired unreconciled legs or zero futures.
// HAL is an NSE single-stock derivative, not an index derivative.
// Normal session cutoff only; special exchange sessions may need an override.
// NSE/FAOP/74467 (effective 2026-08-03); NSE/FAOP/77356 (2026-12-07).
const expiryTime=d=>{
 if(!validDate(d))return NaN;
 const close=d>='2026-12-07'?'15:45:00':d>='2026-08-03'?'15:40:00':'15:30:00';
 return Date.parse(d+'T'+close+'+05:30');
};
// Provider quote and last-trade clocks are separate. Retrieval time is
// not evidence of a trade. Never price an ambiguous listed contract.
function quoteUsable(q,now){
 const provider=Date.parse(q?.quote_as_of),trade=Date.parse(q?.last_trade_at);
 return Number.isFinite(provider)&&Number.isFinite(trade)&&provider>0&&trade>0&&
 provider<=now&&trade<=now&&trade<=provider+60000&&now-provider<=180000&&now-trade<=300000;
}
function mark(leg,snapshot,now=Date.now()){
 if(!Number.isFinite(now)||!Number.isFinite(expiryTime(leg.expiry))||expiryTime(leg.expiry)<now)return {price:null,source:'Expired or invalid contract; reconcile actual close'};
 if(leg.type==='FUT'&&leg.manual===0)return {price:null,source:'Manual futures mark must be positive'};
 let quote=null,lot=null,kind='Unavailable',stamp=null,contract=null,chainFailed=false;
 if(leg.type==='FUT'){
  const candidates=(snapshot?.futures||[]).filter(x=>x.expiry===leg.expiry);if(candidates.length>1)return {price:null,source:'Ambiguous futures contract'};const c=candidates[0];contract=c?.quote;quote=c?.quote?.last_price;lot=c?.lot_size;stamp=c?.quote?.quote_as_of;
 }else {
  const chain=snapshot?.option_expiry===leg.expiry?snapshot:snapshot?.chains?.[leg.expiry];
  chainFailed=Boolean(chain?.chain_error);
  const candidates=(chain?.option_rows||[]).filter(x=>x.strike===leg.strike);if(candidates.length>1)return {price:null,source:'Ambiguous put contract'};const c=candidates[0]?.put;contract=c?.quote||c;quote=c?.quote?c.quote.last_price:c?.ltp;lot=c?.lot_size;stamp=c?.quote?.quote_as_of??null;
 }
 if(finite(lot)&&lot!==leg.lotSize)return {price:null,source:'Lot size differs from the listed contract',mismatch:true};
 if(finite(leg.manual))return {price:leg.manual,source:'Manual mark',stamp:leg.manualAt||null,contract};
 if(leg.type==='PE'&&snapshot?.markMode==='bid') {quote=contract?.bid;kind='Indicative bid';}else kind='Upstox LTP';
 if(!finite(lot)||lot!==leg.lotSize)return {price:null,source:'Exact listed lot size unavailable'};
 if(chainFailed||snapshot?.researchUnavailable||snapshot?.failedExpiries?.includes(leg.expiry))return {price:null,source:'Contract refresh needs review'};
 if(!quoteUsable(contract,now))return {price:null,source:'Contract quote or trade time unavailable or stale',stamp,contract};
 if(finite(quote)&&quote>0)return {price:quote,source:kind,stamp,contract};
 return {price:null,source:kind};
}
function mtm(legs,snapshot,now=Date.now()){
 const rows=legs.map(l=>{const m=mark(l,snapshot,now);return {...l,...m,pnl:finite(m.price)?(m.price-l.entry)*l.lots*l.lotSize:null};});
 const complete=rows.length>0&&rows.every(x=>finite(x.pnl));
 return {rows,complete,total:complete?rows.reduce((sum,l)=>sum+l.pnl,0):null};
}
function payoff(legs,spot){
 validate(legs);if(!finite(spot)||spot<0)throw Error('Enter a non-negative settlement price.');
 if(new Set(legs.map(l=>l.expiry)).size!==1)throw Error('Mixed expiries: a single-expiry payoff would be misleading.');
 return legs.reduce((sum,l)=>sum+(l.type==='FUT'?spot-l.entry:Math.max(l.strike-spot,0)-l.entry)*l.lots*l.lotSize,0);
}
function lotFor(leg,snapshot){
 if(!leg||!validDate(leg.expiry)||snapshot?.researchUnavailable||snapshot?.failedExpiries?.includes(leg.expiry))return null;
 let lot;
 if(leg.type==='FUT'){
  const rows=(snapshot?.futures||[]).filter(c=>c.expiry===leg.expiry);
  if(rows.length!==1)return null;
  lot=rows[0].lot_size;
 }else if(leg.type==='PE'){
  const chain=snapshot?.option_expiry===leg.expiry?snapshot:snapshot?.chains?.[leg.expiry];
  if(!chain||chain.chain_error)return null;
  const rows=(chain.option_rows||[]).filter(c=>c.strike===leg.strike);
  if(rows.length!==1)return null;
  lot=rows[0].put?.lot_size;
 }else return null;
 return Number.isInteger(lot)&&lot>0&&lot<=100000?lot:null;
}
function freshness(snapshot,now=Date.now()){
 if(!snapshot)return 'No quote yet';
 // An HTTP quote update does not prove the exchange recorded a recent trade.
 const times=[snapshot.spot?.quote_as_of,snapshot.spot?.last_trade_at].map(t=>typeof t==='string'&&t.trim()?Date.parse(t):NaN);
 if(times.some(t=>!Number.isFinite(t)||t<=0))return 'Provider time unavailable';
 if(times.some(t=>t>now+60000))return 'Check device/provider clock';
 return times.some(t=>now-t>120000)?'Older market quote':'Recent market quote';
}
const api={finite,value,validDate,expiryTime,validate,mark,mtm,payoff,lotFor,freshness};
if(typeof module!=='undefined'&&typeof require==='function')module.exports=api;root.HALCore=api;
})(typeof globalThis!=='undefined'?globalThis:this);
