'use strict';
const fs=require('fs'),path=require('path'),A=require('assert/strict');let pw;try{pw=require(process.env.HAL_PLAYWRIGHT_MODULE||'playwright')}catch(_){pw=require('/opt/codex/runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright')};const E=require('../app/src/main/assets/engine4.js');
const origin='https://appassets.androidplatform.net/',root=path.resolve(__dirname,'../app/src/main/assets'),now=Date.parse('2026-11-01T06:30:00Z'),ts=new Date(now-1000).toISOString();const FUT={id:'f',type:'FUT',expiry:'2026-12-29',lots:2,lotSize:150,entry:4927.35,manual:null,instrumentKey:'SYNTH_F'},PUT={id:'p',type:'PE',expiry:'2026-11-23',strike:4500,lots:1,lotSize:150,entry:38.9,manual:null,instrumentKey:'SYNTH_P'};
const q=p=>({last_price:p,bid:p-.5,ask:p+.5,bid_quantity:900,ask_quantity:900,quote_as_of:ts,last_trade_at:ts,retrieved_at:ts,volume:1000,open_interest:5000});const snap={fetched_at_iso:ts,spot:{...q(4950),prev_close:4900},futures:[{instrument_key:'SYNTH_F',expiry:FUT.expiry,lot_size:150,quote:q(5000)}],option_expiry:PUT.expiry,available_expiries:[PUT.expiry],option_rows:[{strike:4500,put:{instrument_key:'SYNTH_P',lot_size:150,iv:30,delta:-.3,theta:-.2,quote:q(50)}}]};let browser,checks=0;
const click=async(p,a)=>{
 if(a==='health'&&!(await p.locator('[data-action="health"]:visible').count())){
  await p.locator('#settings').click();
  await p.getByText('About and diagnostics',{exact:true}).click();
 }
 await p.locator(`[data-action="${a}"]:visible`).first().click();
},nav=async(p,a,b)=>{
 if(a==='history'){a='position';b='history';}
 if(a==='research'){a='technicals';b=b||'company';}
 await p.locator(`.bottom-nav [data-screen="${a}"]`).click();
 if(a==='ai'){
  if(b&& !['assistant','deep'].includes(b))throw Error('Legacy AI route needs 5.5 acceptance mapping: '+b);
  if(b){
   const toggle=p.locator('[data-action="switch-research"]');
   const deep=(await toggle.innerText()).includes('Return to conversation');
   if(deep!==(b==='deep'))await toggle.click();
  }
  return;
 }
 if(!b)return;
 if(a==='position'&&b==='performance'){
  await nav(p,'position','overview');
  const details=p.locator('#portfolio-accounting');
  if(!(await details.evaluate(el=>el.open)))await details.locator(':scope > summary').click();
  return;
 }
 if(a==='position'&&b==='compare'){
  await nav(p,'position','stress');
  const toggle=p.locator('[data-action="stress-mode"]');
  if((await toggle.innerText()).includes('Compare an adjustment'))await toggle.click();
  A.equal(await p.locator('#sc-spot').count(),1);
  return;
 }
 if((a==='position'&&b==='overview')||(a==='technicals'&&b==='analysis')){
  const open=p.locator('.atlas-heading[aria-expanded="true"]');
  if(await open.count())await open.click();
  return;
 }
 const labels={markets:'Chart and derivatives',indicators:'Technical analysis',company:'Fundamentals',news:'News and announcements',book:'Active positions',risk:'Risk and hedge management',hedge:'Find a hedge',stress:'Stress test','break-even':'Lifetime recovery',history:'Trade history',journal:'Journal and funding'};
 if(!labels[b])throw Error('Legacy subsection needs 5.5 acceptance mapping: '+a+'/'+b);
 const section=p.locator('.atlas-heading').filter({hasText:labels[b]});
 A.equal(await section.count(),1,'Expected one visible section: '+labels[b]);
 if(await section.getAttribute('aria-expanded')!=='true')await section.click();
 A.equal(await section.getAttribute('aria-expanded'),'true');
},emit=(p,event,data)=>p.evaluate(({event,data})=>HALApp.receive(event,data),{event,data});
async function save(p){await p.locator('#modal-save').click();A.equal(await p.locator('#modal-error').innerText(),'');A.equal(await p.locator('#modal').isVisible(),false)}async function check(name,fn){await fn();console.log('PASS '+name);checks++}
async function pageFor(seed={}){const context=await browser.newContext({viewport:{width:390,height:844}}),page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));await page.route(origin+'**',r=>{const name=new URL(r.request().url()).pathname.slice(1)||'index.html',file=path.join(root,name);return fs.existsSync(file)?r.fulfill({path:file,contentType:name.endsWith('.html')?'text/html':name.endsWith('.css')?'text/css':'application/javascript'}):r.abort()});await page.clock.install({time:new Date(now)});await page.addInitScript(seed=>{window.saved=seed.book||null;window.rev=0;window.previous=null;window.calls=[];window.corrupt=seed.corrupt;if(seed.privacy)localStorage.setItem('hal55_privacy',seed.privacy);window.forceSaveFailure=false;window.reviewCache=seed.cache||{};window.forceCacheFailure=false;if(seed.legacy)localStorage.setItem('hal_desk_v2',JSON.stringify(seed.legacy));const validCacheKey=k=>/^(snapshot|research|health)(:[A-Za-z0-9_-]{1,40}){0,4}$/.test(k);const log=(n,...a)=>calls.push([n,...a]);window.HALNative={loadBook:()=>JSON.stringify(corrupt?{ok:false,revision:rev,message:typeof corrupt==='string'?corrupt:'checksum invalid'}:{ok:true,book:saved,revision:rev}),saveBook:(s,r)=>{if(forceSaveFailure)return JSON.stringify({ok:false,message:'synthetic disk failure'});if(r!==rev)return JSON.stringify({ok:false,message:'conflict'});previous=saved;saved=JSON.parse(s);return JSON.stringify({ok:true,revision:++rev})},previousBook:()=>JSON.stringify({ok:true,book:previous}),restorePreviousBook:r=>{if(r!==rev)return JSON.stringify({ok:false,message:'conflict'});saved=previous;corrupt=false;return JSON.stringify({ok:true,book:saved,revision:++rev})},cacheGet:key=>JSON.stringify(validCacheKey(key)?{ok:true,data:reviewCache[key]||null}:{ok:false}),cachePut:(key,value)=>{if(forceCacheFailure||!validCacheKey(key))return JSON.stringify({ok:false});reviewCache[key]=JSON.parse(value);return JSON.stringify({ok:true})},ready:()=>{},finbertStatus:()=>{}};for(const n of ['research','refresh','nseRefresh','settings','aiSettings','openTokenPage','exportBackup','exportCSV','importBackup','importHistory','printReview','terminalSection','ai','aiCancel','finbertInstall','finbertCancel','finbertRemove','finbertScore','streamStart','streamStop','openLink','minimize'])HALNative[n]=(...a)=>log(n,...a)},seed);await page.goto(origin);await page.locator('h1').waitFor();return {page,context,errors}}
const launch=()=>pw.chromium.launch({executablePath:process.env.HAL_BROWSER,headless:true,args:['--no-sandbox','--disable-dev-shm-usage']});(async()=>{browser=await launch();try{let x=await pageFor(),p=x.page;
await check('5.5 fresh Analysis, three-tab navigation and every approved disclosure render without changing holdings',async()=>{
 const before=await p.evaluate(()=>JSON.stringify(saved));
 A.deepEqual(await p.locator('.bottom-nav button').evaluateAll(nodes=>nodes.map(n=>n.dataset.screen)),['technicals','position','ai']);
 A.equal(await p.locator('.bottom-nav [aria-current="page"]').innerText(),'Analysis');
 A.match(await p.locator('main').innerText(),/Evidence-led daily report/i);
 A.match(await p.locator('main').innerText(),/Trend verdict withheld/);
 A.match(await p.locator('main').innerText(),/No saved holdings/);
 A.equal(await p.locator('.atlas-heading[aria-expanded="true"]').count(),0);
 for(const [a,home,bs] of [['technicals','analysis',['markets','indicators','company','news']],['position','overview',['book','risk','hedge','stress','break-even','history','journal']]]){
  for(const b of bs){await nav(p,a,b);A.equal(await p.locator('.atlas-heading[aria-expanded="true"]').count(),1);}
  await nav(p,a,home);
  A.equal(await p.locator('.atlas-heading[aria-expanded="true"]').count(),0);
 }
 A.match(await p.locator('main').innerText(),/Trading P&L/);
 await nav(p,'ai','assistant');
 A.match(await p.locator('main').innerText(),/Ask Atlas/);
 A.equal(await p.locator('#ai-share').isChecked(),false);
 await p.getByRole('button',{name:'Review my hedge',exact:true}).click();
 A.match(await p.locator('main').innerText(),/There are no recorded positions/);
 A.match(await p.locator('main').innerText(),/On device/);
 await nav(p,'ai','deep');
 A.match(await p.locator('main').innerText(),/Run six-perspective review/);
 await nav(p,'ai','assistant');
 A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(x.errors,[]);
 A.equal(await p.evaluate(()=>calls.filter(c=>['ai','finbertInstall'].includes(c[0])).length),0);
});
await check('Reviewed all-side portfolio access works from overview and book without saving holdings',async()=>{
 const before=await p.evaluate(()=>JSON.stringify(saved));
 await nav(p,'position','overview');
 A.match(await p.locator('main').innerText(),/Manage all position types/);
 A.equal(await p.locator('[data-action="native-portfolio"]').count(),1);
 await click(p,'native-portfolio');
 A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='terminalSection'&&c[1]==='portfolio').length),1);
 await nav(p,'position','book');
 A.equal(await p.locator('[data-action="native-portfolio"]').count(),1);
 await click(p,'native-portfolio');
 A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='terminalSection'&&c[1]==='portfolio').length),2);
 await p.locator('#settings').click();await p.getByText('Alerts and notifications',{exact:true}).click();await click(p,'native-alerts');
 A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='terminalSection'&&c[1]==='alerts').length),1);
 A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);
 A.equal(await p.locator('.bottom-nav button').count(),3);
 A.deepEqual(x.errors,[]);
});

