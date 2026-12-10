package io.github.yaganmi71.pokeidle

import android.app.Application
import android.os.Build
import android.webkit.WebView

// Roda uma vez em cada processo. Em cada conta, define a pasta própria do navegador (login separado).
class PokeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val proc = Application.getProcessName()
                if (proc.contains(":conta")) {
                    WebView.setDataDirectorySuffix(proc.substringAfter(":"))
                }
            }
        } catch (e: Exception) {
        }
        Diag.installCrashHandler(this)
    }
}
