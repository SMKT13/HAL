'use strict';
const test=require('node:test'),A=require('node:assert/strict');
const E=require('../app/src/main/assets/engine4.js'),P=require('../app/src/main/assets/portfolio5.js');
const now=Date.parse('2026-11-15T06:00:00Z');
const f=(manual=5000)=>({id:'f',type:'FUT',expiry:'2026-12-29',lots:2,lotSize:150,entry:4927.35,manual,manualAt:'2026-11-15T05:55:00Z'});
const put=(manual=20)=>({id:'p',type:'PE',expiry:'2026-11-23',strike:4500,lots:1,lotSize:150,entry:38.9,manual,manualAt:'2026-11-15T05:55:00Z'});
const book=()=>({...E.emptyBook(),legs:[f(),put()]});
const valuation=b=>E.ledger(b,{}, {now});
const near=(x,y)=>A.ok(Math.abs(x-y)<.005,x+' != '+y);
test('per-leg P&L, lifetime and recovery reconcile in units, not lots',()=>{
 const b=book();const result=P.audit(b,valuation(b));
 A.equal(result.consistent,true);A.equal(result.complete,true);
 near(result.open,(5000-4927.35)*300+(20-38.9)*150);
 near(result.net,result.open);A.equal(result.rows[0].units,300);
 A.equal(result.markQuality,'manual');
});
test('recorded losses and costs define booked recovery requirement',()=>{
 const b=book();
 b.journal=[{id:'closed-oct',kind:'close',date:'2026-10-27',
 leg:{id:'oct',type:'PE',expiry:'2026-10-27',strike:4500,lots:1,lotSize:150,entry:57.4},
 exit:.3,fees:100},{id:'fee2',kind:'fee',date:'2026-10-27',amount:50}];
 const result=P.audit(b,valuation(b));
 near(result.realizedGross,-8565);near(result.recordedCharges,150);
 near(result.bookedRecoveryRequirement,8715);near(result.net,result.open-8715);
});
test('cumulative lifetime charges do not double-count older fees and do include later fees',()=>{
 const H=require('../app/src/main/assets/history5.js');
 const b=book();
 b.journal=[{id:'oct-put',kind:'close',date:'2026-10-27',
 leg:{id:'oct',type:'PE',expiry:'2026-10-27',strike:4500,lots:1,lotSize:150,entry:57.4},
 exit:.3,fees:100},{id:'oct-fee',kind:'fee',date:'2026-10-28',amount:25},
 {id:'later-fee',kind:'fee',date:'2026-11-10',amount:200}];
 const withCharges=H.setCharges(b,{amount:34720.5,asOf:'2026-11-01',source:'Synthetic cumulative HAL ledger'},true);
 const r=P.audit(withCharges,valuation(withCharges));
 A.equal(r.consistent,true);near(r.recordedCharges,34920.5);
 near(r.realizedGross,-8565);
 near(r.bookedRecoveryRequirement,43485.5);
 A.equal(r.chargesAsOf,'2026-11-01');
});
test('missing leg mark withholds basket and live shortfall but retains booked net',()=>{
 const b=book();b.legs[1].manual=null;
 const result=P.audit(b,valuation(b));
 A.equal(result.complete,false);A.equal(result.net,null);A.equal(result.indicativeShortfall,null);
 A.equal(result.bookedNet,0);A.deepEqual(result.unpricedLegs,['p']);
});
test('unreconciled expired option cannot become a zero-price position',()=>{
 const b=book();b.legs[1].expiry='2026-10-27';
 const result=P.audit(b,valuation(b));
 A.equal(result.net,null);A.deepEqual(result.expiredUnreconciled,['p']);
});
test('deliberately corrupted ledger P&L is detected and not shown',()=>{
 const b=book(),v=valuation(b);v.open+=1500;
 const result=P.audit(b,v);
 A.equal(result.consistent,false);A.equal(result.net,null);
 A.match(result.errors.join(' '),/Basket open/);
});
test('a wrong quantity or mark P&L cannot produce a consistent total',()=>{
 const b=book(),v=valuation(b);v.rows[0].units=150;
 const result=P.audit(b,v);A.equal(result.consistent,false);
 A.match(result.errors.join(' '),/quantity/);
});
test('cash funding and settlements never become realized P&L',()=>{
 const b=book();b.journal=[{id:'money',kind:'funding',date:'2026-11-10',amount:20000},
 {id:'mtm',kind:'settlement',date:'2026-11-11',amount:-2500}];
 const r=P.audit(b,valuation(b));
 A.equal(r.fundingCash,20000);A.equal(r.settlementCash,-2500);
 A.equal(r.realizedGross,0);
});
test('partial future close counts closed quantity and leaves original open units',()=>{
 const initial=book();
 const b=E.closeLeg(initial,'f',1,5100,20,'2026-11-14',{now,id:'partial'});
 const result=P.audit(b,valuation(b));
 A.equal(result.consistent,true);A.equal(result.completedLots,1);
 A.equal(result.rows.find(x=>x.id==='f').units,150);
 near(result.realizedGross,(5100-4927.35)*150);
 A.equal(initial.legs[0].lots,2);
});
test('aggregate half-paise mark differences do not trigger a false ledger conflict',()=>{
 const b={...E.emptyBook(),legs:[
  {id:'a',type:'PE',expiry:'2026-11-23',strike:100,lots:1,lotSize:1,entry:100.005,manual:100.01},
  {id:'b',type:'PE',expiry:'2026-11-23',strike:100,lots:1,lotSize:1,entry:100.005,manual:100.01}
 ]};
 const v=valuation(b),r=P.audit(b,v);
 A.equal(r.consistent,true);A.equal(r.complete,true);
 near(r.open,.01);
});
test('no open book has zero net, not fabricated open positions',()=>{
 const b=E.emptyBook(),r=P.audit(b,valuation(b));
 A.equal(r.complete,true);A.equal(r.net,0);
 A.equal(r.rows.length,0);
});

