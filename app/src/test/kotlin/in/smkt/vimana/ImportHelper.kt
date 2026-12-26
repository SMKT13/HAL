package `in`.smkt.vimana

import `in`.smkt.vimana.core.portfolio.CsvImport
import `in`.smkt.vimana.core.portfolio.OverlapChoice
import `in`.smkt.vimana.data.PortfolioRepository

/** What a test needs to know about an import made in one go. */
data class Imported(val added: Int, val duplicates: Int, val matchedRemoved: Int, val errors: List<CsvImport.Error>)

/** Seeds trades from CSV text: every new row is added to what is there, and a lifetime loss is left as entered. */
suspend fun PortfolioRepository.import(text: String): Imported {
    val first = imports.preview(text)
    val p = imports.preview(first.file, first.plan.overlaps.associate { it.key to OverlapChoice.ADD_BOTH })
    val added = if (p.plan.rows.isEmpty()) 0 else imports.save(p, lossIncludesThem = false).added
    return Imported(added, p.plan.alreadyImported, p.plan.removedEarlier, p.plan.errors)
}
