'use strict';
const test=require('node:test'),A=require('node:assert/strict');
const C=require('../core.js'),W=require('../analytics.js');
const E=require('../../android/app/src/main/assets/engine4.js'),R=require('../../android/app/src/main/assets/risk5.js');
const now=Date.parse('2026-12-10T06:00:00Z'),expiry='2026-12-29';
const f={id:'f',type:'FUT',expiry,lots:2,lotSize:150,entry:4927.35,manual:4805.2,manualAt:new Date(now).toISOString()};
const p={id:'p',type:'PE',expiry,lots:2,lotSize:150,entry:29.45,strike:4400,manual:10,manualAt:new Date(now).toISOString()};
const near=(a,b)=>{A.equal(typeof a,'number');A.equal(typeof b,'number');A.ok(Math.abs(a-b)<0.000001,a+' != '+b);};
const books=legs=>[{...W.emptyBook(),legs},{...E.emptyBook(),legs}];
test('cross-platform synthetic long future and protective put expiry payoff',()=>{
 for(const spot of [0,3500,4400,4800,4956.8,5500]){
  const expected=300*(spot-4927.35+Math.max(4400-spot,0)-29.45);
  near(C.payoff([f,p],spot),expected);near(E.payoff([f,p],spot),expected);near(R.expiryPayoff([f,p],spot,expiry),expected);
 }
 near(C.payoff([f,p],4400),-167040);
});
test('cross-platform manual marks, realized close, fees and settlement cash',()=>{
 const [w,a]=books([f,p]);
 const journal=[{id:'closed',kind:'close',date:'2026-11-25',leg:{...p,id:'closed-put',expiry:'2026-11-24',lots:1,entry:40,manual:null,manualAt:null},exit:10,fees:100},{id:'fee',kind:'fee',date:'2026-11-25',amount:50},{id:'cash',kind:'settlement',date:'2026-11-25',amount:20000}];
 const x=W.ledger({...w,journal},null,now),y=E.ledger({...a,journal},{},{now});
 near(x.open,-42480);near(y.open,x.open);near(x.realized,-4500);near(y.realized,x.realized);near(x.charges,150);near(y.charges,x.charges);near(x.net,-47130);near(y.net,x.net);near(x.settlements,y.settlements);
});
test('both withhold missing marks, expired unreconciled legs and zero futures marks',()=>{
 for(const legs of [[f,{...p,manual:null}],[f,{...p,expiry:'2026-11-24'}],[{...f,manual:0},p]]){
  const [w,a]=books(legs);A.equal(W.ledger(w,null,now).net,null);A.equal(E.ledger(a,{},{now}).net,null);
 }
 const [w,a]=books([f,{...p,manual:0}]);near(W.ledger(w,null,now).open,E.ledger(a,{},{now}).open);
});
test('both reject mixed-expiry single-price payoff and show protection gap',()=>{
 const early={...p,expiry:'2026-12-15'};
 A.throws(()=>C.payoff([f,early],4400));A.throws(()=>E.payoff([f,early],4400));A.throws(()=>R.expiryPayoff([f,early],4400,expiry));
 const x=W.risk([f,early],null,now),y=E.risk([f,early],{},now);
 A.equal(x.futureUnits,y.futureUnits);A.equal(x.putUnits,y.putUnits);A.equal(x.timeline[0].uncovered,300);A.equal(y.timeline[0].uncoveredUnits,300);
});

test('HAL stock-derivative expiry clocks agree across platforms at each normal-session regime boundary',()=>{
 for(const [date,close] of [['2026-08-02','15:30:00'],['2026-08-03','15:40:00'],['2026-12-06','15:40:00'],['2026-12-07','15:45:00'],['2026-12-29','15:45:00']]){
  const at=Date.parse(date+'T'+close+'+05:30'),leg={...f,expiry:date,manualAt:new Date(at-1000).toISOString()};
  A.equal(C.expiryTime(date),at);A.equal(W.expiryTime(date),at);A.equal(E.expiryTime(date),at);
  near(C.mark(leg,null,at-1).price,leg.manual);
  near(E.resolveMark(leg,{},{now:at-1}).price,leg.manual);
  A.equal(C.mark(leg,null,at+1).price,null);
  A.equal(E.resolveMark(leg,{},{now:at+1}).price,null);
 }
 A.ok(Number.isNaN(C.expiryTime('2026-02-30')));
});

test('One authoritative historical ledger reconciles opening loss, source rows, excluded closes and cumulative charges',()=>{
 const [w,a]=books([f,p]);
 const journal=[
  {id:'already-reconciled',kind:'close',date:'2026-11-25',leg:{...p,id:'closed-put',expiry:'2026-11-24',lots:1,entry:40,manual:null,manualAt:null},exit:10,fees:100},
  {id:'late-fee',kind:'fee',date:'2026-12-01',amount:50},
  {id:'cash',kind:'settlement',date:'2026-11-25',amount:20000}
 ];
 const history={version:1,records:[{id:'broker/1',type:'PE',contractMonth:'2026-11',expiry:'2026-11-24',date:'2026-11-25',strike:4400,units:150,entry:40,exit:10,gross:-4500,source:{id:'broker',name:'Broker statement',row:'1'}}],excludedJournalIds:['already-reconciled'],excludeLegacyRealized:false,charges:{amount:500,asOf:'2026-11-30',source:'Cumulative broker charges',coversExisting:true}};
 const legacy={realized:-43900,costs:100,journal:[]};
 const web=W.validateBook({...w,journal,history,legacy}),android=E.validateBook({...a,journal,history,legacy});
 A.deepEqual(web.history,android.history);
 const x=W.ledger(web,null,now),y=E.ledger(android,{},{now});
 near(x.realized,-48400);near(x.charges,550);near(x.net,y.net);near(x.realized,y.realized);near(x.charges,y.charges);near(x.settlements,y.settlements);
 A.throws(()=>W.validateBook({...web,history:{...history,excludedJournalIds:['missing']}}));
 A.throws(()=>W.validateBook({...web,history:{...history,records:[history.records[0],history.records[0]]}}));
});
