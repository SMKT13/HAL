package `in`.smkt.vimana.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.ui.analysis.AnalysisViewModel
import `in`.smkt.vimana.ui.ask.AskViewModel
import `in`.smkt.vimana.ui.notifications.NotificationsViewModel
import `in`.smkt.vimana.ui.plan.PlanViewModel
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.signals.SignalsViewModel

fun vimanaViewModelFactory(c: AppContainer): ViewModelProvider.Factory = viewModelFactory {
    initializer { NotificationsViewModel(c) }
    initializer { AskViewModel(c) }
    initializer { SettingsViewModel(c) }
    initializer { PortfolioViewModel(c) }
    initializer { AnalysisViewModel(c) }
    initializer { PlanViewModel(c) }
    initializer { SignalsViewModel(c) }
    initializer { `in`.smkt.vimana.ui.signals.AiBriefingViewModel(c) }
}
