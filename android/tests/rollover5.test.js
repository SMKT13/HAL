'use strict';
const test=require('node:test'),A=require('node:assert/strict');
const E=require('../app/src/main/assets/engine4.js'),R=require('../app/src/main/assets/rollover5.js');
const now=Date.parse('2026-11-15T09:00:00Z'),at=new Date(now-15000).toISOString();
const leg={id:'f',type:'FUT',expiry:'2026-11-23',lots:2,lotSize:150,entry:4927.35,instrumentKey:'F1'};
const put={id:'p',type:'PE',expiry:'2026-11-23',strike:4500,lots:2,lotSize:150,entry:50,instrumentKey:'P1'};
const book=()=>({...E.emptyBook(),legs:[{...leg},{...put}]});
const quote=(p,bid,ask)=>({price:p,bid,ask,bidQty:300,askQty:300,quoteAt:at,tradeAt:at,retrievedAt:at,source:'REST'});
const market=()=>({spot:quote(4900,4899,4901),contracts:[
 {type:'FUT',instrumentKey:'F1',expiry:'2026-11-23',lotSize:150},
 {type:'FUT',instrumentKey:'F2',expiry:'2026-12-29',lotSize:150}],
 quotes:{F1:quote(5000,4999,5001),F2:quote(5030,5029,5031)}});
const params=()=>({legId:'f',targetInstrumentKey:'F2',exitFees:150,newFees:200,slippagePerUnit:1});
const near=(a,b)=>A.ok(Math.abs(a-b)<.001,a+' vs '+b);
test('quantity, bid-close, ask-open and fees are kept separate from actual booked history',()=>{
 const p=R.compare(book(),market(),params(),now);
 A.equal(p.units,300);A.equal(p.assumedClosePrice,4998);
 A.equal(p.assumedNewEntryPrice,5032);
 near(p.conditionalCloseGross,(4998-4927.35)*300);
 near(p.conditionalCloseNetBeforePriorFees,p.conditionalCloseGross-150);
 A.equal(p.totalAdditionalFees,350);
 A.equal(p.rollSpreadAcrossUnits,34*300);
 A.equal(p.newFuturesNotionalReference,5032*300);
 A.equal(p.brokerFundingRequired,null);
});
test('earlier-expiring put cannot be relabeled as December protection',()=>{
 const p=R.compare(book(),market(),params(),now);
 A.equal(p.putUnitsHeldThroughNewExpiry,0);
 A.equal(p.minimumUncoveredNewUnits,300);
 A.match(p.warnings.join(' '),/300 of 300/);
});
test('unexpired, matched later puts appear only as quantity not guaranteed risk floor',()=>{
 const b=book();b.legs[1].expiry='2026-12-29';
 const p=R.compare(b,market(),params(),now);
 A.equal(p.putUnitsHeldThroughNewExpiry,300);
 A.equal(p.minimumUncoveredNewUnits,0);
});
test('same expiry or earlier expiry not a rollover',()=>{
 const m=market();A.throws(()=>R.compare(book(),m,{...params(),targetInstrumentKey:'F1'},now),/later/);
 A.throws(()=>R.compare(book(),m,{...params(),targetInstrumentKey:'missing'},now),/listed later/);
});
test('expired saved future cannot be silently rolled',()=>A.throws(()=>R.compare(book(),market(),params(),Date.parse('2026-11-24T09:00:00Z')),/Reconcile expired/));
test('wrong replacement lot size cannot pretend to cover the same unit count',()=>{
 const m=market();m.contracts[1].lotSize=125;
 A.throws(()=>R.compare(book(),m,params(),now),/lot size/);
});
test('unverified or cached provider observations cannot become a rollover fill',()=>{
 const m=market();m.quotes.F2.source='CACHE';A.throws(()=>R.compare(book(),m,params(),now),/Fresh REST/);
 const n=market();n.quotes.F2.quoteAt=null;A.throws(()=>R.compare(book(),n,params(),now),/Fresh REST/);
});
test('quote and depth constraints are refused or explicitly warned',()=>{
 const m=market();m.quotes.F1.bid=null;A.throws(()=>R.compare(book(),m,params(),now),/bid\/ask/);
 const n=market();n.quotes.F2.askQty=10;const p=R.compare(book(),n,params(),now);
 A.match(p.warnings.join(' '),/smaller than/);
});
test('negative fees or assumed slippage cannot create a fake fill',()=>{
 A.throws(()=>R.compare(book(),market(),{...params(),slippagePerUnit:-1},now),/non-negative/);
 A.throws(()=>R.compare(book(),market(),{...params(),exitFees:-5},now),/non-negative/);
 A.throws(()=>R.compare(book(),market(),{...params(),slippagePerUnit:6000},now),/exit price/);
});
test('conflicting contract specification fails even if manual saved mark exists',()=>{
 const m=market();m.contractConflicts=['F1'];
 A.throws(()=>R.compare(book(),m,params(),now),/Conflicting/);
});
test('rollover comparison cannot edit real saved positions or provider quotes',()=>{
 const b=book(),m=market(),prior=JSON.stringify([b,m]);
 R.compare(b,m,params(),now);
 A.equal(JSON.stringify([b,m]),prior);
});
test('no cash or automatic trade is implied by futures spread',()=>{
 const p=R.compare(book(),market(),params(),now);
 A.equal(p.actualMarginCash,null);A.equal(p.physicalSettlementCash,null);
 A.match(p.assumptions.join(' '),/NOT cash paid to roll/);
});