const sessionDay='2026-11-16',priorDay='2026-11-13',sessionNow=Date.parse(sessionDay+'T11:00:00+05:30');
function sessionFixture(){
 const f0={...f(null),manualAt:null,instrumentKey:'F'},p0={...put(null),manualAt:null,instrumentKey:'P'};
 let b={...E.emptyBook(),legs:[f0,p0]};
 b=E.closeLeg(b,'f',1,5050,100,sessionDay,{now:sessionNow,id:'session-close'});
 b=E.recordCash(b,'fee',25,sessionDay,'',{now:sessionNow});
 b=E.recordCash(b,'settlement',20000,sessionDay,'',{now:sessionNow});
 b=E.recordCash(b,'funding',50000,sessionDay,'',{now:sessionNow});
 const at=new Date(sessionNow-1000).toISOString(),q=price=>({price,quoteAt:at,tradeAt:at,retrievedAt:at,source:'REST'});
 const market={contracts:[{...f0},{...p0}],quotes:{F:q(5100),P:q(25)}};
 const input={priorDate:priorDay,confirmed:true,charges:150,rows:[{id:'f',openingLots:2,priorMark:5000},{id:'p',openingLots:0,priorMark:null}]};
 return {b,market,input};
}
test("session review uses overnight settlement basis, today's new trades, partial closes and exact actual costs",()=>{
 const {b,market,input}=sessionFixture(),before=JSON.stringify(b);
 const review=P.prepareSession(b,input,sessionNow),v=P.sessionPnl(b,market,review,sessionNow);
 A.equal(v.complete,true, v.reason);near(v.gross,(5100-5000)*150+(5050-5000)*150+(25-38.9)*150);
 near(v.net,v.gross-150);near(v.charges,150);
 A.equal(v.rows.find(r=>r.id==='f').closedLots,1);
 A.equal(v.rows.find(r=>r.id==='p').boughtLots,1);
 A.equal(JSON.stringify(b),before);
});
test('session review rejects missing consent, unknown or insufficient charges and impossible opening quantities',()=>{
 const {b,input}=sessionFixture();
 for(const patch of [{confirmed:false},{charges:null},{charges:124},{priorDate:sessionDay},{rows:[{id:'f',openingLots:3,priorMark:5000},input.rows[1]]},{rows:[{id:'f',openingLots:2,priorMark:null},input.rows[1]]}]){
  A.throws(()=>P.prepareSession(b,{...input,...patch},sessionNow));
 }
});
test('session review withholds stale, manual, wrong-day and changed-book valuations',()=>{
 const {b,market,input}=sessionFixture(),review=P.prepareSession(b,input,sessionNow);
 A.equal(P.sessionPnl(b,market,null,sessionNow).net,null);
 A.equal(P.sessionPnl(b,market,review,sessionNow+E.DAY).net,null);
 A.equal(P.sessionPnl(b,market,review,sessionNow+121000).net,null);
 A.equal(P.sessionPnl(b,{...market,failure:'market_integrity_review'},review,sessionNow).net,null);
 const manual={...b,legs:b.legs.map(l=>({...l,manual:1}))};
 A.equal(P.sessionPnl(manual,market,review,sessionNow).net,null);
 const changed={...b,legs:b.legs.map(l=>({...l,entry:l.entry+1}))};
 A.equal(P.sessionPnl(changed,market,review,sessionNow).net,null);
});
test('fully closed same-day put with explicit zero overnight lots needs no live mark',()=>{
 const p={...put(null),manualAt:null};
 const b=E.closeLeg({...E.emptyBook(),legs:[p]},'p',1,50,10,sessionDay,{now:sessionNow,id:'done'});
 const review=P.prepareSession(b,{priorDate:priorDay,confirmed:true,charges:10,rows:[{id:'p',openingLots:0,priorMark:null}]},sessionNow);
 const v=P.sessionPnl(b,{},review,sessionNow);A.equal(v.complete,true,v.reason);near(v.net,(50-38.9)*150-10);
});

