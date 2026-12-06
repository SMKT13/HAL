import React,{useState} from "react";
import {SignedRisk} from "../utils/engine";
import {Field} from "./UI";
const money=(n:number)=>"₹"+n.toLocaleString("en-IN",{maximumFractionDigits:2,minimumFractionDigits:2});
function Group({group}:any){
 const [base,setBase]=useState("");
 const number=base.trim()===""?NaN:Number(base);
 const stress=group.available&&Number.isFinite(number)&&number>0&&number<=1e7?SignedRisk.signedExpiryStress(group,number):[];
 return <details><summary>{group.expiry} · {group.legs.length} recorded contracts</summary>
 {group.available?<><p>Conditional maximum gross loss: {group.lossUnbounded?"Unbounded as settlement rises":money(group.maxLoss)}.</p>
 <p>Gross payoff range: {group.lossUnbounded?"Unbounded loss":money(group.minimum)} to {group.gainUnbounded?"Unbounded gain":money(group.maximum)}.</p>
 <p className="muted small">{group.assumption}</p>
 <Field label={"Hypothetical settlement base · "+group.expiry}><input type="number" min="0.01" max="10000000" step="any" value={base} onChange={e=>setBase(e.target.value)}/></Field>
 {stress.length>0&&<div className="table-wrap"><table><thead><tr><th>Change</th><th>Settlement</th><th>Gross payoff</th></tr></thead><tbody>{stress.map((row:any)=><tr key={row.change}><td>{row.change}%</td><td>{money(row.settlement)}</td><td>{money(row.gross)}</td></tr>)}</tbody></table></div>}
 </>:<p>{group.reason}</p>}
 </details>;
}

function DatedSettlement({groups}:any){
 const [values,setValues]=useState<Record<string,string>>({});
 const fields=groups.flatMap((g:any)=>[
  ...(g.legs.some((l:any)=>l.type==='FUT')?[{expiry:g.expiry,kind:'future',label:'Futures settlement'}]:[]),
  ...(g.legs.some((l:any)=>l.type!=='FUT')?[{expiry:g.expiry,kind:'spot',label:'Underlying settlement'}]:[])
 ]);
 const spotAtExpiry:Record<string,number>={},futureAtExpiry:Record<string,number>={};
 let complete=groups.every((g:any)=>g.available);
 for(const f of fields){
  const raw=values[f.kind+':'+f.expiry]??'';
  const n=raw.trim()===''?NaN:Number(raw);
  if(!Number.isFinite(n)||n<0||n>1e7||(f.kind==='future'&&n===0)){complete=false;continue;}
  (f.kind==='future'?futureAtExpiry:spotAtExpiry)[f.expiry]=n;
 }
 const result=complete?SignedRisk.settlementScenario(groups.flatMap((g:any)=>g.legs),{spotAtExpiry,futureAtExpiry}):null;
 if(groups.some((g:any)=>!g.available))return <p className="muted small">Combined dated scenario unavailable until expired positions have been reconciled using actual settlement records.</p>;
 return <details><summary>Explicit dated settlement scenario</summary>
 <p className="muted small">Enter a separate hypothetical settlement for every required date and price type. These are not current quotes or predicted prices. Total is gross entry-based P&amp;L, excluding charges, margin and physical settlement.</p>
 {fields.map((f:any)=>{
  const key=f.kind+':'+f.expiry;
  return <Field key={key} label={f.label+' · '+f.expiry}><input type="number" min={f.kind==='future'?'0.01':'0'} max="10000000" step="any" value={values[key]??''} onChange={e=>setValues(prev=>({...prev,[key]:e.target.value}))}/></Field>;
 })}
 {result?.complete&&Number.isFinite(result.total)?<p><strong>Hypothetical gross P&amp;L: {money(result.total)}</strong></p>:<p className="muted small">Combined P&amp;L withheld until all required settlement inputs are valid.</p>}
 </details>;
}
export function SignedExpiryReview({groups}:any){
 if(!groups?.length)return null;
 return <div><h3>Conditional expiry risk · read-only</h3>
 <p className="muted small">No live price or settlement prediction. Each expiry is reviewed separately; do not sum bounds across expiries. Enter your own hypothetical base to compare settlement stress.</p>
 {groups.map((g:any)=><Group key={g.expiry} group={g}/>)}
 <DatedSettlement key={JSON.stringify(groups)} groups={groups}/>
 </div>;
}
