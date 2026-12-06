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
export function SignedExpiryReview({groups}:any){
 if(!groups?.length)return null;
 return <div><h3>Conditional expiry risk · read-only</h3>
 <p className="muted small">No live price or settlement prediction. Each expiry is reviewed separately; do not sum bounds across expiries. Enter your own hypothetical base to compare settlement stress.</p>
 {groups.map((g:any)=><Group key={g.expiry} group={g}/>)}
 </div>;
}
