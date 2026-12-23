package `in`.smkt.vimana.ui.portfolio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import `in`.smkt.vimana.core.portfolio.TransactionDraft

/**
 * The record an open form is about. Only its id is saved, so the form comes back after the app lock or a screen restart:
 * the record is then looked up in [items]. While the form stays open it keeps the record it was opened with.
 *
 * @param items the current records, or null while they are loading; a record that is gone closes the form
 */
@Composable
internal fun <T : Any> rememberOpenForm(items: List<T>?, idOf: (T) -> String): MutableState<T?> {
    val id = rememberSaveable { mutableStateOf<String?>(null) }
    val record = remember { mutableStateOf<T?>(null) }
    val state = remember {
        object : MutableState<T?> {
            override var value: T?
                get() = record.value
                set(v) { record.value = v; id.value = v?.let(idOf) }
            override fun component1() = value
            override fun component2(): (T?) -> Unit = { value = it }
        }
    }
    if (id.value != null && record.value == null && items != null) state.value = items.firstOrNull { idOf(it) == id.value }
    return state
}

/** A new trade started from a position: the form's title and what it is filled with. */
internal val TitledDraftSaver = listSaver<Pair<String, TransactionDraft>?, Any?>(
    save = { p -> if (p == null) emptyList() else listOf(p.first) + draftFields(p.second) },
    restore = { l -> if (l.isEmpty()) null else (l[0] as String) to draftOf(l.drop(1)) },
)

internal fun draftFields(d: TransactionDraft): List<String> =
    listOf(d.date, d.type, d.underlying, d.expiry, d.strike, d.side, d.quantity, d.price, d.charges, d.lotSize, d.notes)

@Suppress("MagicNumber") // positions in draftFields
internal fun draftOf(l: List<Any?>): TransactionDraft {
    val f = l.map { it as String }
    return TransactionDraft(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10])
}
