'use strict';
const test=require('node:test'),A=require('node:assert/strict');
const R=require('../app/src/main/assets/risk5.js');
const near=(x,y)=>A.ok(Math.abs(x-y)<1e-6, x+' vs '+y);
const F={type:'FUT',expiry:'2026-12-29',lots:2,lotSize:150,entry:4927.35};
const P={type:'PE',expiry:'2026-11-23',lots:1,lotSize:150,strike:4500,entry:38.9};
const P2={...P,strike:4400,entry:24.1};
test('strict expiry date validation',()=>{A.equal(R.validDate('2026-11-23'),true);A.equal(R.validDate('2026-02-30'),false);A.equal(R.validDate('2026-11-2x'),false);});
test('Android real book lots converted to units',()=>A.equal(R.validateLeg(F).quantity,300));
test('mismatch between explicit quantity and lots rejected',()=>A.throws(()=>R.validateLeg({...F,quantity:150}),/mismatch/));
test('single-expiry futures hypothetical settlement',()=>near(R.expiryPayoff([F],5000,'2026-12-29'),21795));
test('mixed expiry single-price calculation refused',()=>A.throws(()=>R.expiryPayoff([F,P],4500,'2026-12-29'),/mixed expiry/));
test('coverage with both puts before expiry',()=>A.deepEqual(R.protectionCoverage([F,P,P2],'2026-11-23'),{futures:300,puts:300,covered:300,uncovered:0,ratio:1}));
test('November puts cannot cover December futures',()=>A.deepEqual(R.protectionCoverage([F,P,P2],'2026-11-24'),{futures:300,puts:0,covered:0,uncovered:300,ratio:0}));
test('timeline discloses gap after first option expiry',()=>{const t=R.protectionTimeline([F,P,P2],'2026-11-15');A.equal(t[0].uncovered,0);A.equal(t[1].onDate,'2026-11-24');A.equal(t[1].uncovered,300);});
test('separate option and futures settlement scenario',()=>{
 const r=R.settlementScenario([F,P,P2],{spotAtExpiry:{'2026-11-23':4300},futureAtExpiry:{'2026-12-29':5000},charges:100});
 A.equal(r.complete,true);near(r.total,57245);A.equal(r.rows.length,3);
});
test('missing early option settlement refuses basket total',()=>{
 const r=R.settlementScenario([F,P],{futureAtExpiry:{'2026-12-29':5000}});
 A.equal(r.complete,false);A.equal(r.total,null);A.match(r.errors[0],/2026-11-23/);
});
test('missing futures settlement refuses basket total',()=>{
 const r=R.settlementScenario([F,P],{spotAtExpiry:{'2026-11-23':4200}});
 A.equal(r.complete,false);A.equal(r.total,null);
});
test('negative option settlement and negative charges rejected',()=>{
 A.equal(R.settlementScenario([P],{spotAtExpiry:{'2026-11-23':-1}}).complete,false);
 A.throws(()=>R.settlementScenario([P],{charges:-1}),/charges/);
});
test('incremental risk uses current marks, not entries',()=>near(R.incrementalRisk({currentMarks:[100,25],scenarioMarks:[90,40],quantities:[300,150],sides:['long','long']}),-750));
test('explicit zero mark is valid',()=>near(R.incrementalRisk({currentMarks:[0],scenarioMarks:[5],quantities:[150],sides:['long']}),750));
test('missing mark cannot become zero',()=>A.throws(()=>R.incrementalRisk({currentMarks:[null],scenarioMarks:[5],quantities:[150],sides:['long']}),/mark/));
test('lifetime scenario includes booked realized and costs once',()=>{
 const hypothetical=R.settlementScenario([F,P,P2],{spotAtExpiry:{'2026-11-23':4300},futureAtExpiry:{'2026-12-29':5000},charges:100});
 near(R.lifetimeNet(hypothetical,-15000,34720.5),7524.5);
 A.equal(R.lifetimeNet({complete:false,total:null},-15000,34720.5),null);
 A.equal(R.lifetimeNet(hypothetical,null,34720.5),null);
});
test('dates before valuation date rejected',()=>A.throws(()=>R.protectionCoverage([F], '2026-11-14','2026-11-15'),/before/));

