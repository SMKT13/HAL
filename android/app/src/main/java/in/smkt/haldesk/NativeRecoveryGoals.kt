package `in`.smkt.haldesk

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Versioned authoritative native goal and exact opening-ledger anchor. */
internal data class NativeRecoveryGoals(
    val startingLoss:Double=0.0,val months:Int=12,val capital:Double=0.0,
    val dailyCap:Double=0.0,val tradeCap:Double=0.0,val openingRows:Set<String> = emptySet()
){
    init {
        require(months in 1..1200 && listOf(startingLoss,capital,dailyCap,tradeCap).all{it.isFinite()&&it>=0&&it<=1e13}){"Invalid recovery goals"}
        require(openingRows.size<=50000&&openingRows.all{it.isNotBlank()&&it.length<=1024}){"Invalid opening ledger anchor"}
    }
    fun encode()=JSONObject().put("goalSchema",1).put("startingLoss",startingLoss).put("months",months)
        .put("capital",capital).put("dailyCap",dailyCap).put("tradeCap",tradeCap)
        .put("openingRows",JSONArray(openingRows.sorted())).toString()
    companion object {
        fun decode(raw:String):NativeRecoveryGoals {
            val j=JSONObject(raw)
            require(j.length()==7&&j.opt("goalSchema")==1){"Unsupported recovery goal"}
            fun amount(k:String):Double=(j.get(k) as? Number)?.toDouble()?:error("Invalid recovery goal amount")
            val months=amount("months");require(months.isFinite()&&months==kotlin.math.floor(months)&&months in 1.0..1200.0)
            val a=j.getJSONArray("openingRows");require(a.length()<=50000)
            val ids=(0 until a.length()).map{a.get(it) as? String?:error("Invalid opening ledger anchor")}
            require(ids.toSet().size==ids.size){"Duplicate opening ledger anchor"}
            return NativeRecoveryGoals(amount("startingLoss"),months.toInt(),amount("capital"),amount("dailyCap"),amount("tradeCap"),ids.toSet())
        }
        fun read(row:CachedSnapshotEntity?,prefs:SharedPreferences,ledger:List<TradeLedgerEntity>):NativeRecoveryGoals? = runCatching{
            val j=row?.let{JSONObject(it.payload)}
            val ids=ledger.map{it.id}.toSet()
            val goal=if(j?.has("goalSchema")==true)decode(row!!.payload) else {
                val loss=prefs.getString("startingLoss","0")!!.toDouble()
                require(loss==0.0||prefs.contains("openingRows")){"Opening ledger anchor unavailable"}
                val previous=NativeRecoveryGoals(loss,prefs.getInt("months",12),prefs.getString("capital","0")!!.toDouble(),
                    prefs.getString("dailyCap","0")!!.toDouble(),prefs.getString("tradeCap","0")!!.toDouble(),prefs.getStringSet("openingRows",emptySet()).orEmpty().toSet())
                // Older snapshot without its anchor is not proof of the restored goal.
                if(j!=null){
                    require(prefs.contains("startingLoss")&&prefs.contains("openingRows"))
                    require(j.getDouble("startingLoss")==previous.startingLoss&&j.getDouble("months")==previous.months.toDouble()&&
                        j.getDouble("capital")==previous.capital&&j.getDouble("dailyCap")==previous.dailyCap&&j.getDouble("tradeCap")==previous.tradeCap)
                }
                previous
            }
            require(ids.containsAll(goal.openingRows)){"Opening ledger anchor no longer matches saved ledger"}
            goal
        }.getOrNull()
    }
}
