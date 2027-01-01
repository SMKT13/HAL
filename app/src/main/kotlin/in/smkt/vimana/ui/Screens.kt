package `in`.smkt.vimana.ui

import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import `in`.smkt.vimana.core.ask.AskPage
import `in`.smkt.vimana.ui.analysis.AnalysisScreen
import `in`.smkt.vimana.ui.analysis.MarketTopic
import `in`.smkt.vimana.ui.analysis.MarketTopicScreen
import `in`.smkt.vimana.ui.ask.AskScreen
import `in`.smkt.vimana.ui.common.Motion
import `in`.smkt.vimana.ui.common.reduceMotion
import `in`.smkt.vimana.ui.notifications.NotificationsScreen
import `in`.smkt.vimana.ui.plan.AheadScreen
import `in`.smkt.vimana.ui.plan.PlanScreen
import `in`.smkt.vimana.ui.plan.RecoveryNav
import `in`.smkt.vimana.ui.plan.RecoveryScreen
import `in`.smkt.vimana.ui.plan.TodayNav
import `in`.smkt.vimana.ui.portfolio.JournalPage
import `in`.smkt.vimana.ui.portfolio.JournalPageScreen
import `in`.smkt.vimana.ui.portfolio.JournalScreen
import `in`.smkt.vimana.ui.portfolio.PortfolioScreen
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.portfolio.PositionToolScreen
import `in`.smkt.vimana.ui.settings.SettingsPage
import `in`.smkt.vimana.ui.settings.SettingsPageScreen
import `in`.smkt.vimana.ui.settings.SettingsScreen
import `in`.smkt.vimana.ui.signals.SignalsScreen

internal const val SETTINGS = "settings"
internal const val NOTIFICATIONS = "notifications"
internal const val ASK = "ask"
internal const val RECOVERY = "plan/recovery"
private val DETAIL = setOf(SETTINGS, NOTIFICATIONS, ASK, RECOVERY) + PositionTool.entries.map { it.route } + JournalPage.entries.map { it.route } +
    MarketTopic.entries.map { it.route } + SettingsPage.entries.map { it.route }

/** The screen Ask was opened from, for its first suggestions. */
internal fun askPageOf(route: String?): AskPage = when {
    route == null -> AskPage.OTHER
    route.startsWith(Tab.PLAN.route) -> AskPage.TODAY
    route == Tab.PORTFOLIO.route || route.startsWith("position/") -> AskPage.POSITION
    route == Tab.ANALYSIS.route || route.startsWith("market/") -> AskPage.MARKET
    route.startsWith(Tab.JOURNAL.route) -> AskPage.JOURNAL
    else -> AskPage.OTHER
}

private const val FADE_IN = 180
private const val FADE_OUT = 120
private const val SLIDE_PARTS = 3

/** A detail screen slides in from the side by a third of the width; anything else cross-fades. None when motion is off. */
private fun enterFor(route: String?, still: Boolean): EnterTransition = when {
    still -> EnterTransition.None
    route in DETAIL -> slideInHorizontally(tween(Motion.ROLL)) { it / SLIDE_PARTS } + fadeIn(tween(FADE_IN))
    else -> fadeIn(tween(FADE_IN))
}

private fun exitFor(route: String?, still: Boolean): ExitTransition = when {
    still -> ExitTransition.None
    route in DETAIL -> slideOutHorizontally(tween(Motion.ROLL)) { it / SLIDE_PARTS } + fadeOut(tween(FADE_OUT))
    else -> fadeOut(tween(FADE_OUT))
}

/** Every screen and the way it comes in: tabs cross-fade; pages under them slide in from the side and back out. */
@Composable
internal fun Screens(
    factory: ViewModelProvider.Factory, nav: NavHostController, goTo: (Tab) -> Unit, askPage: AskPage, appOwner: ViewModelStoreOwner, modifier: Modifier,
) {
    val still = reduceMotion()
    NavHost(
        nav, startDestination = Tab.PLAN.route, modifier = modifier,
        // Tabs cross-fade; detail screens (Settings, Notifications, the pages under Position) slide in from the side and back out.
        enterTransition = { enterFor(targetState.destination.route, still) },
        exitTransition = { exitFor(null, still) },
        popEnterTransition = { enterFor(null, still) },
        popExitTransition = { exitFor(initialState.destination.route, still) },
    ) {
        composable(Tab.ANALYSIS.route) { AnalysisScreen(factory, onOpenSettings = { nav.navigate(SETTINGS) }, onOpenTopic = { nav.navigate(it.route) }) }
        MarketTopic.entries.forEach { topic ->
            composable(topic.route) { entry ->
                val market = remember(entry) { nav.getBackStackEntry(Tab.ANALYSIS.route) }
                MarketTopicScreen(factory, viewModel(market, factory = factory), topic)
            }
        }
        composable(Tab.PORTFOLIO.route) { PortfolioScreen(factory, onOpenTool = { nav.navigate(it.route) }) }
        PositionTool.entries.forEach { tool ->
            composable(tool.route) {
                if (tool == PositionTool.WHAT_IF) AheadScreen(factory, onPayoff = { nav.navigate(PositionTool.PAYOFF.route) })
                else PositionToolScreen(factory, tool)
            }
        }
        composable(Tab.SIGNALS.route) { SignalsScreen(factory) }
        composable(Tab.PLAN.route) { PlanScreen(factory, TodayNav(goTo, { nav.navigate(it.route) }, { nav.navigate(RECOVERY) })) }
        composable(RECOVERY) { RecoveryScreen(factory, RecoveryNav({ goTo(Tab.JOURNAL) }, { nav.navigate(PositionTool.WHAT_IF.route) })) }
        composable(Tab.JOURNAL.route) { JournalScreen(factory, onOpenPage = { nav.navigate(it.route) }) }
        JournalPage.entries.forEach { page -> composable(page.route) { JournalPageScreen(factory, page) } }
        composable(ASK) { AskScreen(viewModel(appOwner, factory = factory), askPage, onOpenSettings = { nav.navigate(SETTINGS) }) }
        composable(SETTINGS) { SettingsScreen(factory, viewModel(appOwner, factory = factory), onOpen = { nav.navigate(it.route) }) }
        SettingsPage.entries.forEach { page -> composable(page.route) { SettingsPageScreen(viewModel(appOwner, factory = factory), page) } }
        composable(NOTIFICATIONS) { NotificationsScreen(factory) }
    }
}
