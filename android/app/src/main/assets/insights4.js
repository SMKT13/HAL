/* HAL Desk 4: local research evidence. No networking, credentials, or trading actions. */
(function(root){
'use strict';
const finite=x=>typeof x==='number'&&Number.isFinite(x);
const number=x=>finite(x)?x:null;
const stamp=x=>typeof x==='string'&&Number.isFinite(Date.parse(x))?new Date(Date.parse(x)).toISOString():null;
const text=(x,n=200)=>typeof x==='string'?x.replace(/[\u0000-\u001f\u007f]/g,' ').trim().slice(0,n):null;
const array=x=>Array.isArray(x)?x:[];
const iso=now=>new Date(now).toISOString();
function safeURL(value){
 try{const u=new URL(value);return u.protocol==='https:'&&!u.username&&!u.password?u.href:null;}catch(_){return null;}
}
function select(source,keys){const out={};for(const k of keys){const x=source?.[k];if(typeof x==='boolean'||x===null||finite(x))out[k]=x;else if(typeof x==='string')out[k]=text(x,300);}return out;}
function canonical(value){
 if(value===null||typeof value!=='object')return JSON.stringify(value);
 if(Array.isArray(value))return '['+value.map(canonical).join(',')+']';
 return '{'+Object.keys(value).sort().map(k=>JSON.stringify(k)+':'+canonical(value[k])).join(',')+'}';
}
function fingerprint(value){let h=2166136261;const s=canonical(value);for(let i=0;i<s.length;i++){h^=s.charCodeAt(i);h=Math.imul(h,16777619);}return 'rev-'+(h>>>0).toString(16).padStart(8,'0');}
function contract(leg){const out=select(leg,['id','type','expiry','strike','lots','lotSize','entry','manual','manualAt','instrumentKey']);if(leg?.openedDate)out.openedDate=leg.openedDate;return out;}
function confirmationFingerprint(book){
 return fingerprint({legs:array(book?.legs).map(contract),journal:array(book?.journal).map(j=>({id:j.id,kind:j.kind,date:j.date,leg:j.leg?contract(j.leg):null,exit:number(j.exit),fees:number(j.fees),amount:number(j.amount)})),legacy:select(book?.legacy,['realized','costs']),funding:select(book?.funding,['margin','free','at']),markMode:book?.preferences?.markMode||'ltp',riskProfile:select(book?.riskProfile,['capital','maxLoss','hedgeBudget','reserve','minCoverage','maxMarginUsage','reviewBelow','reviewAbove','expiryWarningDays'])});
}
function materialFingerprint(book){
 const approved=confirmationFingerprint(book), history=book?.history;
 if(!history || !(array(history.records).length || history.charges || array(history.excludedJournalIds).length || history.excludeLegacyRealized)) return approved;
 const rows=array(history.records).map(r=>select(r,['id','type','contractMonth','expiry','strike','units','entry','exit','gross','date']));
 const charges=select(history.charges,['amount','asOf','coversExisting']);
 return fingerprint({approved,rows,charges,omitted:array(history.excludedJournalIds).slice().sort(),excludeLegacy:history.excludeLegacyRealized===true});
}
function isBookConfirmed(book,now=Date.now()){const at=Date.parse(book?.riskProfile?.confirmedAt);return Number.isFinite(at)&&at<=now+60000&&book?.riskProfile?.confirmedBook===confirmationFingerprint(book);}
function marketEvidence(market={}){
 const quote=q=>{if(!q||typeof q!=='object')return null;return select(q,['instrumentKey','symbol','price','last_price','change','changePct','prevClose','previousClose','quoteAt','tradeAt','retrievedAt','source','status','cached','lastSuccess','lastFailure','error']);};
 return {spot:quote(market.spot),nifty:quote(market.nifty),vix:quote(market.vix),status:select(market.status,['state','status','market','exchange','source','asOf','retrievedAt']),lastSuccess:stamp(market.lastSuccess),lastFailure:stamp(market.lastFailure),failureReason:text(market.error||market.failureReason)};
}
function normalizeNews(raw){
 return array(raw).filter(n=>n&&typeof n==='object'&&!Array.isArray(n)).map(n=>({id:text(n.id,120),title:text(n.title||n.headline,260),url:safeURL(n.url||n.link),source:text(n.source,100),publishedAt:stamp(n.publishedAt||n.published_at||n.date),retrievedAt:stamp(n.retrievedAt||n.retrieved_at),eventDate:typeof n.eventDate==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(n.eventDate)&&stamp(n.eventDate)?.slice(0,10)===n.eventDate?n.eventDate:null,official:n.official===true,topic:text(n.topic,60),summary:text(n.summary,500)})).filter(n=>n.title);
}
// Group related reports conservatively. A shared programme alone, or a
// repeated generic headline weeks later, is not evidence of the same event.
function orderSignature(article){
 const words=(article.title+' '+(article.summary||'')).toLowerCase().replace(/(\d),(?=\d)/g,'$1');
 if(!/\b(?:order|orders|contract|contracts|deal|award|awarded)\b/.test(words))return null;
 const programmes=new Set((words.match(/\b(?:tejas|dhruv|prachand|su[ -]?30mki|htt[ -]?40|dornier|luh|lch)\b/g)||[]).map(p=>p.replace(/[ -]/g,'')));
 const amounts=new Set(),pattern=/(?:₹|rs\.?|inr)?\s*(\d+(?:\.\d+)?)\s*(?:crores?|cr)\b/g;
 let match;while((match=pattern.exec(words))!==null){const amount=Number(match[1]);if(finite(amount)&&amount>0)amounts.add(amount);}
 return programmes.size===1&&amounts.size===1?JSON.stringify([[...programmes][0],[...amounts][0]]):null;
}
function newsGroups(raw){
 const groups=[],articles=normalizeNews(raw).sort((a,b)=>Number(b.official)-Number(a.official));
 const titleKey=n=>n.title.toLowerCase().replace(/\bhal\b/g,'hindustan aeronautics').replace(/[^a-z0-9]+/g,' ').trim();
 const nearby=(a,b)=>!!a.publishedAt&&!!b.publishedAt&&Math.abs(Date.parse(a.publishedAt)-Date.parse(b.publishedAt))<=3*86400000;
 const compatible=(a,b)=>!a.eventDate||!b.eventDate||a.eventDate===b.eventDate;
 for(const n of articles){
  const title=titleKey(n),signature=orderSignature(n);
  const exact=groups.filter(g=>g.title===title&&compatible(n,g.item)&&(!n.publishedAt||!g.item.publishedAt||nearby(n,g.item)));
  let hit=exact.length===1?exact[0]:null;
  if(!hit&&!n.official&&signature&&exact.length===0){
   const candidates=groups.filter(g=>g.item.official&&g.signature===signature&&nearby(n,g.item)&&compatible(n,g.item));
   if(candidates.length===1)hit=candidates[0];
  }
  if(hit)hit.item.duplicates.push(n);
  else groups.push({title,signature,item:{...n,duplicates:[]}});
 }
 return groups.map(g=>g.item).sort((a,b)=>(Date.parse(b.publishedAt)||0)-(Date.parse(a.publishedAt)||0));
}
function technicalEvidence(t={}){
 const out=select(t,['bias','frame','completedCount','vol','asOf','interval','bars','ready','stale','reason','trend','momentum','sma20','sma50','sma200','ema12','ema26','rsi','rsi14','atr','atr14','mfi','mfi14','historicalVolatility','hv','volumeTrend']);
 if(finite(t.macd))out.macd={value:t.macd,signal:number(t.signal),histogram:number(t.hist)};if(finite(t.bbMid))out.bollinger={lower:number(t.bbLow),middle:t.bbMid,upper:number(t.bbHigh)};if(finite(t.pivot))out.pivots=select(t,['pivot','r1','r2','s1','s2']);for(const k of ['macd','bollinger','pivots'])if(t[k]&&typeof t[k]==='object')out[k]=select(t[k],['value','macd','signal','histogram','upper','middle','lower','pivot','r1','r2','r3','s1','s2','s3']);
 for(const k of ['support','resistance']){const v=t[k];out[k]=finite(v)?v:array(v).filter(finite).slice(0,5);}
 return out;
}
function valuationEvidence(v={}){
 // Keep incomplete financial totals out of the *first* consent preview, not only
 // the later Android sanitizer. Retain a visible incompleteness marker.
 const complete=v.complete===true;
 return {...(complete?select(v,['open','realized','charges','net','openPutPremium','settlements','fundingMovements']):{}),
  complete,
  rows:complete?array(v.rows).slice(0,30).map(r=>({leg:contract(r.leg||{}),units:number(r.units),pnl:number(r.pnl),mark:select(r.mark,['price','source','quoteAt','tradeAt','retrievedAt','status'])})):[]
 };
}
function riskEvidence(r={}){
 return {...select(r,['futureUnits','putUnits','coveredUnits','uncoveredUnits','coverage','delta','theta','greeksComplete','nextExpiry']),warnings:array(r.warnings).slice(0,12).map(w=>typeof w==='string'?text(w,220):select(w,['code','title','detail'])),distribution:array(r.distribution).slice(0,30).map(x=>select(x,['expiry','strike','units','lots','type']))};
}
function scenarioEvidence(s){return array(s).slice(0,12).map(x=>{
 const complete=x.complete===true;
 return {...select(x,complete?['total','horizon','spot','shock','ivShift','rate','dividend']:['horizon','spot','shock','ivShift','rate','dividend']),
  complete,errors:array(x.errors).map(v=>text(v,160)).slice(0,5),
  assumptions:array(x.assumptions).map(v=>text(v,200)).slice(0,6),
  rows:complete?array(x.rows).slice(0,30).map(r=>({leg:contract(r.leg||{}),modelPrice:number(r.modelPrice),pnl:number(r.pnl),iv:number(r.iv)})):[]
 };
});}
function fundamentalEvidence(f={}){
 const profile=select(f.profile,['name','symbol','sector','industry','description','source','retrievedAt']);profile.url=safeURL(f.profile?.url);
 const metrics=array(f.metrics).slice(0,30).map(m=>({...select(m,['label','value','unit','period','source','retrievedAt','kind']),url:safeURL(m.url)})).filter(m=>m.label&&(m.kind==='provider'||m.kind==='derived'));
 return {profile,metrics};
}
function providerFundamentals(packet){
 const metrics=[],data=packet?.data||{},retrievedAt=stamp(packet?.fetched_at_iso),source='Upstox official API';
 function walk(v,path,context={},depth=0){if(depth>8||metrics.length>=30)return;if(Array.isArray(v)){v.slice(0,20).forEach((x,i)=>walk(x,path+' ['+(i+1)+']',context,depth+1));return;}if(v&&typeof v==='object'){const c={period:v.period??v.reporting_period??v.fiscal_year??v.year??context.period,unit:v.unit??v.units??v.currency??context.unit};for(const [k,x]of Object.entries(v))walk(x,path+' / '+k,c,depth+1);}else if(finite(v))metrics.push({label:path,value:v,period:context.period==null?null:String(context.period),unit:context.unit==null?null:String(context.unit),source,retrievedAt,kind:'provider'});}
 for(const k of ['income','annual','ratios','balance','cash','shareholding'])if(data[k])walk(data[k],k);
 return {profile:{symbol:'HAL',source,retrievedAt},metrics};
}
function evidencePacket(input={},options={}){
 const now=options.now??Date.now(),mode=options.mode||'research';
 if(!['research','copilot','deliberate'].includes(mode))throw Error('Unknown AI review mode.');
 const includePortfolio=mode!=='research'&&options.includePortfolio===true;
 const market=marketEvidence(input.market||{}),news=normalizeNews(input.news).slice(0,12);
 const sources=new Map();for(const n of news)if(n.url)sources.set(n.url,{label:n.source||n.title,url:n.url,publishedAt:n.publishedAt,retrievedAt:n.retrievedAt});
 for(const s of array(input.sources)){const url=safeURL(s.url);if(url)sources.set(url,{label:text(s.label||s.title||s.source,150),url,publishedAt:stamp(s.publishedAt),retrievedAt:stamp(s.retrievedAt)});}
 const packet={schemaVersion:4,generatedAt:iso(now),quoteAsOf:market.spot?.quoteAt||null,portfolioIncluded:includePortfolio,market,technical:technicalEvidence(input.technical),fundamentals:fundamentalEvidence(input.fundamentals),news,sources:[...sources.values()].slice(0,20)};
 if(includePortfolio){
  packet.bookRevision=materialFingerprint(input.book);
  packet.portfolio={confirmedAt:isBookConfirmed(input.book,now)?stamp(input.book.riskProfile.confirmedAt):null,legs:array(input.book?.legs).slice(0,30).map(contract)};
  packet.valuation=valuationEvidence(input.valuation||input.ledger);
  packet.risk=riskEvidence(input.risk);
  packet.scenarios=scenarioEvidence(input.scenarios);
  packet.funding=select(input.funding||input.book?.funding,['margin','free','at','source']);
  packet.coach=coach(input,now).map(x=>select(x,['code','severity','title','detail']));
 }
 let serialized=JSON.stringify(packet);
 if(serialized.length>23000){packet.news=packet.news.slice(0,5);packet.scenarios=packet.scenarios?.slice(0,4);serialized=JSON.stringify(packet);}
 if(serialized.length>24000)throw Error('Evidence exceeds the safe request limit. Review fewer legs or scenarios.');
 return packet;
}
function coach(input={},now=Date.now()){
 const book=input.book||{},risk=input.risk||{},valuation=input.valuation||input.ledger||{},market=input.market||{},items=[];
 const add=(code,severity,title,detail)=>items.push({code,severity,title,detail});
 if(!array(book.legs).length)add('EMPTY_BOOK','info','Research is available','No current holdings are assumed. Record and confirm your actual broker position before position analysis.');
 else {
  if(!isBookConfirmed(book,now))add('CONFIRM_BOOK','review','Confirm the saved book','Compare every expiry, strike, quantity and entry against your broker.');
  if(valuation.complete===false)add('INCOMPLETE_MARKS','review','Basket P&L is unavailable','One or more necessary marks are missing or invalid. Review each leg; missing values are not zero.');
  if(finite(risk.coverage)&&risk.coverage<100)add('QUANTITY_GAP','review','Protection quantity is incomplete',`${risk.uncoveredUnits??'Some'} futures units are uncovered. Quantity coverage does not guarantee a loss limit.`);
  if(risk.greeksComplete===false)add('GREEKS_INCOMPLETE','info','Net Greeks are unavailable','Required contract Greeks are missing or invalid.');
  for(const w of array(risk.warnings)){const title=typeof w==='string'?w:w.title;add(w.code||'RISK_REVIEW','review',text(title,120),text(typeof w==='string'?w:w.detail,300));}
  const funding=input.funding||book.funding||{},at=Date.parse(funding.at);
  if(!Number.isFinite(at)||at>now+60000||now-at>86400000)add('FUNDING_STALE','review','Review margin and available funds','The latest manual funding snapshot is missing, future-dated or over 24 hours old. Broker margin can change.');
 }
 const spot=market.spot||{},quoted=Date.parse(spot.quoteAt),trade=Date.parse(spot.tradeAt);
 if(!Number.isFinite(quoted))add('SOURCE_TIME_MISSING','review','Quote time is unavailable','HTTP retrieval time does not establish a fresh exchange quote.');
 else if(quoted>now+60000||Number.isFinite(trade)&&trade>now+60000)add('CLOCK_MISMATCH','review','Check source and device clocks','A source timestamp is ahead of this device.');
 else if(now-quoted>120000)add('QUOTE_STALE','info','Using an older observation','The last quote is older than two minutes. Review the source timestamp and official market status.');
 if(market.lastFailure&&(!market.lastSuccess||Date.parse(market.lastFailure)>Date.parse(market.lastSuccess)))add('REFRESH_FAILED','review','Last refresh failed',text(market.error||market.failureReason||'Previously cached data remains visible and is not a successful refresh.',300));
 return items.slice(0,24);
}
function checkpoint(input={},now=Date.now()){
 const v=input.valuation||input.ledger||{},r=input.risk||{},spot=input.market?.spot||{};
 const funding=input.funding||input.book?.funding||{},t=input.technical||{},news=normalizeNews(input.news);
 const technicalAt=finite(t.asOf)&&Math.abs(t.asOf)<=8640000000000000?iso(t.asOf):stamp(t.asOf);
 const legs=array(input.book?.legs).map(contract);
 return {
  version:4,savedAt:iso(now),bookRevision:materialFingerprint(input.book),legs,markMode:input.book?.preferences?.markMode||'ltp',
  // Saved locally in the review cache only. Exact contract mark snapshots make
  // future per-leg comparisons possible; old version-4 checkpoints stay valid.
  positionMarks:array(v.rows).length===legs.length?array(v.rows).slice(0,100).map(r=>({
   id:text(r?.leg?.id,100),type:text(r?.leg?.type,10),expiry:text(r?.leg?.expiry,20),
   strike:number(r?.leg?.strike),instrumentKey:text(r?.leg?.instrumentKey,180),
   units:number(r?.units),entry:number(r?.leg?.entry),price:number(r?.mark?.price),
   source:text(r?.mark?.source,40),status:text(r?.mark?.status,30),
   quoteAt:stamp(r?.mark?.quoteAt),tradeAt:stamp(r?.mark?.tradeAt),
   retrievedAt:stamp(r?.mark?.retrievedAt)
  })):[],
  quoteAsOf:stamp(spot.quoteAt),spot:number(spot.price??spot.last_price),open:number(v.open),complete:v.complete===true,
  realized:number(v.realized),charges:number(v.charges),net:number(v.net),bookedNet:finite(v.realized)&&finite(v.charges)?v.realized-v.charges:null,
  marksManual:v.manual===true,marksStale:v.stale===true,spotSource:text(spot.source,40),tradeAt:stamp(spot.tradeAt),
  coverage:number(r.coverage),delta:number(r.delta),theta:number(r.theta),futureUnits:number(r.futureUnits),putUnits:number(r.putUnits),
  free:number(funding.free),margin:number(funding.margin),fundingAt:stamp(funding.at),
  technicalAt,technicalStale:t.stale===true,rsi:number(t.rsi??t.rsi14),atr:number(t.atr??t.atr14),bias:text(t.bias,120),
  newsURLs:news.map(n=>n.url).filter(Boolean).slice(0,100),
  news:news.filter(n=>n.url&&n.publishedAt).slice(0,12).map(n=>({url:n.url,title:n.title,source:n.source,publishedAt:n.publishedAt,eventDate:n.eventDate,official:n.official}))
 };

}
function changes(previous,current,news=[]){
 const base={ready:false,reason:null,sameBook:false,from:previous?.savedAt||null,to:current?.savedAt||null};
 const a=Date.parse(previous?.savedAt),b=Date.parse(current?.savedAt);
 if(!previous||previous.version!==4||!Number.isFinite(a)||!current||current.version!==4||!Number.isFinite(b))return {...base,reason:'Save a new review checkpoint to begin comparison.'};
 if(a>b)return {...base,reason:'Previous checkpoint is ahead of the current clock.'};
 const sameBook=previous.bookRevision===current.bookRevision,diff=(a,b)=>finite(a)&&finite(b)?b-a:null,seen=new Set(array(previous.newsURLs));
 return {...base,ready:true,sameBook,fromQuote:previous.quoteAsOf,toQuote:current.quoteAsOf,spot:diff(previous.spot,current.spot),open:sameBook&&previous.complete&&current.complete?diff(previous.open,current.open):null,coverage:sameBook?diff(previous.coverage,current.coverage):null,delta:sameBook?diff(previous.delta,current.delta):null,theta:sameBook?diff(previous.theta,current.theta):null,rsi:diff(previous.rsi,current.rsi),newNews:normalizeNews(news).filter(n=>n.url&&!seen.has(n.url)).slice(0,12),reason:sameBook?'Changes compare saved observations; price movements are not attributed to news.':'The book changed. Open P&L and exposure changes are withheld as like-for-like comparisons.'};
}
function canUseAnswer(answer,book){return Boolean(answer&&answer.portfolioIncluded===false||answer&&answer.bookRevision&&answer.bookRevision===materialFingerprint(book));}
const api={safeURL,canonical,materialFingerprint,confirmationFingerprint,isBookConfirmed,contract,normalizeNews,newsGroups,fundamentalEvidence,providerFundamentals,evidencePacket,coach,checkpoint,changes,canUseAnswer};
if(typeof module!=='undefined'&&module.exports)module.exports=api;root.HAL4Insights=api;
})(typeof globalThis!=='undefined'?globalThis:this);
