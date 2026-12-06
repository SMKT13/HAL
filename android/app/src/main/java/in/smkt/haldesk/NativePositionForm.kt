package `in`.smkt.haldesk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/** Actual record entry; manual mode never depends on network availability. */
@Composable internal fun NativePositionForm(vm:MainViewModel,before:FoPositionEntity?,dismiss:()->Unit){
    val old=remember(before){before?.let{JSONObject(it.payload)}?:JSONObject()}
    val id=remember(before){before?.id?:UUID.randomUUID().toString()}
    val fields=remember(before){mutableStateListOf(old.optString("side","BUY"),old.optString("type","FUT"),old.optString("expiry"),old.optString("strike"),old.optString("lots","1"),old.optString("lotSize"),old.optString("entry"),old.optString("stop"),old.optString("target"),recordedOpeningDate(old)?.toString()?:"")}
    val labels=listOf("BUY or SELL","FUT, CE or PE","Expiry (YYYY-MM-DD)","Strike (options)","Lots","Units per lot","Entry price","Stop-loss (optional)","Target (optional)","Entry date (optional)")
    var catalog by remember{mutableStateOf<List<NativeMarkIdentity>?>(null)}
    var selected by remember{mutableStateOf<NativeMarkIdentity?>(null)}
    var loading by remember{mutableStateOf(false)}
    var saving by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val preview=runCatching{
        val row=planNativePosition(before,id,fields.toList(),LocalDate.now(ist))
        selected?.let{bindNativePositionListing(row,it,System.currentTimeMillis())}?:row
    }
    AlertDialog(onDismissRequest={if(!saving)dismiss()},title={Text(if(before==null)"Record actual HAL position" else "Correct saved HAL position")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Record or correct an actual held position. No broker order will be placed.")
            TextButton(enabled=!loading&&!saving,onClick={
                scope.launch{
                    loading=true;error="";catalog=null;selected=null
                    try{catalog=vm.positionChoices()}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){error="Listing unavailable; manual entry remains available."}
                    finally{loading=false}
                }
            }){Text(if(catalog==null)"Load listed HAL contracts" else "Refresh listed HAL contracts")}
            if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(catalog!=null&&!saving&&!loading){
                val type=fields[1].trim().uppercase(java.util.Locale.ROOT)
                val choices=catalog.orEmpty().filter{it.type==type}
                if(choices.isEmpty())Text("No active listed contract for this type.")
                else key(type,catalog){RolloverTargetPicker(choices,selected,"Choose listed contract"){target->
                    selected=target
                    fields[1]=target.type;fields[2]=target.expiry
                    fields[3]=target.strike?.let{java.math.BigDecimal.valueOf(it).stripTrailingZeros().toPlainString()}?:""
                    fields[5]=target.lotSize.toString()
                }}
            }
            if(selected!=null)TextButton(enabled=!saving,onClick={selected=null;catalog=null}){Text("Use manual fields instead")}
            labels.forEachIndexed{i,label->
                if(i!=3||fields[1].trim().uppercase(java.util.Locale.ROOT)!="FUT"){
                    val locked=selected!=null&&i in listOf(1,2,3,5)
                    OutlinedTextField(fields[i],{fields[i]=it.take(64)},label={Text(label)},singleLine=true,enabled=!saving&&!locked,modifier=Modifier.fillMaxWidth())
                }
            }
            val j=preview.getOrNull()?.let{JSONObject(it.payload)}
            if(j!=null){
                Text(j.getString("side")+" HAL "+j.getString("type")+" · "+j.getString("expiry")+" · "+j.getInt("lots")+" lots · "+kotlin.math.abs(quantity(j))+" units")
                Text("Actual entry ₹"+j.getDouble("entry"))
                Text(if(selected!=null)"Selected listing will be independently rechecked before saving."
                    else if(j.has("instrumentKey"))"Saved listing identity retained; fresh mark verification is required."
                    else "Manual contract; no verified listing attached.")
            }else Text("Review unavailable: "+(preview.exceptionOrNull()?.message?:"Check entered values"),color=MaterialTheme.colorScheme.error)
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
            if(saving)Text("Verifying and saving reviewed position…")
        }},
        confirmButton={TextButton(enabled=preview.isSuccess&&!saving&&!loading,onClick={
            val row=preview.getOrNull()?:return@TextButton
            val target=selected
            saving=true;error=""
            scope.launch{
                try{vm.saveReviewedPosition(row,before,target);dismiss()}
                catch(e:CancellationException){throw e}
                catch(e:Exception){error=e.message?:"Position was not saved"}
                finally{saving=false}
            }
        }){Text(if(before==null)"Record position" else "Confirm correction")}},
        dismissButton={TextButton(enabled=!saving,onClick=dismiss){Text("Cancel")}})
}
