package `in`.smkt.haldesk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.time.LocalDate

private fun targetLabel(c:NativeMarkIdentity)=c.expiry+" · "+c.type+
    (c.strike?.let{" · strike "+java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString()}?:"")+
    " · lot "+c.lotSize

/** Discovery and actual-fill input are separate from the existing write review. */
@Composable internal fun NativeRolloverForm(vm:MainViewModel,before:List<FoPositionEntity>,dismiss:()->Unit){
    var choices by remember{mutableStateOf<Map<String,List<NativeMarkIdentity>>?>(null)}
    var error by remember{mutableStateOf("")}
    var loading by remember{mutableStateOf(true)}
    var retry by remember{mutableIntStateOf(0)}
    var date by remember{mutableStateOf(LocalDate.now(ist).toString())}
    var confirmed by remember{mutableStateOf(false)}
    val selected=remember{mutableStateMapOf<String,NativeMarkIdentity>()}
    val enabled=remember{mutableStateMapOf<String,Boolean>()}
    val fields=remember{mutableStateMapOf<String,String>()}
    LaunchedEffect(before,retry){
        loading=true;error="";choices=null;selected.clear()
        try{choices=vm.rolloverChoices(before)}
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=e.message?:"Could not retrieve listed contracts"}
        finally{loading=false}
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("Record completed rollover")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Select the actual new contract. No orders are placed.")
            if(loading){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Loading listed HAL contracts…")}
            if(!loading&&choices==null)TextButton(onClick={retry++}){Text("Retry contract list")}
            if(choices!=null){
                OutlinedTextField(date,{date=it},label={Text("Actual rollover trade date")},singleLine=true)
                for(row in before)key(row.id){
                    val j=JSONObject(row.payload)
                    val candidates=choices?.get(row.id).orEmpty()
                    HorizontalDivider()
                    Text(j.optString("side","BUY")+" "+j.getString("type")+" · "+j.getString("expiry")+
                        (if(j.getString("type")=="FUT")"" else " · strike "+j.getDouble("strike"))+" · "+j.getInt("lots")+" lots")
                    if(candidates.isEmpty())Text("No later listed contract with matching lot size.")
                    else{
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Checkbox(enabled[row.id]==true,{enabled[row.id]=it})
                            Text("Include this position")
                        }
                        if(enabled[row.id]==true){
                            RolloverTargetPicker(candidates,selected[row.id]){selected[row.id]=it}
                            val labels=listOf("Lots actually rolled","Actual exit price","Actual new entry price","Actual exit charges","Actual opening charges")
                            labels.forEachIndexed{i,label->
                                val k=row.id+"/"+i
                                OutlinedTextField(fields[k]?:if(i==0)j.getInt("lots").toString() else "",{fields[k]=it},
                                    label={Text(label)},singleLine=true)
                            }
                        }
                    }
                }
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Checkbox(confirmed,{confirmed=it})
                    Text("These are completed executions and confirmed actual charges.")
                }
            }
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }},
        confirmButton={TextButton(enabled=!loading&&choices!=null&&confirmed,onClick={
            try{
                val tradeDate=LocalDate.parse(date)
                val requests=before.filter{enabled[it.id]==true}.map{row->
                    val target=selected[row.id]?:error("Choose a listed replacement for every included position")
                    require(target in choices?.get(row.id).orEmpty()){"Selected listing changed; review again"}
                    fun field(i:Int)=fields[row.id+"/"+i]?:if(i==0)JSONObject(row.payload).getInt("lots").toString() else ""
                    NativeRollRequest(row.id,field(0).toInt(),target.key,LocalDate.parse(target.expiry),target.strike,
                        field(1).toDouble(),field(2).toDouble(),field(3).toDouble(),field(4).toDouble())
                }
                require(requests.isNotEmpty()){"Include at least one completed rollover"}
                vm.reviewRollover(before,requests,tradeDate);dismiss()
            }catch(e:Exception){error=e.message?:"Check rollover details"}
        }){Text("Review actual fills")}},
        dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}

@Composable internal fun RolloverTargetPicker(candidates:List<NativeMarkIdentity>,selected:NativeMarkIdentity?,prompt:String="Choose listed replacement",onSelect:(NativeMarkIdentity)->Unit){
    var expanded by remember{mutableStateOf(false)}
    var expiry by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    val expiries=candidates.map{it.expiry}.distinct()
    TextButton(onClick={expanded=!expanded}){Text(selected?.let(::targetLabel)?:prompt)}
    if(expanded){
        Text("Contract expiry")
        for(d in expiries)TextButton(onClick={expiry=d;query=""}){Text((if(expiry==d)"✓ " else "")+d)}
        if(expiry.isNotEmpty()){
            val list=candidates.filter{it.expiry==expiry}
            if(list.any{it.strike!=null})OutlinedTextField(query,{query=it.take(20)},label={Text("Filter strike")},singleLine=true)
            val filtered=list.filter{query.isBlank()||it.strike?.let{s->java.math.BigDecimal.valueOf(s).stripTrailingZeros().toPlainString().contains(query.trim())}==true}
            if(filtered.size>30)Text("Showing first 30 matches. Narrow by strike.")
            if(filtered.isEmpty())Text("No matching listed strike.")
            for(c in filtered.take(30))TextButton(onClick={onSelect(c);expanded=false}){
                Text(targetLabel(c)+(if(list.count{it.strike==c.strike}>1)" · "+c.key else ""))
            }
        }
    }
}