await check('compatibility recovery opens reviewed portfolio without writes and honors known privacy',async()=>{
 const issue='The installed Room tradebook needs a compatibility review.';
 for(const privacy of ['off','on']){
  const x=await pageFor({corrupt:issue,privacy});
  try{
   const p=x.page;await nav(p,'position','overview');
   if(privacy==='off'){
    A.match(await p.locator('main').innerText(),/Financial values withheld/);
    await click(p,'open-native-terminal');
    A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='terminalSection'&&c[1]==='portfolio').length),1);
   }else{
    A.match(await p.locator('main').innerText(),/Financial privacy is on/);
    A.equal(await p.locator('main h1').innerText(),'Portfolio');
    A.equal(await p.locator('[data-action="open-native-terminal"]').count(),0);
    A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='terminalSection').length),0);
   }
   A.equal(await p.evaluate(()=>rev),0);A.deepEqual(x.errors,[]);
  }finally{await x.context.close();}
 }
});
await check('HAL Atlas branding and daily analysis route appear without modifying holdings',async()=>{
 const previous=await p.evaluate(()=>JSON.stringify(window.saved));
 A.match(await p.title(),/HAL Atlas/);
 A.match(await p.locator('.brand').innerText(),/HAL ATLAS/);
 A.match(await p.locator('.bottom-nav').innerText(),/Analysis/);
 await nav(p,'technicals','analysis');
 A.match(await p.locator('main').innerText(),/Evidence-led daily report/i);
 await nav(p,'position','overview');
 A.equal(await p.evaluate(()=>JSON.stringify(window.saved)),previous);
 A.deepEqual(x.errors,[]);
});
await check('local six-perspective evidence map does not call AI or change holdings',async()=>{
 await nav(p,'ai','assistant');
 await p.getByText('Evidence and sources',{exact:true}).click();
 A.match(await p.locator('main').innerText(),/Six-Perspective Evidence Map/);
 A.match(await p.locator('main').innerText(),/Market context/);
 A.match(await p.locator('main').innerText(),/Position risk/);
 A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='ai'))).length,0);
 A.equal(await p.evaluate(()=>saved?.legs?.length||0),0);
 A.deepEqual(x.errors,[]);
});
await check('saved conversation pages show every turn in order without a provider request',async()=>{
 const {page,context,errors}=await pageFor();
 const questions=Array.from({length:25},(_,i)=>'Saved question '+(i+1));
 await page.evaluate(questions=>{
  const items=questions.map((question,i)=>({id:'turn-'+i,conversationId:'thread-a',question,
   updatedAt:new Date(Date.UTC(2026,9,i+1)).toISOString(),reply:'Saved answer '+(i+1)}));
  HALNative.aiHistoryList=()=>JSON.stringify({items});
 },questions);
 await nav(page,'ai','assistant');
 await click(page,'ai-history');
 await click(page,'ai-history-continue');
 const visible=()=>page.locator('.ai-thread-question').allTextContents();
 A.deepEqual(await visible(),questions.slice(13));
 await page.getByRole('button',{name:'Older turns'}).click();
 A.deepEqual(await visible(),questions.slice(1,13));
 await page.getByRole('button',{name:'Older turns'}).click();
 A.deepEqual(await visible(),questions.slice(0,1));
 A.equal(await page.getByRole('button',{name:'Older turns'}).count(),0);
 await page.getByRole('button',{name:'Newer turns'}).click();
 A.deepEqual(await visible(),questions.slice(1,13));
 await page.getByRole('button',{name:'Newer turns'}).click();
 A.deepEqual(await visible(),questions.slice(13));
 A.equal(await page.getByRole('button',{name:'Newer turns'}).count(),0);
 A.equal(await page.evaluate(()=>calls.filter(call=>call[0]==='ai').length),0);
 A.deepEqual(errors,[]);
 await context.close();
});
await check('HAL Desk 5 data health shows a same-timestamp provider conflict and leaves saved book unchanged',async()=>{
 const {page:dp,context:dc,errors:de}=await pageFor({book:{...E.emptyBook(),legs:[FUT]}});
 await emit(dp,'snapshot',snap);
 const before=await dp.evaluate(()=>JSON.stringify(saved));
 await emit(dp,'research',{section:'contracts',frame:'D',fetched_at_iso:ts,
  data:{contracts:[{type:'FUT',expiry:'2026-12-29',lot_size:150,instrument_key:'SYNTH_F',
   verified:true,quote:q(4990)}]}});
 await nav(dp,'technicals','markets');await click(dp,'health');
 A.match(await dp.locator('#modal-body').innerText(),/Market data integrity/);
 A.match(await dp.locator('#modal-body').innerText(),/Conflicting prices for identical provider quote/);
 A.equal(await dp.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(de,[]);
 await dc.close();
});
await check('older HTTP price packets remain flagged and do not rewrite the real position',async()=>{
 const {page:rp,context:rc,errors:re}=await pageFor({book:{...E.emptyBook(),legs:[FUT]}});
 await emit(rp,'snapshot',snap);
 const before=await rp.evaluate(()=>JSON.stringify(saved));
 const older=new Date(now-90000).toISOString(),oldQuote=q(3500);oldQuote.quote_as_of=older;oldQuote.last_trade_at=older;oldQuote.retrieved_at=ts;
 await emit(rp,'snapshot',{...snap,spot:oldQuote,fetched_at_iso:ts});
 A.match(await rp.locator('#notice').innerText(),/market price|Provider quote clocks|integrity/i);
 A.match(await rp.locator('main').innerText(),/withheld pending price integrity review/i);
 A.match(await rp.locator('main').innerText(),/previous observations, not verified current quotes/i);
 A.ok(!(await rp.locator('main').innerText()).includes('1.02%'));
 await nav(rp,'technicals','markets');
 await click(rp,'health');
 A.match(await rp.locator('#modal-body').innerText(),/Market data integrity/);
 A.match(await rp.locator('#modal-body').innerText(),/provider quote clock moved backward/i);
 A.equal(await rp.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(re,[]);
 await rc.close();
});
await check('HAL Desk 5 lifetime recovery reconciles closed October puts, charges and open legs',async()=>{
 const b={...E.emptyBook(),legs:[FUT,PUT],journal:[
  {id:'oct-put',kind:'close',date:'2026-10-27',
   leg:{id:'old',type:'PE',expiry:'2026-10-27',strike:4500,lots:1,lotSize:150,entry:57.4},
   exit:.3,fees:100},
  {id:'extra-fee',kind:'fee',date:'2026-10-27',amount:50}]};
 const {page:ap,context:ac,errors:ae}=await pageFor({book:b});
 const before=await ap.evaluate(()=>JSON.stringify(saved));
 await nav(ap,'position','performance');
 A.match(await ap.locator('main').innerText(),/Lifetime accounting/);
 A.match(await ap.locator('main').innerText(),/Open-trade P&L needed to offset booked loss/);
 A.match(await ap.locator('main').innerText(),/8,715\.00/);
 A.match(await ap.locator('main').innerText(),/Withheld until all marks are valid/);
 await emit(ap,'snapshot',snap);
 A.equal(await ap.locator('#portfolio-accounting').evaluate(el=>el.open),true,'Accounting disclosure survives market refresh');
 await nav(ap,'position','performance');
 A.match(await ap.locator('main').innerText(),/Lifetime net/i);
 A.match(await ap.locator('main').innerText(),/14,745\.00/);
 A.equal(await ap.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(ae,[]);
 await ac.close();
});
await check('HAL Desk 5 expiry agenda warns ahead of a put/future gap without changing real positions',async()=>{
 const start=Date.parse(E.istDate(now)+'T00:00:00Z'),
  putExpiry=new Date(start+8*E.DAY).toISOString().slice(0,10),
  futureExpiry=new Date(start+45*E.DAY).toISOString().slice(0,10),
  b={...E.emptyBook(),legs:[
   {...FUT,id:'future-agenda',expiry:futureExpiry},
   {...PUT,id:'put-agenda',expiry:putExpiry}
  ]};
 const {page:ep,context:ec,errors:ee}=await pageFor({book:b});
 const before=await ep.evaluate(()=>JSON.stringify(saved));
 await nav(ep,'position','overview');
 await ep.locator('#portfolio-expiry > summary').click();
 const overview=await ep.locator('main').innerText();
 A.match(overview,/Expiry & settlement review/);
 A.match(overview,/Upcoming protective puts expiry/);
 A.match(overview,/Protection gap after put expiry/);
 await nav(ep,'position','risk');
 A.match(await ep.locator('main').innerText(),/Expiry & settlement review/);
 A.equal(await ep.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(ee,[]);
 await ec.close();
});
await check('broker-confirmed put close preview is read only and never stores a transaction',async()=>{
 const {page:bp,context:bc,errors:be}=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 await nav(bp,'position','risk');
 const before=await bp.evaluate(()=>JSON.stringify(saved));
 await click(bp,'v5-broker-preview');
 await bp.locator('#rc-leg').selectOption('p');
 await bp.locator('#rc-price').fill('0');
 await bp.locator('#rc-fees').fill('10');
 await bp.locator('#rc-date').fill('2026-10-27');
 await bp.locator('#rc-source').fill('Broker statement example');
 await bp.locator('#rc-confirm').check();
 await save(bp);
 const body=await bp.locator('main').innerText();
 A.match(body,/Read-only broker close preview/);
 A.match(body,/NOT recorded/);
 A.match(body,/5,845\.00/);
 A.equal(await bp.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(be,[]);
 await bc.close();
});
await check('HAL Desk 5 risk ladder and mixed-expiry modal preserve real book',async()=>{
 const savedBook={...E.emptyBook(),legs:[FUT,PUT]};
 const {page:rp,context:rc,errors:re}=await pageFor({book:savedBook});
 await nav(rp,'position','risk');
 A.match(await rp.locator('main').innerText(),/Protection by date/);
 A.match(await rp.locator('main').innerText(),/24 Nov 2026/);
 const before=await rp.evaluate(()=>JSON.stringify(saved));
 await click(rp,'v5-settlement');
 await rp.locator('#v5-opt-2026-11-23').fill('4300');
 await rp.locator('#v5-fut-2026-12-29').fill('5000');
 await save(rp);
 A.match(await rp.locator('main').innerText(),/Lifetime net under scenario/);
 A.match(await rp.locator('main').innerText(),/Expiry-by-expiry economic outcome/);
 await rp.locator('summary').filter({hasText:'Expiry-by-expiry economic outcome'}).click();
 A.match(await rp.locator('main').innerText(),/Broker cash \/ physical-delivery requirement/);
 A.match(await rp.locator('main').innerText(),/Not calculated/);
 A.match(await rp.locator('main').innerText(),/Futures daily variation-margin path/);
 A.equal(await rp.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(re,[]);
 await rc.close();
});
await check('HAL Desk 5 Monte Carlo stress does not modify real trade book',async()=>{
 const {page:qp,context:qc,errors:qe}=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 await emit(qp,'snapshot',snap);await nav(qp,'position','stress');
 const before=await qp.evaluate(()=>JSON.stringify(saved));
 await qp.locator('#sc-horizon').fill('2026-11-15');
 await qp.locator('#mc-vol').fill('30');
 await click(qp,'mc-run');
 A.match(await qp.locator('#toast').innerText(),/IV unavailable|IV assumption|Scenario model unavailable/);
 await qp.locator('#scenario-advanced summary').click();
 await qp.locator('#sc-iv').fill('30');
 await click(qp,'mc-run');
 A.match(await qp.locator('main').innerText(),/Conditional model distribution/,await qp.locator('#toast').innerText());
 A.match(await qp.locator('main').innerText(),/Worst 5% mean/i);
 A.equal(await qp.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(qe,[]);
 await qc.close();
});
await check('eligible protective-put comparison audits cash and December coverage without altering real positions',async()=>{
 const {page:hp,context:hc,errors:he}=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 await emit(hp,'snapshot',snap);
 await emit(hp,'research',{section:'hedges',frame:'2026-12-29',fetched_at_iso:ts,
   data:{option_expiry:'2026-12-29',option_rows:[{strike:4500,put:{
     instrument_key:'SYNTH_DEC_P',lot_size:150,iv:30,delta:-.4,theta:-.2,
     quote:q(110)}}]}});
 await nav(hp,'position','book');await click(hp,'confirm');
 await hp.locator('#confirm-check').check();await save(hp);
 const before=await hp.evaluate(()=>JSON.stringify({legs:saved.legs,journal:saved.journal}));
 await nav(hp,'position','hedge');
 await hp.locator('#hg-budget').fill('1000000');
 await hp.locator('#hg-loss').fill('100000000');
 await hp.locator('#hg-through').fill('2026-12-29');
 await hp.locator('summary').filter({hasText:'Costs, liquidity & model assumptions'}).click();
 await hp.locator('#hg-iv-assumption').fill('30');
 await click(hp,'hedge-rank');
 const detail=hp.locator('[data-action="hedge-detail"]').first();
 A.ok(await detail.count(),await hp.locator('main').innerText());
 await detail.click();
 A.match(await hp.locator('#modal-body').innerText(),/Futures quantity covered/);
 A.match(await hp.locator('#modal-body').innerText(),/Indicative net cash required/);
 A.equal(await hp.evaluate(()=>JSON.stringify({legs:saved.legs,journal:saved.journal})),before);
 A.deepEqual(he,[]);
 await hc.close();
});
// The approved 5.5 specification retires the standalone Options Lab, scanner
// and backtest UI. Their prior browser journeys remain in Git at 62187b5;
// their engines and PAPER state transitions remain covered by npm test.
await check('retired research tools remain absent and existing PAPER and research records are preserved',async()=>{
 const P=require('../app/src/main/assets/optionslab5.js');
 const draft={version:1,drafts:[{id:'paper-fixture',name:'Synthetic preserved trade',status:'draft',
 legs:[{type:'PE',side:'LONG',expiry:'2026-12-29',strike:4500,lots:1,lotSize:150,entry:38.9}],
 fees:45,createdAt:'2026-10-31T09:00:00Z',closedAt:'',exits:[],note:''}]};
 const opened=P.paperStart(draft,'paper-fixture','2026-10-31T09:30:00Z');
 const closed=P.paperClose(opened,'paper-fixture',[70],80,'2026-10-31T10:30:00Z');
 const cache={'research:optionslab_paper':closed,'research:optionslab_oi_history':{version:1,samples:[]},
  'research:optionslab_workspace':{version:1,watch:[],events:[],notes:[{id:'legacy-note',text:'Preserve this synthetic research note'}]}};
 const book={...E.emptyBook(),legs:[FUT,PUT]};
 const fresh=await pageFor({book,cache});
 try{
  const screen=fresh.page;
  const before=await screen.evaluate(keys=>({cache:Object.fromEntries(keys.map(k=>[k,reviewCache[k]])),book:saved}),Object.keys(cache));
  for(const [a,b] of [['technicals','analysis'],['technicals','markets'],['technicals','indicators'],['technicals','company'],['technicals','news'],['position','overview'],['position','book'],['position','risk'],['position','history'],['ai','assistant']]){
   await nav(screen,a,b);
   A.equal(await screen.locator('[data-action="lab-add"],[data-action="lab-paper-save"],[data-action="patterns"],[data-action="bt-run"],[data-action="go-lab"]').count(),0);
  }
  await emit(screen,'snapshot',snap);
  const after=await screen.evaluate(keys=>({cache:Object.fromEntries(keys.map(k=>[k,reviewCache[k]])),book:saved}),Object.keys(cache));
  A.deepEqual(after,before);
  A.deepEqual(fresh.errors,[]);
 }finally{await fresh.context.close();}
});
await check('official NSE lens is independent, cacheable, escaped and never a derivatives mark',async()=>{
 await nav(p,'technicals','markets');
 await p.locator('#nse-insights').waitFor();
 A.ok((await p.evaluate(()=>calls.filter(c=>c[0]==='nseRefresh'))).length>=1);
 await emit(p,'nse_snapshot',{
  source:'NSE official MCP (personal research only)',retrieved_at:ts,errors:[],
  live:{stock:{symbol:'HAL',lastTradedPrice:4843.4,change:-105.6,perChange:-2.13,exchange_time_iso:ts,
   preClosePrice:4949,volume:2596682,openPrice:4962,highPrice:5017.9,lowPrice:4736.6},
   nifty50:{index:{last:25299.35,percChange:0.18}},india_vix:{index:{last:16.61,percChange:-5.38}}},
  historical:{sma20:4907.805,sma50:4833.088,sma200:4470.978,volume:{last_volume:2596682,avg_volume:835966},
   levels:{as_of:'2026-11-12',low_5:4736.6,high_5:5119,low_20:4716.3,high_20:5119,
    pivot:4865.97,s1:4714.03,r1:4995.33,recent_closes:[{date:'2026-11-11',close:4949},{date:'2026-11-12',close:4843.4}]},
   relative:{stock:{return_pct:1.75},index:{return_pct:13.13},outperformance_pct_points:-11.38,date:'2026-11-12',base_date:'2026-10-12'},
   breadth:{date:'2026-11-12',advances:1989,declines:1621},
   corporate_actions:{actions:[{exDate:'2026-08-14',actionType:'DIVIDEND',purpose:'<img src=x onerror="window.nsePwned=1">'}]}}
 });
 const panel=p.locator('#nse-insights');
 A.match(await panel.innerText(),/4,843.40/);
 A.match(await panel.innerText(),/200-day SMA/);
 A.match(await panel.innerText(),/Relative outperformance/);
 A.equal(await p.evaluate(()=>window.nsePwned),undefined);
 A.ok((await p.evaluate(()=>Object.keys(reviewCache))).includes('research:nse_insights_v1'));
 const restarted=await pageFor({cache:await p.evaluate(()=>reviewCache)});
 await nav(restarted.page,'technicals','markets');
 await emit(restarted.page,'nse_error',{code:'offline'});
 A.match(await restarted.page.locator('#nse-insights').innerText(),/Saved observation/);
 A.match(await restarted.page.locator('#nse-insights').innerText(),/4,843.40/);
 await restarted.context.close();
 await nav(p,'position','overview');A.match(await p.locator('main').innerText(),/Trading P&L/);A.equal(await p.evaluate(()=>saved?.legs?.length||0),0);
});
await check('empty scenario blocked',async()=>{await nav(p,'position','stress');await click(p,'scenario');A.match(await p.locator('#toast').innerText(),/Record/)});
await check('offline futures editor blocks zero mark and accepts positive manual price',async()=>{await nav(p,'position','book');await click(p,'add');for(const [k,v]of Object.entries({expiry:'2026-12-29',lots:'2',size:'150',entry:'4927.35',manual:'0'}))await p.locator('#leg-'+k).fill(v);await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/greater than zero/);A.equal(await p.locator('#modal').isVisible(),true);await p.locator('#leg-manual').fill('5000');await save(p);A.equal(await p.evaluate(()=>saved.legs[0].manual),5000);A.match(await p.locator('main').innerText(),/21,795/);A.ok(!(await p.locator('main').innerText()).includes('14,78,205'))});
await check('partial close retains realised history and fees',async()=>{await click(p,'close');await p.locator('#close-lots').fill('1');await p.locator('#close-exit').fill('5000');A.equal(await p.locator('#close-fees').inputValue(),'');await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/charges/);await p.locator('#close-fees').fill('10');await p.locator('#close-note').fill('PRIVATE_MEMO');await save(p);const b=await p.evaluate(()=>saved);A.equal(b.legs[0].lots,1);A.equal(b.journal[0].fees,10)});
await check('explicit book confirmation then edit invalidation',async()=>{await click(p,'confirm');await p.locator('#confirm-check').check();await save(p);A.ok(await p.evaluate(()=>saved.riskProfile.confirmedAt));await click(p,'edit');await p.locator('#leg-manual').fill('4900');await save(p);A.equal(await p.evaluate(()=>saved.riskProfile.confirmedAt),null)});
await check('password-protected backup export and previous-book recovery',async()=>{
 await nav(p,'position','journal');await click(p,'export');
 const password='synthetic-backup-test-only';
 await p.locator('#backup-password').fill(password);await p.locator('#backup-repeat').fill('different-test-password');
 await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/Passwords differ/);
 A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='exportBackup').length),0);
 await p.locator('#backup-repeat').fill(password);await save(p);
 // Playwright waitForFunction evaluates source in the page; the production CSP
 // intentionally disallows unsafe-eval. Poll the mock native bridge from Node instead.
 let envelope=null;
 const deadline=Date.now()+15000;
 do{
  envelope=await p.evaluate(()=>{const call=calls.find(c=>c[0]==='exportBackup');return call?JSON.parse(call[1]):null;});
  if(envelope)break;
  await new Promise(resolve=>setTimeout(resolve,50));
 }while(Date.now()<deadline);
 A.ok(envelope,'Encrypted export did not reach the native bridge: '+await p.locator('#toast').innerText());
 A.equal(envelope.format,'HAL Atlas encrypted book');A.equal(envelope.version,1);
 A.equal(Object.prototype.hasOwnProperty.call(envelope,'book'),false);
 A.ok(!JSON.stringify(envelope).includes('PRIVATE_MEMO'));
 const b=await p.evaluate(({envelope,password})=>HALPortable.unlock(envelope,password),{envelope,password});
 A.equal(b.schema,4);A.equal(b.book.journal.length,1);
 A.equal(b.book.journal[0].note,'PRIVATE_MEMO');
 A.deepEqual(b.book.legs,await p.evaluate(()=>saved.legs));
 A.equal(await p.evaluate(async envelope=>{try{await HALPortable.unlock(envelope,'incorrect-password');return false;}catch(_){return true;}},envelope),true);
 await click(p,'recovery');await save(p);A.equal(await p.evaluate(()=>saved.legs[0].manual),5000);
});
await check('import preview requires explicit replacement and rejects corruption',async()=>{await emit(p,'import_preview',{schema:4,book:{...E.emptyBook(),legs:[FUT,PUT]}});await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/Confirm/);await p.locator('#import-confirm').check();if(await p.locator('#import-phrase').count())await p.locator('#import-phrase').fill('REPLACE');await save(p);A.equal(await p.evaluate(()=>saved.legs.length),2);await emit(p,'import_preview',{schema:999,book:{}});A.match(await p.locator('#toast').innerText(),/rejected/)});
await check('destructive import previews ledger loss and failed native save never commits replacement',async()=>{
 const existing={...E.emptyBook(),legs:[FUT,PUT],
  journal:[{id:'legacy-cost',kind:'fee',date:'2026-10-27',amount:250}]};
 const {page:ip,context:ic,errors:ie}=await pageFor({book:existing});
 const before=await ip.evaluate(()=>JSON.stringify(saved));
 await emit(ip,'import_preview',{schema:4,book:E.emptyBook()});
 A.match(await ip.locator('#modal-body').innerText(),/Completed journal entries/);
 A.match(await ip.locator('#modal-body').innerText(),/This replacement would remove or change existing records/);
 A.match(await ip.locator('#modal-body').innerText(),/Current recorded charges/);
 await ip.locator('#import-confirm').check();
 await ip.locator('#modal-save').click();
 A.match(await ip.locator('#modal-error').innerText(),/Type REPLACE/);
 A.equal(await ip.evaluate(()=>JSON.stringify(saved)),before);
 await ip.locator('#import-phrase').fill('REPLACE');
 await ip.evaluate(()=>window.forceSaveFailure=true);
 await ip.locator('#modal-save').click();
 A.match(await ip.locator('#modal-error').innerText(),/synthetic disk failure/);
 A.equal(await ip.evaluate(()=>JSON.stringify(saved)),before);
 await ip.evaluate(()=>window.forceSaveFailure=false);
 await save(ip);
 A.equal(await ip.evaluate(()=>saved.journal.length),0);
 A.equal(await ip.evaluate(()=>saved.legs.length),0);
 A.deepEqual(ie,[]);
 await ic.close();
});
await check('REST multi-leg accounting and missing data state',async()=>{await emit(p,'snapshot',snap);await nav(p,'position','overview');A.match(await p.locator('main').innerText(),/23,460/);await emit(p,'snapshot',{...snap,option_rows:[]});A.match(await p.locator('main').innerText(),/Unavailable/);await emit(p,'snapshot',snap)});
await check('mixed-expiry scenario rejects later horizon, zero spot remains zero without changing live P&L',async()=>{
 const before=await p.evaluate(()=>JSON.stringify(saved));
 await nav(p,'position','stress');
 const output=p.locator('[data-calculation-output]');
 await p.locator('#sc-horizon').fill('2026-12-01');
 await p.locator('#scenario-advanced').evaluate(el=>el.open=true);
 await p.locator('#sc-iv').fill('30');
 await click(p,'scenario');
 A.match(await output.innerText(),/Scenario unavailable/);
 A.match(await output.innerText(),/Horizon exceeds an open-leg expiry/);
 await p.locator('#sc-horizon').fill('');
 await p.locator('#sc-spot').fill('0');
 await click(p,'scenario');
 A.equal(await p.locator('#sc-spot').inputValue(),'0');
 A.match(await output.innerText(),/Scenario results/);
 // The observed constant futures basis is 5000 - 4950 = 50.
 // Zero hypothetical spot must therefore produce a 50 futures model
 // price, not the current 5000 mark. The real portfolio remains priced
 // independently above the stress-test disclosure.
 const future=output.locator('tbody tr').filter({has:p.getByRole('cell',{name:'Future',exact:true})});
 A.equal(await future.locator('td').nth(1).innerText(),'₹50.00');
 A.equal(await future.locator('td').nth(2).innerText(),'300');
 const numeric=text=>Number(text.replace(/[₹,]/g,'').replace('−','-').trim());
 A.ok(Math.abs(numeric(await future.locator('td').nth(3).innerText())-(50-4927.35)*300)<0.01);
 const putLabel=PUT.strike.toLocaleString('en-IN',{maximumFractionDigits:2})+' PE';
 const put=output.locator('tbody tr').filter({has:p.getByRole('cell',{name:putLabel,exact:true})});
 A.equal(await put.count(),1,await output.innerText());
 const modelPut=numeric(await put.locator('td').nth(1).innerText());
 const expectedPut=4500*Math.exp(-0.06*(E.expiryTime(PUT.expiry)-now)/(365*E.DAY));
 A.ok(Math.abs(modelPut-expectedPut)<0.1,'Zero-spot put model must match discounted strike');
 A.ok(Math.abs(numeric(await output.locator('.hero-value').innerText())-((50-4927.35)*300+(expectedPut-38.9)*150))<1);
 A.match(await p.locator('section.card').filter({has:p.getByRole('heading',{name:'Trading P&L',exact:true})}).innerText(),/23,460\.00/);
 A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);
});
await check('failed refresh visibly retains observations',async()=>{await emit(p,'error',{code:'network_unavailable'});A.match(await p.locator('#notice').innerText(),/Network unavailable/)});
await check('completed candles render the chart without obsolete scanner controls',async()=>{const candles=Array.from({length:260},(_,i)=>{const c=4000+i*3+Math.sin(i/5)*40;return [new Date(now-(260-i)*E.DAY).toISOString(),c-2,c+15,c-12,c,1000+i]});for(const section of ['candles','patterns'])await emit(p,'research',{section,frame:'D',fetched_at_iso:ts,data:{history:{candles}}});await nav(p,'technicals','markets');A.ok(await p.locator('#market-chart canvas').count());A.ok(!(await p.locator('#toast').innerText()).includes('is not a function'));A.equal(await p.evaluate(()=>document.querySelector('#market-chart').querySelectorAll('canvas').length>=2),true);A.equal(await p.locator('[data-action="patterns"]').count(),0);A.ok(!(await p.locator('main').innerText()).includes('1970'));A.deepEqual(x.errors,[])});
await check('evidence-led HAL daily analysis renders and never changes the broker book',async()=>{
 const before=await p.evaluate(()=>JSON.stringify(saved));
 await nav(p,'technicals','analysis');
 const content=await p.locator('main').innerText();
 A.match(content,/Evidence-led daily report/i);
 A.match(content,/Why this verdict/);
 A.match(content,/What would change the view/);
 A.match(content,/Fundamentals/);
 A.match(content,/Your hedge/);
 await nav(p,'position','overview');
 await nav(p,'technicals','analysis');
 A.match(await p.locator('main').innerText(),/Evidence-led daily report/i);
 A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);
 A.deepEqual(x.errors,[]);
});
await check('stream display never overwrites REST mark',async()=>{await emit(p,'snapshot',snap);await nav(p,'technicals','markets');await emit(p,'stream',{state:'decoded_quotes',frames:2,feed_ts:now,rows:[{key:'SYNTH_F',price:7777}]});A.match(await p.locator('#stream-view').innerText(),/7,777/);await nav(p,'position','overview');A.match(await p.locator('main').innerText(),/23,460/)});
await check('news HTML remains escaped',async()=>{await emit(p,'research',{section:'news',frame:'D',fetched_at_iso:ts,data:{articles:{articles:{SYNTH:[{heading:'HAL <img src=x onerror="window.pwned=1"> contract',article_link:'https://example.com/hal',published_time:now-1000}]}}}});await nav(p,'research','news');A.match(await p.locator('main').innerText(),/HAL <img/);A.equal(await p.locator('main img').count(),0);A.equal(await p.evaluate(()=>window.pwned),undefined)});
await check('AI exact evidence consent, portfolio opt-out, reply and cancellation',async()=>{await nav(p,'ai','assistant');await p.locator('#ai-share').uncheck();await p.locator('#ai-question').fill('Review HAL market evidence');await click(p,'ai-review');const e=JSON.parse(await p.locator('#modal-body pre').innerText());A.equal(e.evidence.portfolioIncluded,false);A.ok(!JSON.stringify(e).includes('PRIVATE_MEMO'));await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/consent/);A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='ai'))).length,0);await p.locator('#ai-consent').check();await save(p);const req=await p.evaluate(()=>JSON.parse(calls.filter(c=>c[0]==='ai').at(-1)[1]));await emit(p,'ai_result',{id:req.id,data:{reply:'Synthetic answer',portfolioIncluded:false}});A.match(await p.locator('main').innerText(),/Synthetic answer/);await p.locator('#ai-question').fill('Review HAL market evidence again');await click(p,'ai-review');await p.locator('#ai-consent').check();await save(p);await click(p,'ai-cancel');A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='aiCancel'))).length,1)});
await check('FinBERT stays opt-in and light/dark responsive layouts fit',async()=>{A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='finbertInstall'))).length,0);await nav(p,'research','news');await click(p,'model-install');A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='finbertInstall'))).length,1);await p.locator('#settings').click();await p.getByText('Appearance',{exact:true}).click();await p.locator('#theme').selectOption('light');await save(p);A.ok(await p.locator('body.light').count());for(const width of [320,390,768]){await p.setViewportSize({width,height:844});await nav(p,'position','overview');A.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1))}const qa=path.resolve(__dirname,'../../qa');fs.mkdirSync(qa,{recursive:true});await p.setViewportSize({width:390,height:844});await p.screenshot({path:qa+'/today-light.png',fullPage:true});await p.locator('#settings').click();await p.getByText('Appearance',{exact:true}).click();await p.locator('#theme').selectOption('dark');await save(p);await p.screenshot({path:qa+'/today-dark.png',fullPage:true});A.deepEqual(x.errors,[])});

