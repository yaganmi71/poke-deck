package io.github.yaganmi71.pokeidle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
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

    // Controle de queda de conexão.
    private var disconnectedAtMs = -1L
    private var reloadedForThisDrop = false

    // Último momento em que recebemos qualquer dado válido da página.
    private var lastDataMs = SystemClock.elapsedRealtime()
    private var noDataWarned = false

    private val openAppIntent by lazy {
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val tick = object : Runnable {
        override fun run() {
            webView?.evaluateJavascript(VISIBILITY_JS, null)
            webView?.evaluateJavascript(STATUS_JS) { raw ->
                handleStatus(raw?.removeSurrounding("\"") ?: "")
            }
            checkTimers()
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

    private fun handleStatus(status: String) {
        if (status.isNotBlank()) {
            lastDataMs = SystemClock.elapsedRealtime()
            noDataWarned = false
            disconnectedAtMs = -1L
            reloadedForThisDrop = false
            updateNotification(status)
        }
    }

    private fun checkTimers() {
        val now = SystemClock.elapsedRealtime()

        // Queda de conexão: espera 45s para o jogo reconectar sozinho antes de recarregar.
        if (disconnectedAtMs > 0 && !reloadedForThisDrop &&
            now - disconnectedAtMs >= RECONNECT_WAIT_MS
        ) {
            reloadedForThisDrop = true
            updateNotification("Conexão caiu. Recarregando...")
            webView?.loadUrl(GAME_URL)
        }

        // Sem nenhum dado por 3 minutos: só avisa, não faz nada sozinho.
        if (!noDataWarned && now - lastDataMs >= NO_DATA_WARNING_MS) {
            noDataWarned = true
            updateNotification("Sem dados há 3 min. Toque para verificar.")
        }
    }

    private fun createWebView(): WebView {
        return WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    view.evaluateJavascript(VISIBILITY_JS, null)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(VISIBILITY_JS, null)
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    if (request.isForMainFrame && disconnectedAtMs < 0) {
                        disconnectedAtMs = SystemClock.elapsedRealtime()
                        reloadedForThisDrop = false
                        updateNotification("Conexão caiu. Aguardando reconectar...")
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail
                ): Boolean {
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
        disconnectedAtMs = -1L
        reloadedForThisDrop = false
        onChanged?.invoke()
    }

    private fun updateNotification(text: String) {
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
        const val UPDATE_MS = 10_000L
        const val RECONNECT_WAIT_MS = 45_000L
        const val NO_DATA_WARNING_MS = 180_000L

        private const val CHANNEL_ID = "pokeidle_keepalive"
        private const val NOTIFICATION_ID = 1

        // Faz a página se reportar como visível, para o jogo não pausar com a tela apagada.
        private const val VISIBILITY_JS = """
            (function () {
              try {
                if (!window.__pokeidleVisPatched) {
                  Object.defineProperty(document, 'hidden', { get: function () { return false; }, configurable: true });
                  Object.defineProperty(document, 'visibilityState', { get: function () { return 'visible'; }, configurable: true });
                  document.hasFocus = function () { return true; };
                  var block = function (e) { e.stopImmediatePropagation(); };
                  document.addEventListener('visibilitychange', block, true);
                  window.addEventListener('blur', block, true);
                  window.addEventListener('pagehide', block, true);
                  window.__pokeidleVisPatched = true;
                }
              } catch (e) {}
            })();
        """

        private const val STATUS_JS = """
            (function () {
              var t = document.body ? document.body.innerText : '';
              var lines = t.split('\n').map(function (s) { return s.trim(); }).filter(Boolean);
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
              if (t.toLowerCase().indexOf('fora da caça') >= 0) parts.push('(fora da caça)');
              return parts.join(' · ');
            })()
        """
    }
}
