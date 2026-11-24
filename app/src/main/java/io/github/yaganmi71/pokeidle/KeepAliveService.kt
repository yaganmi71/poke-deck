package io.github.yaganmi71.pokeidle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class KeepAliveService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var nm: NotificationManager

    private val openAppIntent by lazy {
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val tick = object : Runnable {
        override fun run() {
            webView?.evaluateJavascript(READ_STATS_JS) { raw -> updateNotification(raw) }
            handler.postDelayed(this, UPDATE_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()

        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "PokeIdle", NotificationManager.IMPORTANCE_LOW)
        )

        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification("Caçando..."),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pokeidle:cpu")
            .apply { setReferenceCounted(false); acquire() }

        webView = createWebView()
        onChanged?.invoke()
        handler.postDelayed(tick, UPDATE_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.destroy()
        webView = null
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createWebView(): WebView {
        return WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    if (request.isForMainFrame) {
                        handler.postDelayed({ view.loadUrl(GAME_URL) }, RELOAD_DELAY_MS)
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail
                ): Boolean {
                    // O processo da página morreu: recria o WebView em vez de deixar o app cair.
                    handler.post { recreateWebView() }
                    return true
                }
            }
            loadUrl(GAME_URL)
        }
    }

    private fun recreateWebView() {
        webView?.destroy()
        webView = createWebView()
        onChanged?.invoke()
    }

    private fun updateNotification(raw: String?) {
        val text = raw
            ?.removeSurrounding("\"")
            ?.takeIf { it.isNotBlank() && it != "null" }
            ?: "Caçando..."
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PokeIdle")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    companion object {
        var webView: WebView? = null
        var onChanged: (() -> Unit)? = null

        const val GAME_URL = "https://pokeidle.io/app"
        const val RELOAD_DELAY_MS = 15_000L
        const val UPDATE_MS = 10_000L

        private const val CHANNEL_ID = "pokeidle_keepalive"
        private const val NOTIFICATION_ID = 1

        // Lê os valores que o site mostra na tela e devolve um resumo em texto.
        private const val READ_STATS_JS = """
            (function () {
              var lines = document.body
                ? document.body.innerText.split('\n').map(function (s) { return s.trim(); }).filter(Boolean)
                : [];
              function val(label) {
                var i = lines.findIndex(function (l) { return l.toLowerCase() === label; });
                return i >= 0 && lines[i + 1] ? lines[i + 1] : null;
              }
              var parts = [];
              var xp = val('xp treinador');
              if (xp) parts.push('XP ' + xp);
              var gold = val('gold');
              if (gold) parts.push('Gold ' + gold);
              else {
                var lucro = val('lucro líquido');
                if (lucro) parts.push('Lucro ' + lucro);
              }
              return parts.join(' · ');
            })()
        """
    }
}
