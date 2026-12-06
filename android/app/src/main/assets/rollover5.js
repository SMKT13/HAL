/* HAL Desk 5 — a conditional, read-only listed-futures rollover comparison.
 * Neither a rollover order nor a broker cash/margin estimate. Exact saved
 * contract, distinct later expiry and two timely REST bid/ask quotes required. */
(function(root){'use strict';
const E=typeof module==='object'&&module.exports?require('./engine4.js'):root.HAL4Engine;
const finite=x=>typeof x==='number'&&Number.isFinite(x);
function compare(book,market,params={},now=Date.now()){
 const b=E.validateBook(book),m=E.normalizeMarket(market);
 if(!finite(now))throw Error('Invalid model time');
 const leg=b.legs.find(l=>l.id===params.legId);
 if(!leg||leg.type!=='FUT')throw Error('Choose an open recorded HAL futures leg');
 if(E.expiryTime(leg.expiry)<now)throw Error('Reconcile expired futures before considering a replacement');
 const target=m.contracts.find(c=>c.instrumentKey===params.targetInstrumentKey&&c.type==='FUT');
 if(!target||!target.instrumentKey)throw Error('Select an exactly listed later futures contract');
 if(target.expiry<=leg.expiry||E.expiryTime(target.expiry)<=now)
  throw Error('A rollover replacement must have a later unexpired expiry');
 if(target.lotSize!==leg.lotSize)
  throw Error('Replacement contract lot size differs from the saved actual futures leg');
 const current=E.matchContract(leg,m);
 if(current.error||!current.contract)throw Error('Verify the exact saved current futures contract: '+current.error);
 if(current.contract.instrumentKey===target.instrumentKey)throw Error('Choose a distinct later futures instrument');
 if((m.contractConflicts||[]).some(k=>[current.contract.instrumentKey,target.instrumentKey].includes(k)))
  throw Error('Conflicting instrument metadata; no rollover preview can be trusted');
 const oldQ=m.quotes[current.contract.instrumentKey],nextQ=m.quotes[target.instrumentKey];
 const qa=E.quoteQuality(oldQ,{now,requireFresh:true,requireTrade:true}),
  qb=E.quoteQuality(nextQ,{now,requireFresh:true,requireTrade:true});
 if(!qa.valid||!qb.valid)throw Error('Fresh REST quotes for both exact contracts required: '+[...qa.reasons,...qb.reasons].join('; '));
 if(![oldQ?.bid,oldQ?.ask,nextQ?.bid,nextQ?.ask].every(finite)||
    oldQ.bid<=0||oldQ.ask<=0||nextQ.bid<=0||nextQ.ask<=0||
    oldQ.ask<oldQ.bid||nextQ.ask<nextQ.bid)
  throw Error('Current bid/ask depth is invalid or unavailable for one of the futures');
 const exitFees=params.exitFees??0,newFees=params.newFees??0,slippage=params.slippagePerUnit??0;
 if(![exitFees,newFees,slippage].every(v=>finite(v)&&v>=0))
  throw Error('Enter non-negative fees and slippage');
 if(slippage>=oldQ.bid)throw Error('Assumed sell slippage would make the exit price invalid');
 const qty=leg.lots*leg.lotSize;
 if(!Number.isSafeInteger(qty)||qty<=0)throw Error('Invalid exact lot quantity');
 const sellPrice=oldQ.bid-slippage,buyPrice=nextQ.ask+slippage;
 const closeGross=(sellPrice-leg.entry)*qty,closeNet=closeGross-exitFees;
 const observedSpread=nextQ.price-oldQ.price,executionSpread=buyPrice-sellPrice;
 const putThroughTarget=b.legs.filter(l=>l.type==='PE'&&l.expiry>=target.expiry)
  .reduce((n,l)=>n+l.lots*l.lotSize,0);
 const warnings=[];
 if(!finite(oldQ.bidQty)||oldQ.bidQty<qty)
  warnings.push('Current futures best-bid quantity is missing or smaller than the proposed close quantity; actual fill could differ.');
 if(!finite(nextQ.askQty)||nextQ.askQty<qty)
  warnings.push('Later futures best-ask quantity is missing or smaller than the proposed buy quantity; actual fill could differ.');
 if(putThroughTarget<qty)
  warnings.push((qty-putThroughTarget)+' of '+qty+' newly dated futures units lack matching long-put quantity through '+target.expiry+'. This does not forecast actual delta-equivalent protection.');
 if(b.legs.filter(l=>l.type==='FUT').length>1)
  warnings.push('Other futures legs also consume put coverage; this simple comparison cannot allocate overlapping hedges.');
 const result={
  complete:true,kind:'Read-only hypothetical rollover quote comparison',
  current:{id:leg.id,expiry:leg.expiry,entry:leg.entry,instrumentKey:current.contract.instrumentKey,
   bid:oldQ.bid,ask:oldQ.ask,quoteAt:oldQ.quoteAt,tradeAt:oldQ.tradeAt},
  replacement:{expiry:target.expiry,instrumentKey:target.instrumentKey,bid:nextQ.bid,ask:nextQ.ask,
   quoteAt:nextQ.quoteAt,tradeAt:nextQ.tradeAt},
  lots:leg.lots,units:qty,verifiedLotSize:leg.lotSize,
  assumedClosePrice:sellPrice,assumedNewEntryPrice:buyPrice,
  conditionalCloseGross:closeGross,conditionalCloseNetBeforePriorFees:closeNet,
  assumedNewFees:newFees,assumedExitFees:exitFees,totalAdditionalFees:exitFees+newFees,
  observedLastTradeSpread:observedSpread,
  assumedExecutableSpreadPerUnit:executionSpread,
  totalReferenceSpreadPoints:executionSpread,
  rollSpreadAcrossUnits:executionSpread*qty,
  newFuturesNotionalReference:buyPrice*qty,
  putUnitsHeldThroughNewExpiry:putThroughTarget,
  minimumUncoveredNewUnits:Math.max(0,qty-putThroughTarget),
  brokerFundingRequired:null,actualMarginCash:null,physicalSettlementCash:null,
  warnings,assumptions:[
   'Bid-side closing and ask-side opening are hypothetical; the user has not placed or executed an order.',
   'The futures price spread is NOT cash paid to roll; the new futures notional is exposure, NOT a deposit.',
   'Fees and slippage are supplied additional assumptions. Previously recorded lifetime charges are not recomputed here.',
   'Future daily variation margin, total broker margin, open/close tax and physical-delivery cash obligations remain unknown.',
   'Putting up a new later-dated future does not automatically extend existing protective puts.',
   'This is not a hedge replacement or forecast of future prices.'
  ]
 };
 return result;
}
// Multi-leg rollover uses the existing long FUT/PE book model. No short or
// call positions are coerced into protective exposure.
function replacementRows(book,market,requests,now){
 const b=E.validateBook(book),m=E.normalizeMarket(market);
 if(!Array.isArray(requests)||!requests.length||requests.length>2||new Set(requests.map(r=>r.legId)).size!==requests.length)throw Error('Choose one or two distinct saved rollover legs.');
 if(m.failure)throw Error('Market refresh needs review before selecting replacement contracts.');
 const rows=requests.map(p=>{
  const old=b.legs.find(l=>l.id===p.legId),target=m.contracts.find(c=>c.instrumentKey===p.targetInstrumentKey);
  if(!old||!target||old.type!==target.type||target.expiry<=old.expiry||target.lotSize!==old.lotSize||E.expiryTime(target.expiry)<=now)throw Error('Select an exact later listed replacement with matching type and lot size.');
  if(!Number.isInteger(p.lots)||p.lots<1||p.lots>old.lots)throw Error('Rollover lots exceed the saved open quantity.');
  const match=E.matchContract({...old,instrumentKey:target.instrumentKey,expiry:target.expiry,strike:target.strike},m);
  if(match.error)throw Error('Verify exact replacement contract: '+match.error);
  if(![p.exitFees,p.newFees].every(v=>finite(v)&&v>=0&&v<=1e10))throw Error('Specify explicit non-negative charges for every close and opening.');
  return {p,old,target};
 });
 return {b,m,rows};
}
function coverage(legs){
 // Allocate longer-dated puts first to longer-dated futures. Each unit of
 // nominal protection is consumed once; no delta or guaranteed floor claim.
 const puts=legs.filter(l=>l.type==='PE').map(l=>({expiry:l.expiry,remaining:E.units(l)})).sort((a,b)=>b.expiry.localeCompare(a.expiry));
 const rows=legs.filter(l=>l.type==='FUT').sort((a,b)=>b.expiry.localeCompare(a.expiry)).map(l=>{
  let uncovered=E.units(l);
  for(const p of puts)if(p.expiry>=l.expiry){const used=Math.min(uncovered,p.remaining);uncovered-=used;p.remaining-=used;}
  return {id:l.id,expiry:l.expiry,units:E.units(l),uncovered};
 });
 return {futureUnits:rows.reduce((n,r)=>n+r.units,0),uncoveredUnits:rows.reduce((n,r)=>n+r.uncovered,0),rows};
}
function compareBundle(book,market,requests,now=Date.now()){
 const {b,m,rows}=replacementRows(book,market,requests,now),marks=[],warnings=[],remaining=b.legs.map(l=>({...l}));
 let gross=0,fees=0,closeFees=0,netPutPremium=0,futuresSpread=0;
 const results=rows.map(({p,old,target},i)=>{
  if(E.expiryTime(old.expiry)<now)throw Error('Reconcile expired contracts before a hypothetical rollover.');
  const match=E.matchContract(old,m);if(match.error)throw Error('Verify exact current contract: '+match.error);
  const a=m.quotes[match.contract.instrumentKey],z=m.quotes[target.instrumentKey];
  for(const q of [a,z]){
   if(!E.quoteQuality(q,{now,requireFresh:true,requireTrade:true}).valid)throw Error('Fresh verified REST quotes for every rollover contract required.');
   if(![q.bid,q.ask].every(finite)||q.bid<=0||q.ask<q.bid)throw Error('Valid positive bid/ask required.');
   marks.push(Date.parse(q.quoteAt));
  }
  const slip=p.slippagePerUnit;if(!finite(slip)||slip<0||slip>=a.bid)throw Error('Invalid per-unit slippage.');
  const qty=p.lots*old.lotSize,sell=a.bid-slip,buy=z.ask+slip,closeGross=(sell-old.entry)*qty;
  gross+=closeGross;fees+=p.exitFees+p.newFees;closeFees+=p.exitFees;
  if(old.type==='PE')netPutPremium+=(buy-sell)*qty;else futuresSpread+=(buy-sell)*qty;
  if(!finite(a.bidQty)||a.bidQty<qty||!finite(z.askQty)||z.askQty<qty)warnings.push(old.type+' '+old.expiry+': displayed depth may not fill all '+qty+' units.');
  remaining.find(l=>l.id===old.id).lots-=p.lots;
  remaining.push({...old,id:'preview-'+i,instrumentKey:target.instrumentKey,expiry:target.expiry,strike:target.strike??null,lots:p.lots,entry:buy,manual:null,manualAt:null});
  return {type:old.type,from:old.expiry,to:target.expiry,oldStrike:old.strike,newStrike:target.strike,units:qty,sell,buy,closeGross,fees:p.exitFees+p.newFees};
 });
 if(Math.max(...marks)-Math.min(...marks)>60000)throw Error('Rollover quote timestamps differ by more than 60 seconds. Refresh all contracts.');
 const before=coverage(b.legs.filter(l=>E.expiryTime(l.expiry)>=now)),after=coverage(remaining.filter(l=>l.lots>0&&E.expiryTime(l.expiry)>=now));
 return {rows:results,gross,conditionalCloseNet:gross-closeFees,totalFees:fees,netPutPremium,futuresSpread,before,after,warnings,actualMargin:null};
}
// Record only actual, broker-completed executions. Never consume a preview
// as a fill. Close and open records are linked by a unique group ID and saved
// as one book transaction by the caller, or not at all.
function recordBundle(book,market,requests,{id,date,confirmed}={},now=Date.now()){
 if(confirmed!==true)throw Error('Confirm all actual completed executions and charges.');
 if(!E.validDate(date)||date>E.istDate(now)||typeof id!=='string'||!/^roll-[a-zA-Z0-9-]{1,60}$/.test(id))throw Error('Invalid completed rollover date or identifier.');
 const {b,rows}=replacementRows(book,market,requests,now);
 if(b.journal.some(j=>j.id.startsWith(id+'/'))||b.legs.some(l=>l.id.startsWith(id+'/')))throw Error('Duplicate rollover group.');
 let next=b;
 rows.forEach(({p,old,target},i)=>{
  if(date>old.expiry||!finite(p.exit)||p.exit<0||p.exit>1e7||old.type==='FUT'&&p.exit===0||!finite(p.entry)||p.entry<=0||p.entry>1e7)throw Error('Enter actual completed exit and new entry prices, dated no later than the old expiry.');
  const link=id+'/'+i;
  next=E.closeLeg(next,old.id,p.lots,p.exit,p.exitFees,date,{id:link+'/close',now,note:'Linked rollover '+id});
  next.legs.push(E.validateLeg({id:link+'/open',type:old.type,expiry:target.expiry,strike:target.strike??null,lotSize:target.lotSize,lots:p.lots,entry:p.entry,instrumentKey:target.instrumentKey,rolloverGroup:id,openedDate:date}));
  next=E.recordCash(next,'fee',p.newFees,date,'Linked rollover '+id+' opening charges',{id:link+'/fee',now});
 });
 return E.validateBook(next);
}
const api={compare,compareBundle,recordBundle,coverage};
if(typeof module==='object'&&module.exports)module.exports=api;
root.HAL5Rollover=api;
})(typeof globalThis!=='undefined'?globalThis:this);
