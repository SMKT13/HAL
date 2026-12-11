package `in`.smkt.vimana

import android.app.Application
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.security.DatabaseKeyManager
import `in`.smkt.vimana.data.settings.SettingsRepository

/**
 * Manual dependency container. The app is small enough that a DI framework would add
 * build complexity without practical benefit.
 */
class AppContainer(app: Application) {
    val database: VimanaDatabase by lazy { VimanaDatabase.open(app, DatabaseKeyManager(app).passphrase()) }
    val settings = SettingsRepository(app)
    val portfolio by lazy { `in`.smkt.vimana.data.PortfolioRepository(database, settings) }
    val plans by lazy { `in`.smkt.vimana.data.TradePlanRepository(database) }
}

class VimanaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
