package io.github.yaganmi71.pokeidle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.json.JSONObject

class KeepAliveService : Service() {

    private data class PageState(
        val dot: String,
        val label: String,
        val outro: Boolean,
        val xp: String,
        val gold: String,
        val lucro: String
    ) {
        val sig: String get() = if (xp.isBlank() && gold.isBlank() && lucro.isBlank()) "" else "$xp|$gold|$lucro"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var nm: NotificationManager

    // Quando o usuário pede para sair, o processo inteiro é encerrado no final.
    private var exiting = false

    // Último estado lido da página e quando.
    private var latestState: PageState? = null
    private var latestStateAtMs = 0L

    // Progresso: quando os números (XP/gold) mudaram pela última vez.
    private var lastSig = ""
    private var lastProgressMs = SystemClock.elapsedRealtime()

    // Queda de conexão.
    private var netErrorAtMs = -1L
    private var dropSinceMs = -1L
    private var lastReloadMs = -RELOAD_GAP_MS

    // Fora da caça (bolinha cinza): desde quando está assim.
    private var graySinceMs = -1L

    // Problema atual e a hora (relógio do celular) em que ele começou.
    private var problemName: String? = null
    private var problemWallMs = 0L

    // Alertas.
    private var lastAlertProblem: String? = null
    private var lastAlertMs = 0L
    private var lastText = ""

    private val openAppIntent by lazy {
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val stopIntent by lazy {
        PendingIntent.getService(
            this, 1,
            Intent(this, KeepAliveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    // Ícone grande da notificação (se por algum motivo não carregar, a notificação sai sem ele).
    private val largeIcon: Bitmap? by lazy {
        try {
            BitmapFactory.decodeResource(resources, R.drawable.ic_notif_large)
        } catch (e: Exception) {
            null
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            process()
            webView?.evaluateJavascript(VISIBILITY_JS, null)
            webView?.evaluateJavascript(AUDIO_JS, null)
            webView?.evaluateJavascript(STATE_JS) { raw ->
                latestState = parseState(raw)
                latestStateAtMs = SystemClock.elapsedRealtime()
            }
            handler.postDelayed(this, UPDATE_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()

        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Poke Idle Keeper", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Alertas da caça", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )

        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification("Caçando..."),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pokeidle:cpu")
            .apply { setReferenceCounted(false); acquire() }

        acquireWifiLock()

        webView = createWebView()
        onChanged?.invoke()
        handler.postDelayed(tick, UPDATE_MS)
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "pokeidle:wifi")
            .apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    // Pedido de saída: tira as notificações e para o serviço. O processo é encerrado no onDestroy.
    private fun shutdown() {
        exiting = true
        handler.removeCallbacksAndMessages(null)
        nm.cancel(ALERT_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.let { w ->
            (w.parent as? ViewGroup)?.removeView(w)
            w.destroy()
        }
        webView = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
        // Se foi pedido para sair, encerra o processo inteiro, como "forçar parada".
        if (exiting) android.os.Process.killProcess(android.os.Process.myPid())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun parseState(raw: String?): PageState? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val o = JSONObject(raw)
            PageState(
                dot = o.optString("dot", "?"),
                label = o.optString("label", ""),
                outro = o.optBoolean("outro", false),
                xp = o.optString("xp", ""),
                gold = o.optString("gold", ""),
                lucro = o.optString("lucro", "")
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun process() {
        val now = SystemClock.elapsedRealtime()
        // Se a página parou de responder ao script, trata como sem dados.
        val state = latestState?.takeIf { now - latestStateAtMs < STATE_MAX_AGE_MS }

        if (state != null && state.sig.isNotBlank()) {
            if (state.sig != lastSig) {
                lastSig = state.sig
                lastProgressMs = now
            }
            netErrorAtMs = -1L
        }

        val dot = state?.dot ?: "?"
        val gray = dot == "cinza" || (dot == "?" && state?.label == "fora")

        // Queda de conexão: erro de rede na página ou bolinha vermelha.
        val dropping = netErrorAtMs > 0 || dot == "vermelho"
        if (dropping) {
            if (dropSinceMs < 0) dropSinceMs = now
        } else {
            dropSinceMs = -1L
        }
        val dropFor = if (dropSinceMs > 0) now - dropSinceMs else 0L

        // Espera 45s para o jogo reconectar sozinho; se não voltar, recarrega (no máximo a cada 3 min).
        if (dropping && dropFor >= RECONNECT_WAIT_MS && now - lastReloadMs >= RELOAD_GAP_MS) {
            lastReloadMs = now
            netErrorAtMs = -1L
            lastProgressMs = now
            webView?.loadUrl(GAME_URL)
        }

        // Fora da caça (bolinha cinza): só anota desde quando está assim, para mostrar a hora no aviso.
        if (gray && !dropping) {
            if (graySinceMs < 0) graySinceMs = now
        } else {
            graySinceMs = -1L
        }

        val problem: String? = when {
            state?.outro == true -> "Conta aberta em outro lugar"
            dropping && dropFor >= RECONNECT_WAIT_MS -> "Conexão caiu"
            !dropping && gray -> "Fora da caça"
            !dropping && now - lastProgressMs >= STALL_MS -> "Sem progresso há 3 min"
            else -> null
        }
        val waiting = dropping && dropFor < RECONNECT_WAIT_MS

        // Quando um problema novo aparece, guarda a hora (do relógio do celular) em que ele começou.
        if (problem != problemName) {
            problemName = problem
            if (problem != null) {
                val sinceMs = when (problem) {
                    "Conexão caiu" -> dropSinceMs
                    "Fora da caça" -> graySinceMs
                    "Sem progresso há 3 min" -> lastProgressMs
                    else -> now
                }
                val ago = if (sinceMs > 0) now - sinceMs else 0L
                problemWallMs = System.currentTimeMillis() - ago
            }
        }
        val hora = if (problem != null) {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(problemWallMs))
        } else ""

        val xp = state?.xp.orEmpty()
        val gold = state?.gold.orEmpty()
        val lucro = state?.lucro.orEmpty()
        val stats = buildList {
            if (xp.isNotBlank()) add("XP $xp ✨")
            if (gold.isNotBlank()) add("Gold $gold 🪙") else if (lucro.isNotBlank()) add("Lucro $lucro 🪙")
        }.joinToString(" · ")

        val text = when {
            problem != null -> "ATENÇÃO: $problem (desde $hora)"
            waiting -> "Reconectando..."
            stats.isNotBlank() -> stats
            else -> "Caçando..."
        }
        if (text != lastText) {
            lastText = text
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }

        val alertText = if (problem == "Conta aberta em outro lugar") {
            "$problem · desde $hora"
        } else {
            "$problem · parou às $hora"
        }
        maybeAlert(problem, alertText, now)
    }

    // Alerta com som e vibração: uma vez por problema, e de novo a cada 10 min se continuar.
    private fun maybeAlert(problem: String?, alertText: String, now: Long) {
        if (problem == null) {
            lastAlertProblem = null
            return
        }
        if (problem != lastAlertProblem || now - lastAlertMs >= ALERT_REPEAT_MS) {
            lastAlertProblem = problem
            lastAlertMs = now
            nm.notify(ALERT_ID, buildAlert(alertText))
        }
    }

    private fun createWebView(): WebView {
        return WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    view.evaluateJavascript(VISIBILITY_JS, null)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript(VISIBILITY_JS, null)
                    view.evaluateJavascript(AUDIO_JS, null)
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    if (request.isForMainFrame && netErrorAtMs < 0) {
                        netErrorAtMs = SystemClock.elapsedRealtime()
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
        netErrorAtMs = -1L
        lastProgressMs = SystemClock.elapsedRealtime()
        onChanged?.invoke()
    }

    // Notificação fixa: fundo marrom, ícone novo, título e uma linha com os números.
    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Poke Idle Keeper")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setLargeIcon(largeIcon)
            .setColor(Color.parseColor("#A8523B"))
            .setColorized(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Sair", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    private fun buildAlert(text: String): Notification =
        NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle("Poke Idle Keeper: atenção")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    companion object {
        var webView: WebView? = null
        var onChanged: (() -> Unit)? = null

        const val ACTION_STOP = "io.github.yaganmi71.pokeidle.STOP"

        const val GAME_URL = "https://pokeidle.io/app"
        const val UPDATE_MS = 10_000L
        const val STATE_MAX_AGE_MS = 30_000L
        const val RECONNECT_WAIT_MS = 45_000L
        const val RELOAD_GAP_MS = 180_000L
        const val STALL_MS = 180_000L
        const val ALERT_REPEAT_MS = 600_000L

        private const val CHANNEL_ID = "pokeidle_keepalive"
        private const val ALERT_CHANNEL_ID = "pokeidle_alerts"
        private const val NOTIFICATION_ID = 1
        private const val ALERT_ID = 2

        // Faz a página se reportar como visível.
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

        // Áudio quase inaudível (30 Hz, volume baixíssimo) para a página contar como "tocando áudio".
        private const val AUDIO_JS = """
            (function () {
              try {
                var AC = window.AudioContext || window.webkitAudioContext;
                if (!AC) return;
                if (!window.__pokeidleAudio) {
                  var ctx = new AC();
                  var osc = ctx.createOscillator();
                  var gain = ctx.createGain();
                  osc.frequency.value = 30;
                  gain.gain.value = 0.003;
                  osc.connect(gain);
                  gain.connect(ctx.destination);
                  osc.start();
                  window.__pokeidleAudio = ctx;
                }
                if (window.__pokeidleAudio.state === 'suspended') window.__pokeidleAudio.resume();
              } catch (e) {}
            })();
        """

        // Lê a bolinha (verde/cinza/vermelho), o texto de status e os números da tela.
        private const val STATE_JS = """
            (function () {
              try {
                var body = document.body;
                if (!body) return null;
                var text = body.innerText || '';
                var lower = text.toLowerCase();
                var lines = text.split('\n').map(function (s) { return s.trim(); }).filter(Boolean);
                function val(label) {
                  var i = lines.findIndex(function (l) { return l.toLowerCase() === label; });
                  return i >= 0 && lines[i + 1] ? lines[i + 1] : '';
                }
                function isDot(el) {
                  var r = el.getBoundingClientRect();
                  if (r.width < 6 || r.width > 26 || Math.abs(r.width - r.height) > 3) return false;
                  var cs = getComputedStyle(el);
                  var rad = cs.borderTopLeftRadius || '0';
                  var n = parseFloat(rad) || 0;
                  var round = rad.indexOf('%') >= 0 ? n >= 50 : n >= r.width / 2 - 1;
                  var bg = cs.backgroundColor || '';
                  return round && bg !== '' && bg !== 'transparent' && bg.indexOf('rgba(0, 0, 0, 0)') < 0;
                }
                function classify(bg) {
                  var m = bg.match(/\d+(\.\d+)?/g);
                  if (!m || m.length < 3) return '?';
                  var r = +m[0], g = +m[1], b = +m[2];
                  if (g > r + 25 && g > b + 25) return 'verde';
                  if (r > g + 60 && r > b + 60) return 'vermelho';
                  return 'cinza';
                }
                var dot = '?';
                var all = Array.prototype.slice.call(body.querySelectorAll('*'));
                var anchor = all.find(function (e) {
                  return e.children.length === 0 && /^sess[ãa]o/i.test((e.textContent || '').trim());
                });
                var node = anchor;
                for (var k = 0; k < 4 && node && dot === '?'; k++) {
                  node = node.parentElement;
                  if (!node) break;
                  var inner = node.querySelectorAll('*');
                  for (var j = 0; j < inner.length; j++) {
                    if (isDot(inner[j])) { dot = classify(getComputedStyle(inner[j]).backgroundColor); break; }
                  }
                }
                var label = lower.indexOf('fora da caça') >= 0 ? 'fora' : (lower.indexOf('caçando') >= 0 ? 'cacando' : '');
                return {
                  dot: dot,
                  label: label,
                  outro: lower.indexOf('conta aberta em outro lugar') >= 0,
                  xp: val('xp treinador'),
                  gold: val('gold'),
                  lucro: val('lucro líquido')
                };
              } catch (e) { return null; }
            })();
        """
    }
}