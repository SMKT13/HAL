'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const A=require('../analytics.js'),C=require('../core.js');
const now=Date.parse('2026-10-16T05:00:00Z'),stamp=new Date(now).toISOString();
const fut={type:'FUT',expiry:'2026-12-29',lots:2,lotSize:100,entry:5100,strike:null,manual:null};
const put={type:'PE',expiry:'2026-11-24',lots:1,lotSize:100,entry:80,strike:4500,manual:null};
const snapshot=()=>({spot:{last_price:5000},fetched_at_iso:stamp,futures:[{expiry:fut.expiry,lot_size:100,quote:{last_price:5030,bid:5025,quote_as_of:stamp,last_trade_at:stamp}}],option_expiry:put.expiry,option_rows:[{strike:4500,put:{ltp:40,bid:39,iv:30,delta:-.2,theta:-1.5,lot_size:100,quote:{last_price:40,bid:39,quote_as_of:stamp,last_trade_at:stamp}}}]});
const book=()=>({...A.emptyBook(),legs:[{...fut},{...put}]});
const near=(actual,expected,tolerance=1e-6)=>assert.ok(Math.abs(actual-expected)<tolerance,`${actual} != ${expected}`);
test('Black–Scholes known put value and expiry intrinsic',()=>{near(A.putPrice(100,100,1,.2,.05,0),5.573526,.00002);assert.equal(A.putPrice(80,100,0,.2),20);assert.equal(A.putPrice(110,100,0,.2),0);assert.ok(A.putPrice(100,100,1,.3)>A.putPrice(100,100,1,.2));});
test('Mixed expiries model only before first expiry',()=>{const r=A.scenario(book().legs,snapshot(),{spot:4800,days:10},now);assert.equal(r.rows.length,2);assert.ok(Number.isFinite(r.total));assert.throws(()=>A.scenario(book().legs,snapshot(),{spot:4800,days:45},now),/earliest expiry/);assert.throws(()=>C.payoff(book().legs,4800),/Mixed expiries/);});
test('Unknown IV and lot mismatch cannot silently produce a model',()=>{const s=snapshot();s.option_rows[0].put.iv=null;assert.throws(()=>A.scenario(book().legs,s,{spot:4800},now),/IV missing/);assert.ok(Number.isFinite(A.scenario(book().legs,s,{spot:4800,fallbackIV:28},now).total));s.option_rows[0].put.lot_size=150;assert.throws(()=>A.scenario(book().legs,s,{spot:4800,fallbackIV:28},now),/lot size differs/);});
test('Risk uses units, correct put sign and expiry gaps',()=>{const r=A.risk(book().legs,snapshot(),now);assert.equal(r.coverage,50);assert.equal(r.delta,180);assert.equal(r.theta,-150);assert.equal(r.timeline[0].uncovered,200);assert.ok(r.warnings.some(w=>/Protection ends/.test(w.title)));});
test('Stale, failed and lot-mismatched Greeks are withheld',()=>{for(const s of [{...snapshot(),fetched_at_iso:'2026-10-15T05:00:00Z'},{...snapshot(),researchUnavailable:true},{...snapshot(),failedExpiries:[put.expiry]}]){assert.equal(A.risk(book().legs,s,now).delta,null);}const s=snapshot();s.option_rows[0].put.lot_size=150;assert.equal(A.risk(book().legs,s,now).theta,null);});
test('Each expiry uses its own chain and freshness',()=>{const s=snapshot();s.option_expiry='2026-10-27';s.chains={[put.expiry]:{option_rows:[{strike:4500,put:{delta:-.4,theta:-2,lot_size:100}}],fetched_at_iso:stamp}};assert.equal(A.risk(book().legs,s,now).delta,160);s.chains[put.expiry].fetched_at_iso='2026-10-15';assert.equal(A.risk(book().legs,s,now).delta,null);});
test('Partial close is atomic; costs once; settlement cash separate',()=>{const b=book(),next=A.closeLeg(b,0,1,5200,30,'2026-10-15');assert.equal(b.legs[0].lots,2);assert.equal(next.legs[0].lots,1);next.journal.push({kind:'fee',amount:20},{kind:'settlement',amount:10000});const l=A.ledger(next,snapshot(),now);assert.equal(l.realized,10000);assert.equal(l.open,-11000);assert.equal(l.charges,50);assert.equal(l.net,-1050);assert.equal(l.settlements,10000);assert.equal(l.netPutPremium,8000);});
test('Put premiums are not deducted twice after a completed sale',()=>{const b=book(),next=A.closeLeg(b,1,1,40,5,'2026-10-15'),l=A.ledger(next,snapshot(),now);assert.equal(l.realized,-4000);assert.equal(l.netPutPremium,4000);assert.equal(l.net,-18005);assert.equal(next.legs.length,1);assert.throws(()=>A.closeLeg(b,0,3,5200,30,'2026-10-15'));});
test('Backup strips unknown fields, tokens and malformed records',()=>{const b=book();b.token='MUST-NOT-EXPORT';b.legs[0].token='MUST-NOT-EXPORT';b.journal=[{kind:'close',id:'1',date:'2026-10-15',leg:{...put,token:'MUST-NOT-EXPORT'},exit:40,fees:5}];assert.ok(!JSON.stringify(A.validateBook(b)).includes('MUST-NOT-EXPORT'));assert.throws(()=>A.validateBook({...b,journal:[{kind:'close',date:'2026-10-15',leg:put,exit:-1,fees:5}]}));assert.throws(()=>A.validateBook({...b,legs:[{...fut,expiry:'2026-02-30'}]}));});
test('Candle validation sorts, deduplicates and excludes incomplete bars',()=>{const raw=[['2026-10-15T09:15:00+05:30',100,105,99,102,20],['2026-10-16T09:15:00+05:30',102,106,100,104,25],['bad',1,2,1,2,3],['2026-10-14',100,90,95,102,20]];const rows=A.candles(raw);assert.equal(rows.length,2);assert.equal(A.completed(rows,'D',now).length,1);assert.equal(A.candles([...raw,raw[0]]).length,2);assert.equal(A.completed([{t:now-600000}],'15m',now).length,0);});
test('RSI flat, rising and falling cases; EMA warmup',()=>{assert.equal(A.rsi(Array(30).fill(100)).at(-1),50);assert.equal(A.rsi(Array.from({length:30},(_,i)=>100+i)).at(-1),100);assert.equal(A.rsi(Array.from({length:30},(_,i)=>100-i)).at(-1),0);assert.equal(A.ema([1,2,3,4],3)[1],null);assert.equal(A.ema([1,2,3,4],3)[2],2);});
test('Technical direction waits for completed history and fresh data',()=>{const raw=Array.from({length:230},(_,i)=>[new Date(now-(230-i)*86400000).toISOString(),100+i,102+i,99+i,101+i,1000]);const t=A.technicals(raw,'D',now,stamp);assert.equal(t.ready,true);assert.equal(t.bias,'Bullish');assert.ok(Number.isFinite(t.sma200));assert.equal(A.technicals(raw,'D',now,'2026-10-15').bias,'Data needs refresh');assert.equal(A.technicals(raw.slice(-20),'D',now,stamp).ready,false);});
test('News rejects executable URLs and tolerates malformed timestamps',()=>{assert.equal(A.safeURL('javascript:alert(1)'),null);assert.equal(A.safeURL('https://user:pass@example.com/'),null);const n=A.newsItems({key:[{heading:'HAL results',article_link:'https://example.com/hal',published_time:1e20},{heading:'Bad URL',article_link:'javascript:alert(1)'}]});assert.equal(n.length,1);assert.equal(n[0].published,null);});
test('News grouping preserves materially different order values',()=>{const a={title:'HAL wins new aircraft order worth 100 crore',url:'https://example.com/1',published:stamp},b={...a,title:'HAL wins new aircraft order worth 200 crore',url:'https://example.com/2'};assert.equal(A.groupNews([a,b]).length,2);assert.equal(A.groupNews([a,{...a,url:'https://example.com/3'}]).length,1);});
test('Financial ratios require matching quarterly and annual periods',()=>{const d={income:{income_statement:[{category:'revenue',history:[{period:'Q1',value:1000}]},{category:'net_profit',history:[{period:'Q1',value:100}]}]},cash:{cash_flow:[{category:'operating',history:[{period:'FY26',value:200}]}]},annual:{income_statement:[{category:'net_profit',history:[{period:'FY26',value:100}]}]}};assert.equal(A.financialSummary(d).margin,10);assert.equal(A.financialSummary(d).conversion,2);d.income.income_statement[1].history[0].period='Q2';d.annual.income_statement[0].history[0].period='FY25';assert.equal(A.financialSummary(d).margin,null);assert.equal(A.financialSummary(d).conversion,null);});