await check('hedge assumptions survive refresh rendering',async()=>{await nav(p,'position','hedge');await p.locator('#hg-budget').fill('12345');await p.locator('#hg-through').fill('2026-11-23');await p.locator('#hg-budget').blur();await emit(p,'research',{section:'status',fetched_at_iso:ts,data:{status:'NORMAL_OPEN'}});A.equal(await p.locator('#hg-budget').inputValue(),'12345');A.equal(await p.locator('#hg-through').inputValue(),'2026-11-23');await emit(p,'idle',{});A.equal(await p.locator('#hg-budget').inputValue(),'12345');A.equal(await p.locator('#hg-through').inputValue(),'2026-11-23');});
await check('resume clears a cancelled loading state without disrupting a focused hedge input',async()=>{
 const input=p.locator('#hg-budget');
 await input.focus();
 const before=await input.inputValue();
 await emit(p,'loading',{});
 A.equal(await p.locator('#refresh').isDisabled(),true);
 A.equal(await input.inputValue(),before);
 A.equal(await input.evaluate(el=>document.activeElement===el),true);
 await emit(p,'lifecycle',{state:'resumed'});
 A.equal(await p.locator('#refresh').isDisabled(),false);
 A.equal(await input.inputValue(),before);
 A.equal(await input.evaluate(el=>document.activeElement===el),true);
 await emit(p,'loading',{});
 await emit(p,'error',{code:'network_unavailable'});
 A.equal(await p.locator('#refresh').isDisabled(),false);
 A.match(await p.locator('#notice').innerText(),/Network unavailable/);
 A.equal(await input.inputValue(),before);
 A.equal(await input.evaluate(el=>document.activeElement===el),true);
 await input.blur();
 await emit(p,'snapshot',snap);
});
await check('option chain displays nested provider volume and OI',async()=>{await emit(p,'snapshot',snap);await nav(p,'technicals','markets');const card=p.locator('section.card').filter({has:p.getByRole('heading',{name:'Option chain',exact:true})});A.match(await card.innerText(),/1,000/);A.match(await card.innerText(),/5,000/);});
await check('new quote invalidates prior computed scenario',async()=>{await nav(p,'position','stress');await p.locator('#sc-spot').fill('4800');await p.locator('#scenario-advanced').evaluate(el=>el.open=true);await p.locator('#sc-iv').fill('30');await click(p,'scenario');A.match(await p.locator('main').innerText(),/Scenario results/);await emit(p,'snapshot',snap);A.match(await p.locator('main').innerText(),/Choose a question to begin/);});
await check('failed persistence keeps saved book intact',async()=>{await nav(p,'position','book');const before=await p.evaluate(()=>JSON.stringify(saved));await click(p,'edit');await p.locator('#leg-entry').fill('4000');await p.evaluate(()=>window.forceSaveFailure=true);await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/synthetic disk failure/);A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);await p.evaluate(()=>window.forceSaveFailure=false);await p.locator('#modal-cancel').click();});
await check('recovery conflicts reject rather than overwrite a newer book',async()=>{await nav(p,'position','journal');await click(p,'recovery');const before=await p.evaluate(()=>{window.rev++;return JSON.stringify(saved)});await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/conflict/);A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);await p.locator('#modal-cancel').click();});
await browser.close();browser=await launch();await check('stale imported confirmation cannot enable hedge ranking',async()=>{const b={...E.emptyBook(),legs:[FUT,PUT],riskProfile:{...E.emptyBook().riskProfile,confirmedAt:ts,confirmedBook:'rev-wrong'}};x=await pageFor({book:b});p=x.page;await nav(p,'position','book');A.match(await p.locator('main').innerText(),/Not confirmed/);await nav(p,'position','hedge');await click(p,'hedge-rank');A.match(await p.locator('#toast').innerText(),/Confirm the current book/);await x.context.close();});
await browser.close();browser=await launch();await check('unlisted saved contract identity survives manual edit',async()=>{x=await pageFor({book:{...E.emptyBook(),legs:[FUT]}});p=x.page;await nav(p,'position','book');await click(p,'edit');A.equal(await p.locator('#leg-listed').inputValue(),'SYNTH_F');await p.locator('#leg-manual').fill('4999');await save(p);A.equal(await p.evaluate(()=>saved.legs[0].instrumentKey),'SYNTH_F');A.deepEqual(x.errors,[]);await x.context.close();});
await browser.close();browser=await launch();await check('v2 migration preserves completed October history and storage keys',async()=>{x=await pageFor({legacy:{...E.emptyBook(),version:2,legs:[FUT,PUT],journal:[{id:'oct',kind:'close',date:'2026-10-27',leg:{...PUT,expiry:'2026-10-27'},exit:.3,fees:12,note:'Closed October'}]}});const b=await x.page.evaluate(()=>saved);A.equal(b.version,4);A.equal(b.journal[0].leg.expiry,'2026-10-27');A.ok(await x.page.evaluate(()=>localStorage.getItem('hal_desk_v2')));A.deepEqual(x.errors,[]);await x.context.close()});
await browser.close();browser=await launch();await check('corrupt saved book withholds misleading zero values',async()=>{x=await pageFor({corrupt:true});await nav(x.page,'position','overview');A.match(await x.page.locator('main').innerText(),/Financial values withheld/);A.ok(!(await x.page.locator('main').innerText()).includes('₹0.00'));await nav(x.page,'technicals','markets');A.deepEqual(x.errors,[]);await x.context.close()});await browser.close();browser=await launch();await check('both manually recorded puts recover from cached key mismatch without changing holdings',async()=>{const p1={...PUT,instrumentKey:null},p2={...PUT,id:'p2',strike:4400,entry:24.1,instrumentKey:null};x=await pageFor({book:{...E.emptyBook(),legs:[p1,p2]}});p=x.page;await emit(p,'connection',{configured:true});const req=await p.evaluate(()=>calls.filter(c=>c[0]==='research').map(c=>JSON.parse(c[1])).find(r=>r.section==='contracts'));A.equal(req.legs.length,2);A.ok(req.legs.every(l=>!Object.prototype.hasOwnProperty.call(l,'instrument_key')));const before=await p.evaluate(()=>JSON.stringify(saved));await emit(p,'research',{section:'contracts',frame:'D',fetched_at_iso:ts,data:{contracts:[4500,4400].map(strike=>({type:'PE',expiry:PUT.expiry,strike,requested_lot_size:150,lot_size:150,verified:false,reason:'instrument_key_mismatch'}))}});await emit(p,'snapshot',{...snap,option_rows:[...snap.option_rows,{strike:4400,put:{instrument_key:'SYNTH_P2',lot_size:150,quote:q(30)}}]});await nav(p,'position','book');A.ok(!(await p.locator('main').innerText()).includes('Exact listed contract unavailable'));A.match(await p.locator('main').innerText(),/₹50.00/);A.match(await p.locator('main').innerText(),/₹30.00/);A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);A.deepEqual(x.errors,[]);await x.context.close();});
await browser.close();browser=await launch();await check('wrong saved expiry stays unavailable and shows provider dates for review',async()=>{x=await pageFor({book:{...E.emptyBook(),legs:[{...PUT,instrumentKey:null,expiry:'2026-11-24'}]}});p=x.page;await emit(p,'snapshot',snap);await nav(p,'position','book');A.match(await p.locator('main').innerText(),/Exact listed contract unavailable/);A.match(await p.locator('main').innerText(),/Provider lists 23 Nov 2026/);A.equal(await p.evaluate(()=>saved.legs[0].expiry),'2026-11-24');A.deepEqual(x.errors,[]);await x.context.close();});
await browser.close();browser=await launch();await check('obsolete chain selection resets to listed expiry and exposes failure inline',async()=>{x=await pageFor();p=x.page;await emit(p,'snapshot',{...snap,option_expiry:'2026-10-27',available_expiries:['2026-10-27']});await emit(p,'connection',{configured:true});await emit(p,'snapshot',{...snap,option_expiry:'2026-10-27',option_rows:[],chain_error:'expiry_not_listed'});await nav(p,'technicals','markets');A.equal(await p.locator('#chain-expiry').inputValue(),PUT.expiry);const calls=await p.evaluate(()=>window.calls.filter(c=>c[0]==='research').map(c=>JSON.parse(c[1])));A.ok(calls.some(r=>r.section==='hedges'&&r.frame===PUT.expiry));await emit(p,'research_error',{key:'hedges:'+PUT.expiry+':consolidated',code:'upstox_permission_denied'});const card=p.locator('section.card').filter({has:p.getByRole('heading',{name:'Option chain',exact:true})});A.match(await card.innerText(),/cannot access this feed/);A.deepEqual(x.errors,[]);await x.context.close();});

