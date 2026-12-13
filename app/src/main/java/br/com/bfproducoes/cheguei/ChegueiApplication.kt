package br.com.bfproducoes.cheguei

import android.app.Application
import br.com.bfproducoes.cheguei.di.AppContainer
import br.com.bfproducoes.cheguei.notification.NotificationHelper
import org.osmdroid.config.Configuration
import java.io.File

class ChegueiApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        configureOsmDroid()
        NotificationHelper.createNotificationChannels(this)
        container = AppContainer(this)
    }

    private fun configureOsmDroid() {
        val baseDir = File(cacheDir, "osmdroid").apply { mkdirs() }
        val tileCacheDir = File(baseDir, "tiles").apply { mkdirs() }
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = baseDir
            osmdroidTileCache = tileCacheDir
        }
    }
}