test('Futures cannot be closed at zero; explicit fees required; zero put exit remains valid',()=>{
 const b=book();
 assert.throws(()=>A.closeLeg(b,0,1,0,0,'2026-10-15'),/Check closed/);
 assert.throws(()=>A.closeLeg(b,0,1,5000,null,'2026-10-15'),/Check closed/);
 assert.equal(A.closeLeg(b,1,1,0,0,'2026-10-15').journal[0].exit,0);
 const invalid={...b,journal:[{id:'zero-future',kind:'close',date:'2026-10-15',leg:fut,exit:0,fees:0}]};
 assert.throws(()=>A.validateBook(invalid),/Invalid close/);
});

test('duplicate option rows withhold basket Greeks and block ambiguous scenarios',()=>{
 const s=snapshot();s.option_rows.push({...s.option_rows[0]});
 const r=A.risk(book().legs,s,now);
 assert.equal(r.delta,null);assert.equal(r.theta,null);assert.equal(r.greeksComplete,false);
 assert.throws(()=>A.scenario(book().legs,s,{spot:4800,fallbackIV:28},now),/Ambiguous put contract/);
});

test('failed, stale or unverified option chain IV requires an explicit assumption',()=>{
 const cases=[{...snapshot(),chain_error:'failed'},{...snapshot(),fetched_at_iso:'2026-10-15T05:00:00Z'},{...snapshot(),researchUnavailable:true},{...snapshot(),failedExpiries:[put.expiry]}];
 const missingLot=snapshot();delete missingLot.option_rows[0].put.lot_size;cases.push(missingLot);
 for(const s of cases){
  assert.throws(()=>A.scenario([put],s,{spot:4800},now),/IV missing or stale/);
  const row=A.scenario([put],s,{spot:4800,fallbackIV:28},now).rows[0];
  assert.equal(row.iv,28);assert.equal(row.ivSource,'Explicit IV assumption');
 }
 assert.equal(A.scenario([put],snapshot(),{spot:4800},now).rows[0].ivSource,'Recent chain IV');
});
test('same expiry scenario uses hypothetical settlement and intrinsic without live quotes or IV',()=>{
 const legs=[{...fut,expiry:put.expiry},put],at=C.expiryTime(put.expiry);
 const result=A.scenario(legs,null,{spot:4300,days:1},at-86400000);
 assert.equal(result.total,C.payoff(legs,4300));
 assert.deepEqual(result.rows.map(r=>r.modelPrice),[4300,200]);
 assert.equal(result.rows[1].iv,null);
 assert.throws(()=>A.scenario(legs,null,{spot:4300},at+1),/expired legs/);
 assert.throws(()=>A.scenario([fut],null,{spot:4300},now),/spot quote/);
});