test('recorded opening dates prefill carried lots and prevent contradictory session inventory',()=>{
 const {b,market,input}=sessionFixture();
 b.legs.find(l=>l.id==='f').openedDate='2026-11-10';
 b.journal.find(j=>j.id==='session-close').leg.openedDate='2026-11-10';
 b.legs.find(l=>l.id==='p').openedDate=sessionDay;
 const inv=P.sessionInventory(b,sessionNow);
 A.deepEqual(inv.rows.map(r=>r.suggestedOpeningLots),[2,0]);
 const review=P.prepareSession(b,input,sessionNow);
 A.equal(P.sessionPnl(b,market,review,sessionNow).complete,true);
 A.throws(()=>P.prepareSession(b,{...input,rows:[{id:'f',openingLots:1,priorMark:5000},input.rows[1]]},sessionNow),/contradict/);
 A.throws(()=>E.closeLeg(b,'p',1,25,10,'2026-11-13',{now:sessionNow}),/precedes/);
 A.throws(()=>E.validateBook({...b,legs:b.legs.map(l=>({...l,openedDate:'2027-01-01'}))}),/opening date/);
});

test('portfolio audit retains imported settlement cash without changing realized totals',()=>{
 const b={...E.emptyBook(),legacy:{realized:0,costs:0,journal:[{id:'old',kind:'settlement',amount:250,date:'2026-10-01'}]},journal:[{id:'new',kind:'settlement',amount:-40,date:'2026-11-10'},{id:'charge',kind:'fee',amount:7,date:'2026-11-10'}]};
 const r=P.audit(b,valuation(b));A.equal(r.consistent,true);A.equal(r.settlementCash,210);A.equal(r.realizedGross,0);A.equal(r.net,-7);
});