await browser.close();browser=await launch();
await check('same-book daily review explains futures and put price moves without recording trades',async()=>{
 const I=require('../app/src/main/assets/insights4.js');
 const b=E.validateBook({...E.emptyBook(),legs:[FUT,PUT]});
 const oldTime=new Date(now-60000).toISOString();
 const oldQ=p=>({...q(p),quote_as_of:oldTime,last_trade_at:oldTime,retrieved_at:oldTime});
 const older={...snap,spot:{...oldQ(4900),prev_close:4870},fetched_at_iso:oldTime,
  futures:[{instrument_key:'SYNTH_F',expiry:FUT.expiry,lot_size:150,quote:oldQ(4990)}],
  option_rows:[{strike:4500,put:{instrument_key:'SYNTH_P',lot_size:150,quote:oldQ(55)}}]};
 const oldMarket=E.normalizeMarket(older),at=now-59000;
 const previous=I.checkpoint({book:b,market:oldMarket,valuation:E.ledger(b,oldMarket,{now:at}),
  risk:E.risk(b,oldMarket,at)},at);
 const x=await pageFor({book:b,cache:{'snapshot:review':{version:1,current:previous}}});
 await nav(x.page,'position','overview');
 await x.page.locator('#portfolio-review > summary').click();
 await emit(x.page,'connection',{configured:true});await emit(x.page,'snapshot',snap);
 const review=x.page.locator('section.card').filter({has:x.page.getByRole('heading',{name:'Since your last visit',exact:true})});
 A.match(await review.innerText(),/2,250.00/);
 await review.locator('summary').filter({hasText:'Per-leg P&L change'}).click();
 const output=await review.innerText();
 A.match(output,/3,000.00/);A.match(output,/750.00/);
 A.match(output,/not realised P&L, fees or causation/i);
 A.equal(await x.page.evaluate(()=>saved.journal.length),0);
 A.deepEqual(x.errors,[]);
 await x.context.close();
});
await check('HAL Desk 5 rollover compares exact fresh futures quotes without changing saved book',async()=>{
 const near={...FUT,expiry:'2026-11-23',instrumentKey:'SYNTH_NEAR'};
 const seed={...E.emptyBook(),legs:[near,PUT]};
 const x=await pageFor({book:seed});
 const packet={...snap,futures:[
  {instrument_key:'SYNTH_NEAR',expiry:'2026-11-23',lot_size:150,quote:q(5000)},
  {instrument_key:'SYNTH_FAR',expiry:'2026-12-29',lot_size:150,quote:q(5030)}]};
 await emit(x.page,'connection',{configured:true});
 await emit(x.page,'snapshot',packet);
 await nav(x.page,'position','risk');
 const original=await x.page.evaluate(()=>JSON.stringify(saved));
 await click(x.page,'v5-rollover');
 await x.page.locator('#ro-next').selectOption('SYNTH_FAR');
 await x.page.locator('#ro-exit').fill('100');
 await x.page.locator('#ro-entry').fill('200');
 await x.page.locator('#ro-slip').fill('1');
 await save(x.page);
 const preview=await x.page.locator('[data-calculation-output]').last().innerText();
 A.match(preview,/Hypothetical futures rollover/);
 A.match(preview,/New futures notional/);
 A.match(preview,/minimum unmatched/i);
 A.match(preview,/margin/i);
 A.equal(await x.page.evaluate(()=>JSON.stringify(saved)),original);
 A.deepEqual(x.errors,[]);
 await x.context.close();
});
await check('daily review saves fresh observations separately and keeps the prior visit fixed',async()=>{
 const I=require('../app/src/main/assets/insights4.js');const b=E.validateBook({...E.emptyBook(),legs:[FUT,PUT]});
 const previous={version:4,savedAt:new Date(now-3600000).toISOString(),quoteAsOf:new Date(now-3601000).toISOString(),bookRevision:I.materialFingerprint(b),spot:4900,open:22000,complete:true,newsURLs:[]};
 x=await pageFor({book:b,cache:{'snapshot:review':{version:1,current:previous}}});p=x.page;
 await nav(p,'position','overview');
 await p.locator('#portfolio-review > summary').click();
 await emit(p,'connection',{configured:true});await emit(p,'snapshot',snap);
 const state=await p.evaluate(()=>({revision:rev,previous,review:reviewCache['snapshot:review'],book:saved}));
 A.equal(state.revision,0);A.equal(state.previous,null);A.equal(state.book.checkpoints.length,0);A.ok(Math.abs(state.review.current.open-23460)<1e-6);
 A.match(await p.locator('main').innerText(),/1,460.00/);
 const baseline=JSON.stringify(state.review);await emit(p,'snapshot',{...snap,spot:{...snap.spot,last_price:4960}});
 A.equal(await p.evaluate(()=>JSON.stringify(reviewCache['snapshot:review'])),baseline);
 await nav(p,'position','book');await nav(p,'position','overview');A.match(await p.locator('main').innerText(),/1,460.00/);
 await emit(p,'lifecycle',{state:'resumed',awayMs:360000});const changed=await p.locator('section.card').filter({has:p.getByRole('heading',{name:'Since your last visit',exact:true})}).innerText();A.match(changed,/₹0.00/);A.ok(!changed.includes('1,460.00'));await emit(p,'snapshot',snap);A.equal(await p.evaluate(()=>rev),0);
 await x.context.close();
});
await browser.close();browser=await launch();
await check('offline, incomplete and failed refreshes do not advance the review baseline',async()=>{
 x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});p=x.page;
 await nav(p,'position','overview');
 await emit(p,'snapshot',{...snap,option_rows:[]});A.equal(await p.evaluate(()=>reviewCache['snapshot:review']),undefined);
 await emit(p,'error',{code:'network_unavailable'});A.equal(await p.evaluate(()=>reviewCache['snapshot:review']),undefined);
 await p.evaluate(()=>window.forceCacheFailure=true);await emit(p,'snapshot',snap);
 A.equal(await p.evaluate(()=>rev),0);A.equal(await p.evaluate(()=>saved.legs.length),2);
 await x.context.close();
});
await browser.close();browser=await launch();
await check('question shortcuts calculate common scenarios and retain explicit IV assumptions',async()=>{
 x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});p=x.page;await emit(p,'snapshot',snap);
 await nav(p,'position','stress');await click(p,'quick-fall');A.equal(await p.locator('#sc-spot').inputValue(),'4702.5');
 A.match(await p.locator('main').innerText(),/Valid put IV unavailable/);
 await p.locator('#scenario-advanced').evaluate(el=>el.open=true);await p.locator('#sc-iv').fill('30');await click(p,'scenario');A.match(await p.locator('main').innerText(),/Scenario results/);
 await click(p,'quick-expiry');A.equal(await p.locator('#sc-horizon').inputValue(),PUT.expiry);A.equal(await p.locator('#sc-iv').inputValue(),'30');
 A.match(await p.locator('main').innerText(),/Scenario results/);A.equal(await p.evaluate(()=>rev),0);
 await x.context.close();
});
await browser.close();browser=await launch();
await check('exposure comparison preserves holdings and history and clears obsolete results',async()=>{
 x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});p=x.page;await emit(p,'snapshot',snap);
 const before=await p.evaluate(()=>JSON.stringify(saved));await nav(p,'position','compare');
 await p.locator('#sc-spot').fill('4455');await p.locator('#scenario-advanced').evaluate(el=>el.open=true);await p.locator('#sc-iv').fill('30');await p.locator('#compare-costs').fill('100');
 await click(p,'compare-reduction');A.match(await p.locator('main').innerText(),/74,150.00/);A.equal(await p.evaluate(()=>JSON.stringify(saved)),before);
 await p.locator('#sc-spot').fill('4600');A.equal(await p.locator('[data-calculation-output]').count(),0);
 await click(p,'compare-reduction');await emit(p,'snapshot',snap);A.equal(await p.locator('[data-calculation-output]').count(),0);
 await x.context.close();
});
await browser.close();browser=await launch();
await check('contextual AI reviews exact evidence before any request and keeps research private',async()=>{
 x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT],notes:[{id:'private',title:'PRIVATE TITLE',text:'PRIVATE MEMO',date:'2026-10-31',category:'Other'}]}});p=x.page;
 await emit(p,'snapshot',snap);await nav(p,'position','book');await click(p,'explain-position');A.equal(await p.locator('#modal').isVisible(),true);
 let packet=JSON.parse(await p.locator('#modal-body pre').innerText());A.equal(packet.evidence.portfolioIncluded,true);
 A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='ai'))).length,0);await p.locator('#modal-cancel').click();
 await emit(p,'research',{section:'news',frame:'D',fetched_at_iso:ts,data:{articles:[{heading:'HAL engine delivery update',article_link:'https://example.org/filing',published_time:now-1000,source:'Synthetic news'}]}});
 await nav(p,'research','news');await click(p,'explain-news');packet=JSON.parse(await p.locator('#modal-body pre').innerText());
 A.equal(packet.evidence.portfolioIncluded,false);A.equal(packet.evidence.news[0].title,'HAL engine delivery update');A.ok(!JSON.stringify(packet).includes('PRIVATE'));
 await p.locator('#ai-consent').check();await save(p);A.equal((await p.evaluate(()=>calls.filter(c=>c[0]==='ai'))).length,1);
 const req=await p.evaluate(()=>JSON.parse(calls.find(c=>c[0]==='ai')[1]));await emit(p,'ai_result',{id:req.id,data:{reply:'Fixture interpretation',portfolioIncluded:false}});
 A.match(await p.locator('main').innerText(),/Fixture interpretation/);await x.context.close();
});
await browser.close();browser=await launch();
await check('HAL business review shows sourced notes, upcoming events and escaped text',async()=>{
 x=await pageFor({book:{...E.emptyBook(),notes:[{id:'event',title:'Engine delivery review <script>bad()</script>',text:'Source reports a delivery milestone.',category:'Deliveries',date:'2026-10-31',eventDate:'2026-11-10',url:'https://example.org/source'}]}});p=x.page;
 await nav(p,'research','company');const text=await p.locator('main').innerText();
 for(const title of ['Order book','Deliveries & execution','Revenue & margins','Cash conversion','Upcoming events'])A.ok(text.includes(title));
 A.match(text,/10 Nov 2026/);A.match(text,/User-entered/);A.equal(await p.locator('main script').count(),0);A.deepEqual(x.errors,[]);await x.context.close();
});
await browser.close();browser=await launch();
await check('updated daily and planning layouts fit phone widths in both themes',async()=>{
 x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});p=x.page;await emit(p,'connection',{configured:true});await emit(p,'snapshot',snap);await emit(p,'research',{section:'news',frame:'D',fetched_at_iso:ts,data:{articles:[{heading:'HAL delivery milestone: evidence to review',article_link:'https://example.org/hal-fixture',published_time:now-1000,source:'Synthetic preview'}]}});
 const qa=path.resolve(__dirname,'../../qa');fs.mkdirSync(qa,{recursive:true});
 for(const theme of ['dark','light']){
  await p.locator('#settings').click();await p.getByText('Appearance',{exact:true}).click();await p.locator('#theme').selectOption(theme);await save(p);
  for(const width of [320,390,768]){await p.setViewportSize({width,height:844});for(const [a,b]of [['position','overview'],['position','book'],['position','stress'],['position','compare'],['research','company']]){
   await nav(p,a,b);A.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),`${theme} ${width} ${a}/${b}`);
   if(width===390)await p.screenshot({path:qa+`/daily-${theme}-${a}${b?'-'+b:''}.png`,fullPage:true});
  }}
 }
 A.deepEqual(x.errors,[]);await x.context.close();
});

