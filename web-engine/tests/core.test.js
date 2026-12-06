const assert=require('node:assert/strict');
const C=require('../core.js');
const f={type:'FUT',expiry:'2026-10-27',lots:2,lotSize:100,entry:5124.9,strike:null,manual:null};
const p1={type:'PE',expiry:'2026-10-27',lots:1,lotSize:100,entry:24.1,strike:4300,manual:null};
const p2={type:'PE',expiry:'2026-10-27',lots:1,lotSize:100,entry:57.4,strike:4500,manual:null};
const clocks={quote_as_of:'2026-10-15T10:00:00Z',last_trade_at:'2026-10-15T10:00:00Z'};
const fixture={spot:{last_price:5000,quote_as_of:'2026-10-15T10:00:00Z',last_trade_at:'2026-10-15T10:00:00Z'},futures:[{expiry:'2026-10-27',lot_size:100,quote:{last_price:5000,...clocks}}],option_expiry:'2026-10-27',option_rows:[{strike:4300,put:{ltp:13.2,lot_size:100,quote:{last_price:13.2,...clocks}}},{strike:4500,put:{ltp:37.15,lot_size:100,quote:{last_price:37.15,...clocks}}}]};
const valuationTime=Date.parse('2026-10-15T10:00:30Z');
const mark=(l,s)=>C.mark(l,s,valuationTime),mtm=(l,s)=>C.mtm(l,s,valuationTime);
let n=0;function test(name,fn){fn();n++;console.log('PASS '+name);}
const near=(a,b)=>assert.ok(Math.abs(a-b)<0.000001,`${a} != ${b}`);
test('Known 3-leg P&L uses per-leg quantities',()=>near(mtm([f,p1,p2],fixture).total,-28095));
test('Missing mark does not become zero',()=>assert.equal(mtm([f,p1,p2],{...fixture,option_rows:[]}).total,null));
test('Expiry mismatch never reuses a different chain',()=>assert.equal(mark({...p1,expiry:'2026-11-24'},fixture).price,null));
test('Exact put strike required',()=>assert.equal(mark({...p1,strike:4400},fixture).price,null));
test('Manual zero mark is valid',()=>assert.equal(mark({...p1,manual:0},fixture).price,0));
test('Lot mismatch blocks automatic P&L',()=>assert.equal(mark({...p1,lotSize:150},fixture).price,null));
test('Single-expiry downside payoff',()=>near(C.payoff([f,p1,p2],4000),-153130));
test('Single-expiry upside payoff',()=>near(C.payoff([f,p1,p2],5500),66870));
test('Mixed-expiry scenario is rejected',()=>assert.throws(()=>C.payoff([f,{...p1,expiry:'2026-11-24'}],4000),/Mixed expiries/));
test('Negative manual mark rejected',()=>assert.throws(()=>C.validate([{...f,manual:-1}])));
test('Zero lots rejected',()=>assert.throws(()=>C.validate([{...f,lots:0}])));
test('Fractional lots rejected',()=>assert.throws(()=>C.validate([{...f,lots:0.5}])));
test('Invalid date rejected',()=>assert.throws(()=>C.validate([{...f,expiry:'2026-02-30'}])));
test('Invalid month rejected',()=>assert.throws(()=>C.validate([{...f,expiry:'2026-99-30'}])));
test('Blank number is not zero',()=>assert.equal(C.value(''),null));
test('Whitespace-only number is not zero',()=>assert.equal(C.value('   \t'),null));
test('Older quote labelled stale',()=>assert.equal(C.freshness(fixture,Date.parse('2026-10-15T11:00:00Z')),'Older market quote'));
test('Recent quote uses provider and trade time',()=>assert.equal(C.freshness(fixture,Date.parse('2026-10-15T10:00:30Z')),'Recent market quote'));
test('Unknown timestamps are not fresh',()=>assert.equal(C.freshness({spot:{}}),'Provider time unavailable'));
test('Missing last trade cannot masquerade as a fresh quote',()=>assert.equal(C.freshness({...fixture,spot:{...fixture.spot,last_trade_at:null}},Date.parse('2026-10-15T10:00:30Z')),'Provider time unavailable'));
test('Missing quote timestamp blocks freshness',()=>assert.equal(C.freshness({...fixture,spot:{...fixture.spot,quote_as_of:null}},Date.parse('2026-10-15T10:00:30Z')),'Provider time unavailable'));
test('Older last trade prevents fresh quote label',()=>assert.equal(C.freshness({...fixture,spot:{...fixture.spot,last_trade_at:'2026-10-15T09:00:00Z'}},Date.parse('2026-10-15T10:00:30Z')),'Older market quote'));
test('Future timestamp flags clock error',()=>assert.equal(C.freshness(fixture,Date.parse('2026-10-14T10:00:00Z')),'Check device/provider clock'));
test('Options lot lookup is exact expiry',()=>assert.equal(C.lotFor({...p1,expiry:'2026-11-24'},fixture),null));
test('Zero provider LTP is not a usable mark',()=>assert.equal(mark(f,{futures:[{expiry:f.expiry,lot_size:100,quote:{last_price:0}}]}).price,null));
test('Expired contract with manual or provider mark stays unavailable',()=>{const t=Date.parse('2026-10-28T00:00:00Z');assert.equal(C.mark({...f,manual:5000},fixture,t).price,null);assert.equal(C.mtm([f,p1],fixture,t).total,null);});
test('Legacy zero futures mark remains stored but unpriced',()=>{assert.equal(mark({...f,manual:0},fixture).price,null);assert.equal(mtm([{...f,manual:0}],fixture).total,null);});
console.log(`${n} calculation checks passed. Synthetic lot size used only in tests.`);

