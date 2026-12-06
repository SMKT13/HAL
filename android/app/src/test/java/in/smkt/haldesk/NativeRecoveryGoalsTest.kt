package `in`.smkt.haldesk

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import android.content.Context
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE)
class NativeRecoveryGoalsTest {
    @Test fun exactGoalAnchorTakesPriorityOverLegacyPreferences(){
        val prefs=RuntimeEnvironment.getApplication().getSharedPreferences("goal-test",Context.MODE_PRIVATE)
        prefs.edit().putString("startingLoss","999").putString("tradeCap","100").commit()
        val goals=NativeRecoveryGoals(43900.0,12,100000.0,5000.0,2500.0,setOf("opening","j2"))
        val row=CachedSnapshotEntity("recovery-goals",goals.encode(),1)
        val ledger=listOf(TradeLedgerEntity("opening","{}",1,0),TradeLedgerEntity("j2","{}",1,0))
        assertEquals(goals,NativeRecoveryGoals.decode(goals.encode()))
        assertEquals(goals,NativeRecoveryGoals.read(row,prefs,ledger))
        assertNull(NativeRecoveryGoals.read(row,prefs,ledger.drop(1)))
        assertNull(NativeRecoveryGoals.read(row.copy(payload=JSONObject(goals.encode()).put("openingRows",org.json.JSONArray(listOf("opening","opening"))).toString()),prefs,ledger))
    }
    @Test fun legacyGoalWithoutAnchorIsNotAssumedRecovered(){
        val prefs=RuntimeEnvironment.getApplication().getSharedPreferences("goal-test-legacy",Context.MODE_PRIVATE)
        prefs.edit().putString("startingLoss","43900").commit()
        assertNull(NativeRecoveryGoals.read(null,prefs,emptyList()))
        prefs.edit().putStringSet("openingRows",emptySet()).commit()
        assertEquals(43900.0,NativeRecoveryGoals.read(null,prefs,emptyList())!!.startingLoss,0.0)
    }
}
