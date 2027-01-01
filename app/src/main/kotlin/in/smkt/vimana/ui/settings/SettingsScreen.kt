package `in`.smkt.vimana.ui.settings

import `in`.smkt.vimana.ui.common.Link
import `in`.smkt.vimana.ui.Loadable
import `in`.smkt.vimana.ui.portfolio.SamplesCard
import androidx.compose.material3.SnackbarHost
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import `in`.smkt.vimana.BuildConfigInfo
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.ui.common.LinkRows
import `in`.smkt.vimana.ui.common.SectionHeader
import `in`.smkt.vimana.ui.common.alertBlock
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.theme.LocalVimanaColors

/** Settings as a short list in three groups. Your rules are changed here; everything else opens its own page. */
@Composable
fun SettingsScreen(factory: ViewModelProvider.Factory, vm: SettingsViewModel, onOpen: (SettingsPage) -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val planVm: PlanViewModel = viewModel(factory = factory)
    val portfolioVm: PortfolioViewModel = viewModel(factory = factory)
    val portfolio by portfolioVm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(portfolioVm) { for (m in portfolioVm.messages) snackbar.showSnackbar(m) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SectionHeader("Your rules") }
            item { RulesLinks(s, planVm, portfolioVm) }
            item { SectionHeader("Data") }
            item { LinkRows(dataLinks(s, onOpen)) }
            // Sample rows moved here from Portfolio (1.12.0); the card shows only while there are some.
            (portfolio as? Loadable.Ready)?.value?.let { p -> item { SamplesCard(p, portfolioVm::clearSamples) } }
            item { SectionHeader("Phone") }
            item { LinkRows(phoneLinks(s, onOpen)) }
            item { About() }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun dataLinks(s: AppSettings, onOpen: (SettingsPage) -> Unit): List<Link> {
    val colors = LocalVimanaColors.current
    val problem = s.upstoxConnected && s.lastRefreshError != null
    return listOf(
        Link(SettingsPage.UPSTOX.title, if (problem) "The last refresh had a problem" else "Live prices, option chain and news",
            when { problem -> "Check"; s.upstoxConnected -> "Connected"; else -> "Not set" },
            when { problem -> colors.warning; s.upstoxConnected -> colors.gain; else -> null }) { onOpen(SettingsPage.UPSTOX) },
        Link(SettingsPage.AI.title, "Optional AI answers, and what may be shared",
            when { !s.geminiConnected -> "Not set"; s.externalAiEnabled -> "On"; else -> "Off" }) { onOpen(SettingsPage.AI) },
        Link(SettingsPage.BACKUP.title, "One password-protected file") { onOpen(SettingsPage.BACKUP) },
        Link(SettingsPage.COST.title, "How realised P&L is matched", costName(s.costMethod)) { onOpen(SettingsPage.COST) },
    )
}

@Composable
private fun phoneLinks(s: AppSettings, onOpen: (SettingsPage) -> Unit): List<Link> {
    val blocked = alertBlock(s.phoneAlerts) != null
    return listOf(
        Link(SettingsPage.ALERTS.title, if (blocked) "Android is blocking Vimana's alerts" else "Stops, targets, price, closing and trend alerts",
            when { blocked -> "Blocked"; s.phoneAlerts -> "On"; else -> "Off" },
            LocalVimanaColors.current.warning.takeIf { blocked }) { onOpen(SettingsPage.ALERTS) },
        Link(SettingsPage.LOCK.title, "Fingerprint or phone PIN", if (s.appLock) "On" else "Off") { onOpen(SettingsPage.LOCK) },
        Link(SettingsPage.LOOK.title, null, themeName(s.theme)) { onOpen(SettingsPage.LOOK) },
        Link(SettingsPage.EXTRAS.title, "Ideas, peers, financials and shareholding", if (s.showExtras) "On" else "Off") { onOpen(SettingsPage.EXTRAS) },
    )
}

@Composable
private fun About() = Text(
    "Vimana ${BuildConfigInfo.versionName(LocalContext.current)}. Analytical and decision-support only. Vimana never places orders.",
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp),
)