test('put bid preference never changes futures valuation',()=>{
 const snap={...fixture,markMode:'bid',futures:[{expiry:f.expiry,lot_size:100,quote:{last_price:5000,bid:4990,...clocks}}]};
 assert.equal(mark(f,snap).price,5000);
});
test('missing listed lot size and failed refresh withhold automatic marks',()=>{
 assert.equal(mark(f,{...fixture,futures:[{expiry:f.expiry,quote:{last_price:5000}}]}).price,null);
 assert.equal(mark(f,{...fixture,researchUnavailable:true}).price,null);
 assert.equal(mark(p1,{...fixture,failedExpiries:[p1.expiry]}).price,null);
 assert.equal(mark({...p1,manual:0},{...fixture,researchUnavailable:true}).price,0);
});

test('ambiguous, stale and future dated derivative observations never price automatically',()=>{
 for(const patch of [{last_trade_at:null},{quote_as_of:'2026-10-15T09:00:00Z'},{last_trade_at:'2026-10-15T09:00:00Z'},{quote_as_of:'2026-10-15T10:01:00Z'}]){
  assert.equal(mark(f,{...fixture,futures:[{...fixture.futures[0],quote:{...fixture.futures[0].quote,...patch}}]}).price,null);
 }
 assert.equal(mark(f,{...fixture,futures:[...fixture.futures,...fixture.futures]}).price,null);
 assert.equal(mark(p1,{...fixture,option_rows:[...fixture.option_rows,fixture.option_rows[0]]}).price,null);
});

test('lot lookup refuses ambiguous, invalid or failed contract metadata',()=>{
 assert.equal(C.lotFor(f,fixture),100);
 assert.equal(C.lotFor(p1,fixture),100);
 assert.equal(C.lotFor(f,{...fixture,futures:[...fixture.futures,...fixture.futures]}),null);
 assert.equal(C.lotFor(p1,{...fixture,option_rows:[...fixture.option_rows,fixture.option_rows[0]]}),null);
 for(const lot_size of [0,-1,1.5,'100',100001,null]){
  assert.equal(C.lotFor(f,{...fixture,futures:[{...fixture.futures[0],lot_size}]}),null);
 }
 assert.equal(C.lotFor(f,{...fixture,researchUnavailable:true}),null);
 assert.equal(C.lotFor(p1,{...fixture,failedExpiries:[p1.expiry]}),null);
 assert.equal(C.lotFor(p1,{...fixture,chain_error:'unavailable'}),null);
 assert.equal(C.lotFor(p1,{chains:{[p1.expiry]:fixture}}),100);
});

test('failed put chain cannot price automatic marks but explicit manual mark remains valid',()=>{
 for(const snapshot of [{...fixture,chain_error:'unavailable'},{...fixture,option_expiry:'other',chains:{[p1.expiry]:{option_rows:fixture.option_rows,chain_error:'unavailable'}}}]){
  assert.equal(mark(p1,snapshot).price,null);
  assert.equal(mark({...p1,manual:0},snapshot).price,0);
 }
});
