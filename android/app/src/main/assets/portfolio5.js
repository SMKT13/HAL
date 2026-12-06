/* HAL Desk 5 — read-only independent P&L and recovery attribution.
 * Never treats missing/expired marks as zero. Does not post trades, change books,
 * move funding cash or infer gains required from future trading decisions. */
(function(root){'use strict';
const E=typeof module==='object'?require('./engine4.js'):root.HAL4Engine;
const H=typeof module==='object'?require('./history5.js'):root.HAL5History;
const finite=x=>typeof x==='number'&&Number.isFinite(x);
function cents(v){if(!finite(v))throw Error('Invalid financial amount');return Math.sign(v)*Math.round((Math.abs(v)+Number.EPSILON)*100);}
function rupees(v){if(!Number.isSafeInteger(v))throw Error('Financial amount exceeds safe precision');return v/100;}
function audit(book,valuation){
 const b=E.validateBook(book),v=valuation||E.ledger(b),history=H.totals(b);
 const journal=b.journal.filter(j=>j.kind==='close'),
  completedLots=journal.reduce((n,j)=>n+j.leg.lots,0),
  historyRecords=b.history?.records||[];
 const errors=[],rows=[];let rawOpenSum=0;
 if(!v||!Array.isArray(v.rows)||v.rows.length!==b.legs.length)
  errors.push('Incomplete portfolio leg valuation rows');
 if(!finite(v?.realized)||Math.abs(v.realized-history.realized)>.005)errors.push('Recorded realized P&L does not reconcile');
 if(!finite(v?.charges)||Math.abs(v.charges-history.charges)>.005)errors.push('Recorded charges do not reconcile');
 const valued=Array.isArray(v?.rows)&&v.rows.length===b.legs.length;
 if(valued)for(let i=0;i<b.legs.length;i++){
  const leg=b.legs[i],r=v.rows[i],qty=leg.lots*leg.lotSize;
  if(!r||r.leg?.id!==leg.id||r.units!==qty){errors.push('Open leg quantity or identity mismatch');continue;}
  const mark=finite(r.mark?.price)?r.mark.price:null;
  const rawPnl=mark===null?null:(mark-leg.entry)*qty;
  const expected=rawPnl===null?null:rupees(cents(rawPnl));
  if(rawPnl!==null)rawOpenSum+=rawPnl;
  if(mark!==null&&(mark<0||leg.type==='FUT'&&mark===0))errors.push('Invalid open contract mark');
  if((expected===null)!==(r.pnl===null)||expected!==null&&(!finite(r.pnl)||Math.abs(expected-r.pnl)>.005))
   errors.push('Open-leg mark/P&L mismatch');
  const expired=r.mark?.status==='expired_unreconciled';
  rows.push({id:leg.id,type:leg.type,expiry:leg.expiry,units:qty,entry:leg.entry,
   mark,markSource:r.mark?.source||'Unavailable',markStatus:r.mark?.status||'unavailable',
   openPnl:expected,expiredUnreconciled:expired});
 }
 const allMarked=valued&&rows.length===b.legs.length&&rows.every(r=>finite(r.openPnl));
 let computedOpen=null;
 if(allMarked)computedOpen=rupees(cents(rawOpenSum));
 if(v.complete!==allMarked)errors.push('Basket completion flag disagrees with per-leg marks');
 if(allMarked&&(!finite(v.open)||Math.abs(v.open-computedOpen)>.005))
  errors.push('Basket open P&L does not reconcile');
 if(!allMarked&&v.open!==null)errors.push('Incomplete basket wrongly contains an open P&L total');
 const recordedRealized=rupees(cents(history.realized)),
  recordedCharges=rupees(cents(history.charges)),
  bookedNet=rupees(cents(recordedRealized)-cents(recordedCharges)),
  expectedNet=allMarked?rupees(cents(bookedNet)+cents(computedOpen)):null;
 if(allMarked&&(!finite(v.net)||Math.abs(v.net-expectedNet)>.005))
  errors.push('Lifetime net P&L does not reconcile');
 if(!allMarked&&v.net!==null)errors.push('Lifetime net must be missing when an open leg is unpriced');
 const consistent=errors.length===0,complete=consistent&&allMarked;
 return {consistent,complete,errors,rows:consistent?rows:[],
  open:complete?computedOpen:null,realizedGross:consistent?recordedRealized:null,
  recordedCharges:consistent?recordedCharges:null,
  bookedNet:consistent?bookedNet:null,
  net:complete?expectedNet:null,
  indicativeShortfall:complete?Math.max(0,-expectedNet):null,
  bookedRecoveryRequirement:consistent?Math.max(0,-bookedNet):null,
  unpricedLegs:consistent?rows.filter(r=>r.openPnl===null).map(r=>r.id):[],
  expiredUnreconciled:consistent?rows.filter(r=>r.expiredUnreconciled).map(r=>r.id):[],
  completedLots,completedCloseRecords:journal.length,historyRecordCount:historyRecords.length,
  realizedByType:consistent?history.byType:null,unallocatedLegacyGross:consistent?history.legacyGross:null,
  chargesAsOf:b.history?.charges?.asOf||null,
  markQuality:!consistent?'unverifiable':!b.legs.length?'no open positions':!complete?'incomplete':v.manual?'manual':v.stale?'stale':'provider',
  settlementCash:b.journal.filter(j=>j.kind==='settlement').reduce((n,j)=>n+j.amount,0),
  fundingCash:b.journal.filter(j=>j.kind==='funding').reduce((n,j)=>n+j.amount,0),
  notes:[
   'Booked recovery requirement equals recorded charges minus gross realized P&L, floored at zero; it does not forecast any future trade.',
   'Lifetime net and indicative shortfall are withheld if any open leg is unpriced, expired-unreconciled or inconsistent.',
   'Manual and stale marks make complete totals indicative rather than broker-certified.',
   'Completed settlement and funding cash are reported separately, not added to trading P&L.',
   'A cumulative lifetime charge statement includes fees through its stated coverage date; later fees are added once by the existing ledger.'
  ]};
}
// Manual, broker-reconciled trading-session review for the legacy saved book.
// The quantity identity is opening + today's buys = ending + today's closes.
// Lifetime entry basis cancels from the overnight portion. No cash movements
// enter the result, and no missing prior settlement/fees are treated as zero.
function sessionInventory(book,now=Date.now()){
 const b=E.validateBook(book),day=E.istDate(now),groups=new Map(),errors=[];
 const excluded=new Set(b.history?.excludedJournalIds||[]);
 const identity=l=>JSON.stringify([l.type,l.expiry,l.strike??null,l.lotSize,l.entry,l.instrumentKey||null,l.openedDate||null]);
 const add=(l,closed,j)=>{
  const signature=identity(l),prior=groups.get(l.id);
  if(prior&&prior.identity!==signature){errors.push('Entry or contract identity changed for '+l.id+'. Reconcile the executions separately.');return;}
  const g=prior||{id:l.id,identity:signature,type:l.type,expiry:l.expiry,strike:l.strike,entry:l.entry,lotSize:l.lotSize,instrumentKey:l.instrumentKey,openedDate:l.openedDate||null,openLots:0,closedLots:0,closes:[]};
  if(closed){g.closedLots+=l.lots;g.closes.push({id:j.id,lots:l.lots,exit:j.exit,fees:j.fees});}
  else g.openLots+=l.lots;
  groups.set(l.id,g);
 };
 for(const l of b.legs)add(l,false);
 for(const j of b.journal.filter(j=>j.kind==='close'&&j.date===day)){
  if(excluded.has(j.id))errors.push('Today has a reconciled imported close; review that statement separately.');
  else add(j.leg,true,j);
 }
 if((b.history?.records||[]).some(r=>r.date===day))errors.push('Imported historical closes dated today require separate reconciliation.');
 if((b.legacy?.journal||[]).some(j=>j.kind==='close'&&j.date===day))errors.push('Legacy aggregate closes dated today lack exact execution details.');
 if(b.journal.some(j=>j.date>day&&['close','fee'].includes(j.kind)))errors.push('Future-dated transaction or fee needs correction.');
 const fees=b.journal.filter(j=>j.date===day&&['close','fee'].includes(j.kind));
 const recordedFees=rupees(fees.reduce((n,j)=>n+cents(j.kind==='close'?j.fees:j.amount),0));
 const rows=[...groups.values()].sort((a,b)=>a.id.localeCompare(b.id));
 for(const g of rows){
  if(g.openedDate>day)errors.push('A recorded opening date is in the future.');
  g.suggestedOpeningLots=g.openedDate?g.openedDate===day?0:g.openLots+g.closedLots:null;
 }
 // Exact data binding, rather than a short hash. Exclude live/manual marks and
 // unrelated funding, but invalidate review on economic changes to saved legs,
 // today's fees/executions, or imported/legacy history.
 const signature=JSON.stringify([day,rows,fees.map(j=>[j.id,j.kind,j.date,j.fees??j.amount]),b.history||null,b.legacy||null]);
 return {day,rows,recordedFees,signature,errors};
}
function prepareSession(book,input,now=Date.now()){
 const inventory=sessionInventory(book,now);
 if(inventory.errors.length)throw Error(inventory.errors.join(' '));
 if(!input||input.confirmed!==true)throw Error('Confirm the opening inventory, actual executions and complete charges against broker records.');
 const prior=input.priorDate;
 if(!E.validDate(prior)||prior>=inventory.day)throw Error('Enter the actual preceding trading-session date.');
 if(!finite(input.charges)||input.charges<0||input.charges>1e12)throw Error('Enter actual total session charges, including explicit zero only if confirmed.');
 if(cents(input.charges)<cents(inventory.recordedFees))throw Error('Session charges cannot be less than the itemised charges recorded today.');
 if(!Array.isArray(input.rows)||input.rows.length!==inventory.rows.length||new Set(input.rows.map(r=>r.id)).size!==input.rows.length)throw Error('Review all session inventory rows.');
 const rows=inventory.rows.map(g=>{
  const x=input.rows.find(r=>r.id===g.id);
  if(!x||!Number.isInteger(x.openingLots)||x.openingLots<0||x.openingLots>g.openLots+g.closedLots)throw Error('Opening lots must be a whole number within the reconciled inventory.');
  if(g.suggestedOpeningLots!==null&&x.openingLots!==g.suggestedOpeningLots)throw Error('Opening lots contradict the recorded execution date. Correct the saved leg before reconciliation.');
  if(g.openedDate&&g.openedDate<inventory.day&&g.openedDate>prior)throw Error('Recorded opening date lies between the supplied prior session and today. Check the trading-session date.');
  if(x.openingLots&&(!finite(x.priorMark)||x.priorMark<0||x.priorMark>1e7||g.type==='FUT'&&x.priorMark===0||g.expiry<=prior))throw Error('Enter the exact prior-session close/settlement for every overnight lot; reconcile expired contracts.');
  return {id:g.id,openingLots:x.openingLots,priorMark:x.openingLots?x.priorMark:null};
 });
 return {day:inventory.day,priorDate:prior,charges:rupees(cents(input.charges)),confirmed:true,rows,signature:inventory.signature};
}
function sessionPnl(book,market,review,now=Date.now()){
 const fail=reason=>({complete:false,net:null,reason});
 try{
  if(!review)return fail('Reconcile opening lots, prior-session marks and all session charges.');
  const inventory=sessionInventory(book,now);
  if(review.day!==inventory.day||review.signature!==inventory.signature)return fail('Session or saved transactions changed. Reconcile the session again.');
  const checked=prepareSession(book,review,now);
  if(market?.failure)return fail('Market refresh needs review.');
  const b=E.validateBook(book),m=E.normalizeMarket(market||{});
  let ending=0,closed=0,opening=0;const rows=[];
  for(const g of inventory.rows){
   const x=checked.rows.find(r=>r.id===g.id);
   let mark=null,openGross=0;
   if(g.openLots){
    const l=b.legs.find(l=>l.id===g.id);
    if(l.manual!=null)return fail('Clear manual marks before using dated provider prices for session P&L.');
    const q=E.resolveMark(l,m,{now,markMode:'ltp'});
    if(!finite(q.price)||g.type==='FUT'&&q.price<=0||!E.quoteQuality(q.quote,{now,requireFresh:true,requireTrade:true}).valid||E.istDate(Date.parse(q.quoteAt))!==inventory.day||E.istDate(Date.parse(q.tradeAt))!==inventory.day)return fail('A current-session verified REST trade mark is required for every open contract.');
    mark=q.price;openGross=(mark-g.entry)*g.openLots*g.lotSize;
   }
   const closeGross=g.closes.reduce((n,j)=>n+(j.exit-g.entry)*j.lots*g.lotSize,0);
   const startGross=x.openingLots?(x.priorMark-g.entry)*x.openingLots*g.lotSize:0;
   ending+=openGross;closed+=closeGross;opening+=startGross;
   rows.push({id:g.id,openingLots:x.openingLots,boughtLots:g.openLots+g.closedLots-x.openingLots,closedLots:g.closedLots,remainingLots:g.openLots,priorMark:x.priorMark,mark,gross:rupees(cents(openGross+closeGross-startGross))});
  }
  const gross=rupees(cents(ending+closed-opening));
  return {complete:true,day:checked.day,priorDate:checked.priorDate,gross,charges:checked.charges,net:rupees(cents(gross)-cents(checked.charges)),rows};
 }catch(error){return fail(error.message||'Session reconciliation unavailable.');}
}
const api={audit,sessionInventory,prepareSession,sessionPnl};
if(typeof module==='object'&&module.exports)module.exports=api;
root.HAL5Portfolio=api;
})(typeof globalThis!=='undefined'?globalThis:this);