test('signed common expiry payoff bounds handle short futures and naked calls',()=>{
 const f={...F,id:'f',side:'SELL'},c={id:'c',type:'CE',side:'SELL',expiry:F.expiry,lots:1,lotSize:150,strike:5000,entry:60};
 const [g]=R.signedExpiryGroups([f,c],'2026-12-04');
 A.equal(g.lossUnbounded,true);A.equal(g.minimum,null);A.equal(g.maxLoss,null);A.equal(g.tailSlope,-450);
 near(g.maximum,F.entry*300+9000);
 const [covered]=R.signedExpiryGroups([{...f,side:'BUY',lots:1},c],'2026-12-04');
 A.equal(covered.lossUnbounded,false);A.equal(covered.gainUnbounded,false);near(covered.maximum,(5000-F.entry+60)*150);
 const [protectedGroup]=R.signedExpiryGroups([{...F,id:'f'}, {...P,id:'p',expiry:F.expiry,lots:2}],'2026-12-04');
 near(protectedGroup.maxLoss,(F.entry-P.strike+P.entry)*300);
 A.equal(protectedGroup.gainUnbounded,true);
});
test('signed expiry stress includes all sides and keeps dates separate',()=>{
 const all=[{...F,id:'f',side:'SELL'},{...P,id:'p',side:'SELL'}, {...P,id:'c',type:'CE',side:'BUY',expiry:F.expiry}];
 const groups=R.signedExpiryGroups(all,'2026-11-01');
 A.equal(groups.length,2);
 const rows=R.signedExpiryStress(groups[1],5000);
 A.equal(rows.length,7);near(rows[0].settlement,4000);near(rows[3].gross,(F.entry-5000)*300+(5000-P.strike-P.entry)*150);
 const expired=R.signedExpiryGroups(all,'2026-12-04')[0];
 A.equal(expired.available,false);A.throws(()=>R.signedExpiryStress(expired,4500),/active expiry/);
 A.throws(()=>R.signedExpiryGroups([{...F,id:'f',side:'unknown'}],'2026-12-04'),/side/);
 A.throws(()=>R.signedExpiryGroups([{...F,id:'f'},{...F,id:'f'}],'2026-12-04'),/duplicate/);
 A.throws(()=>R.signedExpiryStress(groups[1],0),/positive/);
});

test('signed dated scenario separates futures and underlying on the same expiry and across dates',()=>{
 const shortF={...F,id:'f',side:'SELL'},call={id:'c',type:'CE',side:'BUY',expiry:F.expiry,lots:1,lotSize:150,strike:5000,entry:60},shortPut={...P,id:'p',side:'SELL'};
 const groups=R.signedExpiryGroups([shortF,call,shortPut],'2026-11-01');
 const legs=groups.flatMap(g=>g.legs);
 const scenario=R.settlementScenario(legs,{futureAtExpiry:{[F.expiry]:5000},spotAtExpiry:{[F.expiry]:5100,[P.expiry]:4300}});
 A.equal(scenario.complete,true);
 near(scenario.total,-39960);
 A.equal(R.settlementScenario(legs,{futureAtExpiry:{[F.expiry]:5000},spotAtExpiry:{[P.expiry]:4300}}).total,null);
 A.equal(R.settlementScenario(legs,{futureAtExpiry:{[F.expiry]:0},spotAtExpiry:{[F.expiry]:5100,[P.expiry]:4300}}).total,null);
 A.equal(R.settlementScenario(legs,{futureAtExpiry:{[F.expiry]:5000},spotAtExpiry:{[F.expiry]:0,[P.expiry]:4300}}).complete,true);
});