await (async()=>{
  await browser.close();
  browser=await launch();
  const leg={id:'qa-future',type:'FUT',expiry:'2026-12-29',lots:2,lotSize:10,entry:1000,manual:null,instrumentKey:'QA_FUTURE'};
  const packet={format:'HALDeskHistory',payload:{sourceId:'qa-summary',sourceName:'Synthetic contract report',mode:'incremental',
    records:[{sourceRow:'7',type:'FUT',contractMonth:'2025-03',units:10,entry:400,exit:303,gross:-970}]},
    charges:{amount:30,asOf:'2026-10-31',source:'Synthetic charge statement'}};
  const run=await pageFor({book:{...E.emptyBook(),legs:[leg]}});
  const p=run.page;
  const main=p.locator('main');
  try{
    await check('history import previews the reconciled net and preserves open contracts',async()=>{
      await nav(p,'history');
      await click(p,'history-import');
      A.equal(await p.evaluate(()=>calls.filter(x=>x[0]==='importHistory').length),1);
      await emit(p,'history_preview',packet);
      await p.locator('#history-include-charges').check();
      A.match(await p.locator('#history-effect').innerText(),/−₹1,000\.00/);
      await p.locator('#modal-save').click();
      A.match(await p.locator('#modal-error').innerText(),/confirm/i);
      A.equal(await p.evaluate(()=>rev),0);
      await p.locator('#history-reviewed').check();
      await save(p);
      const savedState=await p.evaluate(()=>saved);
      A.deepEqual(savedState.legs.map(l=>[l.id,l.lots,l.lotSize,l.entry]),[['qa-future',2,10,1000]]);
      A.equal(savedState.history.records.length,1);
      A.equal(savedState.history.charges.amount,30);
      A.match(await main.innerText(),/−₹1,000\.00/);
    });
    await check('re-import through the history preview keeps one contract and one fee statement',async()=>{
      await emit(p,'history_preview',packet);
      A.match(await p.locator('#modal-body').innerText(),/Already imported\s+1/);
      await p.locator('#history-include-charges').check();
      await p.locator('#history-reviewed').check();
      await save(p);
      A.equal(await p.evaluate(()=>saved.history.records.length),1);
      A.match(await main.innerText(),/−₹1,000\.00/);
    });
    await check('open and lifetime break-even use separate charge scopes and invalidate after a fee correction',async()=>{
      await nav(p,'position','break-even');
      await p.locator('#be-rate').fill('0');
      await p.locator('#be-enter').fill('20');
      await p.locator('#be-exit').fill('10');
      await p.locator('#be-slippage').fill('0');
      await click(p,'be-calculate');
      const results=p.locator('#be-results');
      const row=label=>results.locator('tbody tr').filter({has:p.getByRole('cell',{name:label,exact:true})}).first();
      A.match(await row('Open gross').innerText(),/₹1,000\.00/);
      A.match(await row('Open after costs').innerText(),/₹1,001\.50/);
      A.match(await row('Lifetime recovery').innerText(),/₹1,050\.50/);
      A.match(await row('Lifetime recovery').innerText(),/Current spot unavailable/);
      A.equal(await results.locator('svg').count(),1);
      const card=main.locator('section.card').filter({has:p.getByRole('heading',{name:'Lifetime recovery break-even',exact:true})});
      A.match(await card.innerText(),/₹1,050\.50/);
      await nav(p,'history');
      await click(p,'history-charges');
      await p.locator('#history-fee').fill('50');
      await p.locator('#history-covers').check();
      await save(p);
      await nav(p,'position','break-even');
      A.doesNotMatch(await card.innerText(),/₹1,050\.50/);
      await click(p,'be-calculate');
      A.match(await row('Lifetime recovery').innerText(),/₹1,051\.50/);
    });
    await check('calendar reviews show observation gaps and invoke Android printing only on demand',async()=>{
      await nav(p,'position','overview');
      const review=p.locator('#portfolio-review');if(!(await review.evaluate(el=>el.open)))await review.locator(':scope > summary').click();
      await click(p,'period-review');
      await p.locator('#review-period').selectOption('week');
      A.match(await main.innerText(),/Comparison unavailable/);
      A.match(await main.innerText(),/two distinct saved observations/i);
      A.equal(await p.evaluate(()=>calls.filter(x=>x[0]==='printReview').length),0);
      await click(p,'print-review');
      A.equal(await p.evaluate(()=>calls.filter(x=>x[0]==='printReview').length),1);
      A.deepEqual(run.errors,[]);
    });
  }finally{await run.context.close();}
})();
await browser.close();browser=await launch();
await check('on-device chat is temporary by default and saved only to the private history bridge on opt-in',async()=>{
 const x=await pageFor();
 try{
  const p=x.page;
  await p.evaluate(()=>{
   window.localHistoryFixture=[];
   HALNative.aiHistoryList=()=>JSON.stringify({items:localHistoryFixture});
   HALNative.aiSaveLocal=(id,threadId,question,reply)=>{
    if(window.rejectLocalHistory)return JSON.stringify({error:'synthetic encrypted storage failure'});
    localHistoryFixture.push({id,conversationId:threadId,question,reply,mode:'local',source:'On device',createdAt:new Date().toISOString(),updatedAt:new Date().toISOString()});
    return JSON.stringify({ok:true});
   };
  });
  await nav(p,'ai','assistant');
  A.equal(await p.locator('#ai-save-local').isChecked(),false);
  await p.getByRole('button',{name:'Review my hedge',exact:true}).click();
  A.match(await p.locator('main').innerText(),/Temporary/);
  A.equal(await p.evaluate(()=>localHistoryFixture.length),0);
  await p.locator('#ai-save-local').check();
  await p.getByRole('button',{name:'Review my hedge',exact:true}).click();
  A.match(await p.locator('main').innerText(),/Saved securely/);
  A.equal(await p.evaluate(()=>localHistoryFixture.length),1);
  await p.getByRole('button',{name:'New conversation',exact:true}).click();
  A.equal(await p.locator('#ai-save-local').isChecked(),false);
  await p.getByRole('button',{name:'History',exact:true}).click();
  A.match(await p.locator('#modal-body').innerText(),/never sent as chat context/);
  await click(p,'ai-history-continue');
  A.match(await p.locator('main').innerText(),/Saved securely/);
  A.equal(await p.locator('#ai-use-history').count(),0);
  await p.locator('#ai-save-local').check();
  await p.evaluate(()=>window.rejectLocalHistory=true);
  await p.getByRole('button',{name:'Review my hedge',exact:true}).click();
  A.match(await p.locator('#toast').innerText(),/not saved/);
  A.equal(await p.evaluate(()=>localHistoryFixture.length),1);
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='ai').length),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('chart ranges, default line, optional candle/volume/overlays and fullscreen remain read-only',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page,daily=Array.from({length:370},(_,i)=>[new Date(now-(370-i)*E.DAY).toISOString(),100+i,102+i,99+i,101+i,1000+i]);
  const intraday=Array.from({length:20},(_,i)=>[new Date(now-(20-i)*900000).toISOString(),200+i,202+i,199+i,201+i,100+i]);
  await emit(p,'research',{section:'candles',frame:'D',fetched_at_iso:ts,data:{history:{candles:daily}}});
  await emit(p,'research',{section:'candles',frame:'15m',fetched_at_iso:ts,data:{history:{candles:intraday}}});
  await nav(p,'technicals','markets');
  const chart=p.locator('#market-chart');
  A.equal(await chart.getAttribute('data-style'),'line');
  A.equal(await chart.getAttribute('data-range'),'1M');
  A.equal(await chart.getAttribute('data-bars'),'30');
  A.equal(await p.locator('#chart-volume').isChecked(),false);
  A.equal(await p.locator('#chart-overlays').isChecked(),false);
  await p.getByRole('button',{name:'1Y',exact:true}).click();
  A.equal(await chart.getAttribute('data-bars'),'365');
  await p.getByRole('button',{name:'1W',exact:true}).click();
  A.equal(await chart.getAttribute('data-bars'),'7');
  await p.getByRole('button',{name:'1D',exact:true}).click();
  A.equal(await chart.getAttribute('data-range'),'1D');
  A.ok(Number(await chart.getAttribute('data-bars'))>0);
  await p.getByRole('button',{name:'Candles',exact:true}).click();
  A.equal(await chart.getAttribute('data-style'),'candles');
  await p.locator('#chart-volume').check();
  await p.locator('#chart-overlays').check();
  await p.getByRole('button',{name:'Fullscreen',exact:true}).click();
  A.equal(await p.locator('.atlas-chart-panel.is-fullscreen').count(),1);
  // Poll dimensions through Playwright's locator API, not waitForFunction's
  // injected eval. The production CSP intentionally disallows unsafe-eval.
  const assertChartWidth=async(expected=null)=>{
   let last=null;
   for(let attempt=0;attempt<100;attempt++){
    last=await chart.evaluate(e=>({outer:e.clientWidth,inner:e.firstElementChild?.clientWidth??0}));
    if(last.outer>0&&Math.abs(last.outer-last.inner)<=1&&(expected===null||last.outer===expected))return;
    await new Promise(resolve=>setTimeout(resolve,50));
   }
   A.fail('Chart did not resize: '+JSON.stringify(last)+' expected '+expected);
  };
  await p.setViewportSize({width:768,height:500});
  await assertChartWidth();
  await chart.evaluate(e=>{e.style.width='240px';});
  await assertChartWidth(240);
  await p.setViewportSize({width:390,height:844});
  await p.evaluate(()=>HALApp.back());
  A.equal(await p.locator('.atlas-chart-panel.is-fullscreen').count(),0);
  A.equal(await p.locator('#chart-overlays').isChecked(),true);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await check('settings are committed atomically; a failed database write does not change privacy or density',async()=>{
 const x=await pageFor({book:E.emptyBook()});
 try{
  const p=x.page;await p.locator('#settings').click();
  await p.getByText('Appearance',{exact:true}).click();
  await p.locator('#financial-privacy').check();
  await p.locator('#display-density').selectOption('Compact');
  await p.locator('#theme').selectOption('light');
  await p.evaluate(()=>window.forceSaveFailure=true);
  await p.locator('#modal-save').click();
  A.match(await p.locator('#modal-error').innerText(),/synthetic disk failure/);
  A.equal(await p.locator('body.light').count(),0);
  A.equal(await p.locator('body').getAttribute('data-density'),'Balanced');
  A.equal(await p.evaluate(()=>localStorage.getItem('hal55_privacy')),null);
  A.equal(await p.evaluate(()=>rev),0);
  await p.evaluate(()=>window.forceSaveFailure=false);
  await save(p);
  A.equal(await p.locator('body.light').count(),1);
  A.equal(await p.locator('body').getAttribute('data-density'),'Compact');
  A.match(await p.locator('main').innerText(),/Financial privacy is on/);
  const prefs=await p.evaluate(()=>saved.preferences);
  A.equal(prefs.privacy,'on');A.equal(prefs.density,'Compact');A.equal(prefs.theme,'light');
  await nav(p,'position','overview');
  A.match(await p.locator('main').innerText(),/Financial privacy is on/);
  A.equal(await p.locator('[data-action="native-portfolio"]').count(),0);
  A.equal(await p.locator('[data-action="open-native-terminal"]').count(),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('session P&L requires explicitly reconciled lots, marks and charges; does not write book',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page;await emit(p,'snapshot',snap);await nav(p,'position','overview');
  const report=p.locator('#session-pnl');
  A.match(await report.innerText(),/Unavailable/);
  await click(p,'session-reconcile');
  await p.locator('#session-prior').fill('2026-10-30');
  await p.locator('#session-lots-0').fill('2');
  await p.locator('#session-mark-0').fill('4900');
  await p.locator('#session-lots-1').fill('0');
  await p.locator('#session-charges').fill('100');
  await p.locator('#modal-save').click();
  A.match(await p.locator('#modal-error').innerText(),/Confirm/);
  await p.locator('#session-confirm').check();await save(p);
  A.match(await report.innerText(),/31,565\.00/);
  A.match(await report.innerText(),/Manually reconciled/);
  A.equal(await p.evaluate(()=>rev),0);
  await emit(p,'error',{code:'network_unavailable'});
  A.match(await report.innerText(),/Unavailable/);
  A.match(await report.innerText(),/Market refresh needs review/);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('redacted diagnostics preview and export exclude raw provider errors and saved financial data',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page;
  await p.evaluate(()=>HALNative.exportDiagnostics=(json)=>calls.push(['exportDiagnostics',json]));
  await emit(p,'snapshot',snap);
  await emit(p,'error',{code:'PRIVATE_RAW_PROVIDER_ERROR'});
  await p.locator('#settings').click();
  await p.getByText('About and diagnostics',{exact:true}).click();
  await click(p,'diagnostics');
  const preview=await p.locator('#modal-body pre').innerText();
  const report=JSON.parse(preview);
  A.equal(report.failure,'other');
  A.equal(report.needsReview,1);
  A.ok(!preview.includes('PRIVATE_RAW_PROVIDER_ERROR'));
  A.ok(!preview.includes('SYNTH_F'));
  A.ok(!preview.includes('4927.35'));
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='exportDiagnostics').length),0);
  await save(p);
  const exported=await p.evaluate(()=>JSON.parse(calls.find(c=>c[0]==='exportDiagnostics')[1]));
  A.deepEqual(exported,report);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('three-copy recovery requires exact reviewed snapshot, current revision and explicit confirmation',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page;
  await p.evaluate(()=>{
   const old={...saved,legs:[saved.legs[0]],journal:[]};
   window.copyCalls=[];
   HALNative.recoveryCopies=()=>JSON.stringify({ok:true,supported:true,revision:rev,items:[
    {revision:4,updatedAt:Date.now(),valid:true,legs:2,journal:0},
    {revision:3,updatedAt:Date.now()-1000,valid:true,legs:1,journal:0},
    {revision:2,updatedAt:Date.now()-2000,valid:false}]});
   HALNative.recoveryCopy=(selected,expected)=>JSON.stringify({ok:selected===3&&expected===5,book:old,digest:'synthetic-digest'});
   HALNative.restoreRecoveryCopy=(selected,digest,expected)=>{
    copyCalls.push([selected,digest,expected]);
    if(selected!==3||digest!=='synthetic-digest'||expected!==rev)return JSON.stringify({ok:false,message:'conflict'});
    saved=old;return JSON.stringify({ok:true,book:saved,revision:++rev});
   };
  });
  // Establish five revisions through the ordinary saved settings workflow.
  for(let i=0;i<5;i++){
   await p.locator('#settings').click();await save(p);
  }
  await p.evaluate(()=>{HALNative.recoveryCopies=()=>JSON.stringify({ok:true,supported:true,revision:rev,items:[
    {revision:4,updatedAt:Date.now(),valid:true,legs:2,journal:0},
    {revision:3,updatedAt:Date.now()-1000,valid:true,legs:1,journal:0},
    {revision:2,updatedAt:Date.now()-2000,valid:false}]});});
  await p.locator('#settings').click();await p.getByText('Backup and restore',{exact:true}).click();await click(p,'recovery');
  A.equal(await p.locator('[data-action="recovery-copy-preview"]').count(),2);
  A.match(await p.locator('#modal-body').innerText(),/Invalid checksum or content/);
  await p.locator('[data-action="recovery-copy-preview"][data-id="3"]').click();
  await p.locator('#modal-save').click();
  A.match(await p.locator('#modal-error').innerText(),/Confirm replacement/);
  A.equal(await p.evaluate(()=>copyCalls.length),0);
  await p.locator('#restore-copy-confirm').check();await save(p);
  A.deepEqual(await p.evaluate(()=>copyCalls),[[3,'synthetic-digest',5]]);
  A.equal(await p.evaluate(()=>saved.legs.length),1);
  A.equal(await p.evaluate(()=>rev),6);A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('Room recovery redirects to encrypted copies and never offers legacy replacement',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page;
  await p.evaluate(()=>{
   HALNative.recoveryCopies=()=>JSON.stringify({ok:true,supported:false,nativeRecoveryRequired:true});
   HALNative.roomEncryptedCopies=()=>JSON.stringify({ok:true,supported:true,items:[]});
   HALNative.previousBook=()=>{calls.push(['unexpectedPrevious']);return JSON.stringify({ok:false});};
   HALNative.restorePreviousBook=()=>{calls.push(['unexpectedRestore']);return JSON.stringify({ok:false});};
  });
  await p.locator('#settings').click();await p.getByText('Backup and restore',{exact:true}).click();await click(p,'recovery');
  await p.getByText('Encrypted native recovery copies',{exact:true}).waitFor({state:'visible'});
  A.equal(await p.locator('#modal-save').isVisible(),false);
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0].startsWith('unexpected')).length),0);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await check('linked futures and put rollover comparison is read-only and recording requires actual confirmed executions',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page;
  await emit(p,'snapshot',{...snap,futures:[...snap.futures,{instrument_key:'SYNTH_FAR_BUNDLE',expiry:'2027-01-27',lot_size:150,quote:q(5030)}],
   held_contracts:[{instrument_key:'SYNTH_P_FAR_BUNDLE',type:'PE',expiry:'2027-01-27',strike:4400,lot_size:150,quote:q(60)}]});
  await nav(p,'position','risk');await click(p,'bundle-roll');
  async function fillLeg(i,old,target,lots){
   const k='#br-'+i+'-';
   await p.locator(k+'old').selectOption(old);await p.locator(k+'new').selectOption(target);
   await p.locator(k+'lots').fill(String(lots));await p.locator(k+'exitfee').fill('10');await p.locator(k+'entryfee').fill('20');
  }
  await fillLeg(0,'f','SYNTH_FAR_BUNDLE',1);await fillLeg(1,'p','SYNTH_P_FAR_BUNDLE',1);
  await save(p);A.match(await p.locator('main').innerText(),/Linked rollover comparison/);
  A.equal(await p.evaluate(()=>rev),0);
  await click(p,'record-bundle-roll');await fillLeg(0,'f','SYNTH_FAR_BUNDLE',1);await fillLeg(1,'p','SYNTH_P_FAR_BUNDLE',1);
  A.equal(await p.locator('#br-0-exit').inputValue(),'');
  await p.locator('#br-0-exit').fill('4990');await p.locator('#br-0-entry').fill('5040');
  await p.locator('#br-1-exit').fill('48');await p.locator('#br-1-entry').fill('65');
  await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/Confirm/);
  A.equal(await p.evaluate(()=>rev),0);
  await p.locator('#br-confirm').check();await save(p);
  const stored=await p.evaluate(()=>saved);
  A.equal(await p.evaluate(()=>rev),1);A.equal(stored.journal.length,4);
  A.equal(stored.legs.find(l=>l.id==='f').lots,1);
  A.equal(stored.legs.find(l=>l.instrumentKey==='SYNTH_FAR_BUNDLE').entry,5040);
  A.equal(stored.legs.find(l=>l.instrumentKey==='SYNTH_P_FAR_BUNDLE').entry,65);
  A.equal(stored.legs.filter(l=>l.rolloverGroup).length,2);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('encrypted AI archive is separate from book backup and restored only after merge consent',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page,password='synthetic-archive-password';
  await p.evaluate(()=>{
   window.archiveItems=[{id:'a1',conversationId:'a-thread',question:'PRIVATE_ARCHIVE_QUESTION',reply:'PRIVATE_ARCHIVE_ANSWER',mode:'copilot',source:'Synthetic',pinned:true,createdAt:new Date().toISOString(),updatedAt:new Date().toISOString()}];
   HALNative.aiHistoryList=()=>JSON.stringify({schema:1,items:archiveItems});
   HALNative.aiArchiveReview=raw=>JSON.stringify({added:1,duplicates:0,expired:0,ticket:'synthetic-review'});
   HALNative.aiArchiveMerge=(raw,ticket)=>{calls.push(['archiveMerge',ticket]);archiveItems=JSON.parse(raw).items.map(x=>({...x,archiveOnly:true}));return JSON.stringify({added:1});};
  });
  await nav(p,'ai','assistant');await click(p,'ai-history');await click(p,'ai-archive-export');
  await p.locator('#archive-password').fill(password);await p.locator('#archive-repeat').fill(password);await save(p);
  let envelope=null;const deadline=Date.now()+15000;
  do{
   envelope=await p.evaluate(()=>{const c=calls.find(c=>c[0]==='exportBackup');return c?JSON.parse(c[1]):null;});
   if(envelope)break;
   await new Promise(resolve=>setTimeout(resolve,50));
  }while(Date.now()<deadline);
  A.ok(envelope);A.equal(envelope.format,'HAL Atlas encrypted AI archive');
  A.ok(!JSON.stringify(envelope).includes('PRIVATE_ARCHIVE'));
  const doc=await p.evaluate(({envelope,password})=>HALPortable.unlockArchive(envelope,password),{envelope,password});
  A.equal(doc.items[0].reply,'PRIVATE_ARCHIVE_ANSWER');
  A.equal(await p.evaluate(async({envelope,password})=>{try{await HALPortable.unlock({...envelope,format:HALPortable.format},password);return false;}catch(_){return true;}},{envelope,password}),true);
  await emit(p,'import_preview',envelope);
  await p.locator('#archive-password').fill(password);await save(p);
  await p.locator('#archive-confirm').waitFor({state:'visible',timeout:15000});
  await p.locator('#modal-save').click();A.match(await p.locator('#modal-error').innerText(),/Confirm/);
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='archiveMerge').length),0);
  await p.locator('#archive-confirm').check();await save(p);
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='archiveMerge').length),1);
  await click(p,'ai-history');A.match(await p.locator('#modal-body').innerText(),/Restored archive/);
  A.equal(await p.locator('[data-action="ai-history-continue"]').count(),0);
  A.equal(await p.evaluate(()=>rev),0);A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('Room archive encrypts native-only records and opens in inspection-only mode',async()=>{
 const x=await pageFor({book:{...E.emptyBook(),legs:[FUT,PUT]}});
 try{
  const p=x.page,password='synthetic-room-password';
  await p.evaluate(()=>{HALNative.roomNativeArchive=()=>JSON.stringify({ok:true,supported:true,archive:{schema:1,roomSchema:2,positions:[{id:'PRIVATE_NATIVE_SHORT',payload:'{"side":"SELL","type":"CE"}'}],ledger:[{id:'native-ledger',payload:'{}',grossPaise:'9007199254740993',feesPaise:'15'}],alerts:[]}});});
  await p.locator('#settings').click();await p.getByText('Backup and restore',{exact:true}).click();await click(p,'room-archive');
  await p.locator('#room-password').fill(password);await p.locator('#room-repeat').fill(password);await save(p);
  let envelope=null;const deadline=Date.now()+15000;
  do{
   envelope=await p.evaluate(()=>{const c=calls.find(c=>c[0]==='exportBackup');return c?JSON.parse(c[1]):null;});
   if(envelope)break;
   await new Promise(resolve=>setTimeout(resolve,50));
  }while(Date.now()<deadline);
  A.ok(envelope);A.equal(envelope.format,'HAL Atlas encrypted Room archive');
  A.ok(!JSON.stringify(envelope).includes('PRIVATE_NATIVE_SHORT'));
  const doc=await p.evaluate(({envelope,password})=>HALPortable.unlockRoom(envelope,password),{envelope,password});
  A.equal(doc.ledger[0].grossPaise,'9007199254740993');
  await emit(p,'import_preview',envelope);await p.locator('#room-password').fill(password);await save(p);
  await p.getByText('Room archive verified · no restore',{exact:true}).waitFor({state:'visible',timeout:15000});
  A.equal(await p.locator('#modal-save').isVisible(),false);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('empty Room restore review requires confirmation and cancels on dismissal',async()=>{
 const x=await pageFor({book:E.emptyBook()});
 try{
  const p=x.page,password='synthetic-room-password';
  const envelope=await p.evaluate(async password=>{
   HALNative.roomArchiveReview=()=>JSON.stringify({ok:true,supported:true,emptyRestoreEligible:true,restoreTicket:'reviewed-only',groups:{positions:{covered:true,identical:0,different:0,archiveOnly:1,localOnly:0}}});
   HALNative.cancelRoomRestoreReview=()=>calls.push(['cancelRoomRestoreReview']);
   HALNative.restoreEmptyRoom=ticket=>{calls.push(['restoreEmptyRoom',ticket]);return JSON.stringify({ok:false,restored:false});};
   return HALPortable.sealRoom({schema:3,roomSchema:2,positions:[{}],ledger:[],alerts:[],controls:[],legacySource:{}},password);
  },password);
  await emit(p,'import_preview',envelope);await p.locator('#room-password').fill(password);await save(p);
  await p.getByText('Review empty-database restore',{exact:true}).waitFor({state:'visible',timeout:15000});
  await p.locator('#modal-save').click();
  A.match(await p.locator('#modal-error').innerText(),/Confirm the empty-database recovery/);
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='restoreEmptyRoom').length),0);
  await p.locator('#modal-cancel').click();
  A.equal(await p.evaluate(()=>calls.filter(c=>c[0]==='cancelRoomRestoreReview').length),1);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await check('notification inbox includes undated funding warnings and fresh threshold prompts without duplicate entries',async()=>{
 const b=E.emptyBook();b.legs=[FUT,PUT];b.riskProfile.reviewBelow=5000;
 const x=await pageFor({book:b});
 try{
  const p=x.page;await emit(p,'snapshot',snap);
  await p.locator('#notifications').click();
  A.match(await p.locator('#modal-body').innerText(),/Margin and liquidity snapshot not recorded/);
  A.match(await p.locator('#modal-body').innerText(),/Lower review threshold crossed/);
  A.equal(await p.locator('#modal-body h2').filter({hasText:'Lower review threshold crossed'}).count(),1);
  await p.locator('#modal-cancel').click();
  await emit(p,'snapshot',snap);await p.locator('#notifications').click();
  A.equal(await p.locator('#modal-body h2').filter({hasText:'Lower review threshold crossed'}).count(),1);
  A.equal(await p.evaluate(()=>rev),0);
  A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
await browser.close();browser=await launch();
await check('saved conversation names are searchable and naming never changes the book',async()=>{
 const x=await pageFor();
 try{
  const p=x.page;
  await p.evaluate(()=>{
   window.namedItems=[{id:'named1',conversationId:'thread1',question:'Synthetic question',reply:'Synthetic answer',mode:'local',createdAt:new Date().toISOString(),updatedAt:new Date().toISOString()}];
   HALNative.aiHistoryList=()=>JSON.stringify({items:namedItems});
   HALNative.aiHistoryRename=(id,title)=>{namedItems=namedItems.map(x=>x.conversationId===id?{...x,threadTitle:title}:x);return JSON.stringify({items:namedItems});};
  });
  await nav(p,'ai','assistant');await click(p,'ai-history');await click(p,'ai-history-rename');
  await p.locator('#thread-title').fill('December hedge review');await save(p);
  await click(p,'ai-history');await p.locator('#ai-history-query').fill('December hedge');await click(p,'ai-history-search');
  A.match(await p.locator('#modal-body').innerText(),/December hedge review/);
  A.match(await p.locator('#modal-body').innerText(),/Synthetic question/);
  A.equal(await p.evaluate(()=>rev),0);A.deepEqual(x.errors,[]);
 }finally{await x.context.close();}
});
console.log(`${checks} UI integration checks passed (synthetic bridge, not Android device tests).`)
}finally{await browser.close()}})().catch(e=>{console.error(e);process.exit(1)});