const bundleMarket=()=>{const m=market();m.contracts.push(
 {type:'PE',instrumentKey:'P1',expiry:'2026-11-23',strike:4500,lotSize:150},
 {type:'PE',instrumentKey:'P2',expiry:'2026-12-29',strike:4400,lotSize:150});
 m.quotes.P1=quote(30,29,31);m.quotes.P2=quote(40,39,41);return m;};
const bundleRequests=()=>[
 {...params(),lots:2,exit:4998,entry:5032},
 {legId:'p',targetInstrumentKey:'P2',lots:2,exitFees:50,newFees:60,slippagePerUnit:1,exit:28,entry:42}];
test('combined rollover models separate premium and futures spread, without double-allocating protection',()=>{
 const b=book(),m=bundleMarket(),before=JSON.stringify([b,m]);
 const result=R.compareBundle(b,m,bundleRequests(),now);
 A.equal(result.rows.length,2);A.equal(result.netPutPremium,14*300);A.equal(result.futuresSpread,34*300);
 near(result.gross,(4998-4927.35)*300+(28-50)*300);
 near(result.conditionalCloseNet,result.gross-200);
 A.equal(result.totalFees,460);A.equal(result.before.uncoveredUnits,0);A.equal(result.after.uncoveredUnits,0);
 const futureOnly=R.compareBundle(b,m,[bundleRequests()[0]],now);
 A.equal(futureOnly.after.uncoveredUnits,300);
 const more={...b,legs:[...b.legs,{...leg,id:'second'}]};
 A.equal(R.coverage(more.legs).uncoveredUnits,300);
 A.equal(JSON.stringify([b,m]),before);
});
test('linked rollover records only broker-confirmed actual prices, separate opening fees, and partial quantities',()=>{
 const b=book(),m=bundleMarket(),before=JSON.stringify(b),requests=bundleRequests();
 requests[0].lots=1;requests[0].exit=4990;requests[0].entry=5040;
 const meta={id:'roll-fixture',date:'2026-11-15',confirmed:true};
 A.throws(()=>R.recordBundle(b,m,requests,{...meta,confirmed:false},now),/Confirm/);
 const next=R.recordBundle(b,m,requests,meta,now);
 A.equal(JSON.stringify(b),before);A.equal(next.journal.length,4);
 A.equal(next.legs.find(l=>l.id==='f').lots,1);
 const f=next.legs.find(l=>l.id==='roll-fixture/0/open');
 A.equal(f.entry,5040);A.equal(f.openedDate,meta.date);
 A.equal(next.legs.find(l=>l.id==='roll-fixture/1/open').strike,4400);
 A.equal(next.journal.find(j=>j.id==='roll-fixture/0/close').exit,4990);
 A.equal(next.journal.find(j=>j.id==='roll-fixture/0/fee').amount,200);
 A.equal(E.ledger(next,{}, {now}).charges,460);
 A.throws(()=>R.recordBundle(next,m,requests,meta,now));
});
test('invalid second replacement blocks entire rollover without altering original records',()=>{
 const b=book(),before=JSON.stringify(b),m=bundleMarket(),requests=bundleRequests();
 requests[1].lots=3;
 A.throws(()=>R.recordBundle(b,m,requests,{id:'roll-reject',date:'2026-11-15',confirmed:true},now),/lots exceed/);
 A.equal(JSON.stringify(b),before);
 const q=bundleRequests();q[1].newFees=null;
 A.throws(()=>R.compareBundle(b,m,q,now),/charges/);
 m.contractConflicts=['P2'];
 A.throws(()=>R.compareBundle(b,m,bundleRequests(),now),/replacement contract/);
});