test('Duplicate financial journal identities fail closed instead of doubling realized P&L',()=>{
 const b=book(),record={id:'same-close',kind:'close',date:'2026-10-15',leg:fut,exit:5200,fees:30};
 b.journal=[record,{...record}];
 assert.throws(()=>A.validateBook(b),/Duplicate or invalid journal identifier/);
 assert.throws(()=>A.ledger(b,snapshot(),now),/Duplicate or invalid journal identifier/);
 b.journal=[record,{...record,id:'other-close'}];
 assert.equal(A.validateBook(b).journal.length,2);
});
test('Older missing journal IDs are stable and do not silently collide with supplied IDs',()=>{
 const b=book(),row={kind:'fee',date:'2026-10-15',amount:30};
 b.journal=[row,{...row}];
 const valid=A.validateBook(b);
 assert.equal(valid.journal.length,2);
 assert.notEqual(valid.journal[0].id,valid.journal[1].id);
 assert.deepEqual(A.validateBook(valid).journal,valid.journal);
 b.journal=[row,{...row,id:'legacy-import-row-0'}];
 assert.throws(()=>A.validateBook(b),/Duplicate or invalid journal identifier/);
});

test('historical imported cash is included without counting it as desktop trading profit',()=>{
 const b={legs:[],legacy:{realized:0,costs:0,journal:[{id:'old',kind:'settlement',amount:250,date:'2026-10-01'}]},journal:[{id:'new',kind:'settlement',amount:-40,date:'2026-10-20'},{id:'charge',kind:'fee',amount:7,date:'2026-10-20'}]};
 const l=A.ledger(b,{},now);assert.equal(l.settlements,210);assert.equal(l.realized,0);assert.equal(l.charges,7);assert.equal(l.net,-7);
});
