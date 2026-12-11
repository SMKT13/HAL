package `in`.smkt.halatlas

import android.app.Application
import `in`.smkt.halatlas.data.db.AtlasDatabase
import `in`.smkt.halatlas.data.security.DatabaseKeyManager
import `in`.smkt.halatlas.data.settings.SettingsRepository

/**
 * Manual dependency container. The app is small enough that a DI framework would add
 * build complexity without practical benefit.
 */
class AppContainer(app: Application) {
    val database: AtlasDatabase by lazy { AtlasDatabase.open(app, DatabaseKeyManager(app).passphrase()) }
    val settings = SettingsRepository(app)
    val portfolio by lazy { `in`.smkt.halatlas.data.PortfolioRepository(database, settings) }
}

class HalAtlasApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
