package io.github.yaganmi71.pokeidle

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

open class AccountService : Service() {

    open val slot: Int get() = 1

    private data class PageState(
        val dot: String,
        val label: String,
        val outro: Boolean,
        val xp: String,
        val gold: String,
        val lucro: String,
        val name: String
    ) {
        val sig: String get() = if (xp.isBlank() && gold.isBlank() && lucro.isBlank()) "" else "$xp|$gold|$lucro"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var nm: NotificationManager

    private var config = Config()
    private val peers = HashMap<Int, Status>()

    private var stopping = false
    private var killAfter = false
    private var wipeAfter = false

    private var latestState: PageState? = null
    private var latestStateAtMs = 0L

    private var lastSig = ""
    private var lastProgressMs = SystemClock.elapsedRealtime()

    private var netErrorAtMs = -1L
    private var dropSinceMs = -1L
    private var graySinceMs = -1L
    private var outroSinceMs = -1L
    private var lastReloadMs = -RELOAD_GAP_MS

    private var problemName: String? = null
    private var problemWallMs = 0L
    private var lastAlertProblem: String? = null
    private var lastAlertMs = 0L

    // Resultado do último ciclo (vai para o menu e para a notificação).
    private var curState = "iniciando"
    private var curProblem = ""
    private var curSince = ""
    private var curXp = ""
    private var curGold = ""
    private var curLucro = ""
    private var charName = ""

    private var lastNotifKey = ""
    private var lastNotifAtMs = 0L

    private val openAppIntent by lazy {
        PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val exitIntent by lazy {
        PendingIntent.getBroadcast(
            this, 1,
            Intent(this, ControlReceiver::class.java).setAction(Ipc.ACTION_EXIT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val pauseIntent by lazy {
        PendingIntent.getBroadcast(
            this, 2,
            Intent(this, ControlReceiver::class.java).setAction(Ipc.ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private val largeIcon: Bitmap? by lazy {
        try {
            BitmapFactory.decodeResource(resources, R.drawable.ic_notif_large)
        } catch (e: Exception) {
            null
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Ipc.ACTION_STATUS -> {
                    val s = Status.from(i)
                    if (s.slot != slot) {
                        if (s.running) {
                            peers[s.slot] = s
                            refreshNotification(false)
                        } else {
                            peers.remove(s.slot)
                            refreshNotification(true)
                            handler.postDelayed({ refreshNotification(true) }, 1800)
                        }
                    }
                }
                Ipc.ACTION_CONFIG -> {
                    config = Config.from(i)
                    refreshNotification(true)
                }
                Ipc.ACTION_PING -> sendStatus(true)
                Ipc.ACTION_CMD -> {
                    val target = i.getIntExtra("slot", 0)
                    when (i.getStringExtra("cmd")) {
                        "stop_all" -> shutdown(kill = true, wipe = false)
                        "stop_slot" -> if (target == slot) shutdown(kill = false, wipe = false)
                    }
                }
            }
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
            sendStatus(true)
            refreshNotification(false)
            handler.postDelayed(this, UPDATE_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        alive = true
        nm = getSystemService(NotificationManager::class.java)
        createChannels()

        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification("Poke Idle Keeper", "Iniciando..."),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pokeidle:cpu")
            .apply { setReferenceCounted(false); acquire() }
        acquireWifiLock()

        val filter = IntentFilter().apply {
            addAction(Ipc.ACTION_STATUS)
            addAction(Ipc.ACTION_CONFIG)
            addAction(Ipc.ACTION_CMD)
            addAction(Ipc.ACTION_PING)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        webView = createWebView()
        onChanged?.invoke()
        Diag.log(this, "conta$slot: ativada")

        sendStatus(true)
        Ipc.ping(this) // pede o estado da outra conta, para a notificação somar
        handler.postDelayed(tick, 5_000L)
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "pokeidle:wifi")
            .apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null && Config.has(intent)) config = Config.from(intent)
        if (intent?.action == Ipc.ACTION_WIPE) {
            shutdown(kill = true, wipe = true)
            return START_NOT_STICKY
        }
        refreshNotification(true)
        return START_STICKY
    }

    // Desativa a conta. Com kill=true, o processo inteiro é encerrado no final.
    private fun shutdown(kill: Boolean, wipe: Boolean) {
        if (stopping) return
        stopping = true
        killAfter = kill
        wipeAfter = wipe
        handler.removeCallbacksAndMessages(null)
        nm.cancel(ALERT_BASE_ID + slot)
        try {
            val cm = CookieManager.getInstance()
            if (wipe) {
                cm.removeAllCookies(null)
                WebStorage.getInstance().deleteAllData()
                webView?.clearCache(true)
            }
            cm.flush()
        } catch (e: Exception) {
        }
        Diag.log(this, "conta$slot: desativada" + if (wipe) " (login apagado)" else "")
        sendStatus(false)
        handler.postDelayed({
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }, if (kill) 1500L else 400L)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(receiver)
        } catch (e: Exception) {
        }
        webView?.let { w ->
            (w.parent as? ViewGroup)?.removeView(w)
            w.destroy()
        }
        webView = null
        alive = false
        onChanged?.invoke()
        if (wipeAfter) {
            try {
                wipeFiles()
            } catch (e: Exception) {
            }
        }
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
        if (killAfter) android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun wipeFiles() {
        val key = "conta$slot"
        File(applicationInfo.dataDir).listFiles()
            ?.filter { it.name.contains(key, true) }
            ?.forEach { it.deleteRecursively() }
        cacheDir.listFiles()
            ?.filter { it.name.contains(key, true) }
            ?.forEach { it.deleteRecursively() }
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
                lucro = o.optString("lucro", ""),
                name = o.optString("name", "")
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun process() {
        val now = SystemClock.elapsedRealtime()
        val state = latestState?.takeIf { now - latestStateAtMs < STATE_MAX_AGE_MS }

        if (state != null && state.sig.isNotBlank()) {
            if (state.sig != lastSig) {
                lastSig = state.sig
                lastProgressMs = now
            }
            netErrorAtMs = -1L
        }
        if (state != null && state.name.isNotBlank()) charName = state.name

        val dot = state?.dot ?: "?"
        val gray = dot == "cinza" || (dot == "?" && state?.label == "fora")
        if (gray) {
            if (graySinceMs < 0) graySinceMs = now
        } else {
            graySinceMs = -1L
        }
        if (state?.outro == true) {
            if (outroSinceMs < 0) outroSinceMs = now
        } else {
            outroSinceMs = -1L
        }

        val dropping = netErrorAtMs > 0 || dot == "vermelho"
        if (dropping) {
            if (dropSinceMs < 0) dropSinceMs = now
        } else {
            dropSinceMs = -1L
        }
        val dropFor = if (dropSinceMs > 0) now - dropSinceMs else 0L
        val waitMs = config.reconnectSec * 1000L

        // Conexão caiu: espera o jogo reconectar sozinho; se não voltar, recarrega (no máximo a cada 3 min).
        if (dropping && dropFor >= waitMs && now - lastReloadMs >= RELOAD_GAP_MS) {
            lastReloadMs = now
            netErrorAtMs = -1L
            lastProgressMs = now
            Diag.log(this, "conta$slot: recarregando a página (conexão caiu)")
            webView?.loadUrl(GAME_URL)
        }

        val problem: String? = when {
            state?.outro == true -> "Conta aberta em outro lugar"
            dropping && dropFor >= waitMs -> "Conexão caiu"
            !dropping && gray -> "Fora da caça"
            !dropping && now - lastProgressMs >= STALL_MS -> "Sem progresso há 3 min"
            else -> null
        }
        val waiting = dropping && dropFor < waitMs

        if (problem != problemName) {
            problemName = problem
            if (problem == null) {
                problemWallMs = 0L
                Diag.log(this, "conta$slot: voltou ao normal")
            } else {
                val startMs = when (problem) {
                    "Conta aberta em outro lugar" -> outroSinceMs
                    "Conexão caiu" -> dropSinceMs
                    "Fora da caça" -> graySinceMs
                    else -> lastProgressMs
                }
                val ref = if (startMs > 0) startMs else now
                problemWallMs = System.currentTimeMillis() - (now - ref)
                Diag.log(this, "conta$slot: problema: $problem")
            }
        }
        val since = if (problemWallMs > 0) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(problemWallMs))
        } else ""

        curProblem = problem.orEmpty()
        curSince = since
        curXp = state?.xp.orEmpty()
        curGold = state?.gold.orEmpty()
        curLucro = state?.lucro.orEmpty()
        curState = when {
            problem != null -> "problema"
            waiting -> "reconectando"
            state == null || state.sig.isBlank() -> "iniciando"
            else -> "cacando"
        }

        maybeAlert(problem, since, now)
    }

    // Alerta com som e vibração: uma vez por problema, e de novo a cada 10 min se continuar.
    private fun maybeAlert(problem: String?, since: String, now: Long) {
        if (problem == null) {
            lastAlertProblem = null
            return
        }
        if (problem != lastAlertProblem || now - lastAlertMs >= ALERT_REPEAT_MS) {
            lastAlertProblem = problem
            lastAlertMs = now
            val verbo = if (problem == "Conta aberta em outro lugar") "desde" else "parou às"
            val txt = if (since.isBlank()) problem else "$problem · $verbo $since"
            nm.notify(ALERT_BASE_ID + slot, buildAlert(txt))
            Diag.log(this, "conta$slot: alerta enviado: $txt")
        }
    }

    private fun sendStatus(running: Boolean) {
        val s = Status(slot, running, curState, curProblem, curSince, curXp, curGold, curLucro, charName)
        sendBroadcast(s.writeTo(Intent(Ipc.ACTION_STATUS).setPackage(packageName)))
    }

    private fun nameOf(sl: Int): String {
        val nick = config.nicks[sl].orEmpty()
        if (nick.isNotBlank()) return nick
        val ch = if (sl == slot) charName else peers[sl]?.charName.orEmpty()
        return ch.ifBlank { "Conta $sl" }
    }

    private fun describe(s: Status): String {
        return when (s.state) {
            "problema" -> "ATENÇÃO: ${s.problem}" + if (s.since.isNotBlank()) " (desde ${s.since})" else ""
            "reconectando" -> "Reconectando..."
            "iniciando" -> "Iniciando..."
            else -> {
                val parts = ArrayList<String>()
                if (s.xp.isNotBlank()) parts.add("XP ${s.xp} ✨")
                if (s.gold.isNotBlank()) parts.add("Gold ${s.gold} 🪙")
                else if (s.lucro.isNotBlank()) parts.add("Lucro ${s.lucro} 🪙")
                if (parts.isEmpty()) "Caçando..." else parts.joinToString(" · ")
            }
        }
    }

    // Monta título e texto da notificação fixa (total das contas ou uma conta só).
    private fun notifContent(): Pair<String, String> {
        val now = SystemClock.elapsedRealtime()
        val all = HashMap<Int, Status>()
        for ((k, v) in peers) if (v.running && now - v.at < PEER_MAX_AGE_MS) all[k] = v
        all[slot] = Status(slot, true, curState, curProblem, curSince, curXp, curGold, curLucro, charName)

        if (config.notifSlot != 0) {
            val s = all[config.notifSlot]
            val title = "Poke Idle Keeper · ${nameOf(config.notifSlot)}"
            return title to (if (s == null) "Pausada" else describe(s))
        }

        val list = all.values.sortedBy { it.slot }
        val problems = list.filter { it.state == "problema" }
        if (problems.isNotEmpty()) {
            val txt = problems.joinToString(" | ") {
                "ATENÇÃO ${nameOf(it.slot)}: ${it.problem}" + if (it.since.isNotBlank()) " (desde ${it.since})" else ""
            }
            return "Poke Idle Keeper" to txt
        }

        val xps = list.mapNotNull { Fmt.parse(it.xp) }
        val golds = list.mapNotNull { Fmt.parse(it.gold) }
        val lucros = list.mapNotNull { Fmt.parse(it.lucro) }
        val parts = ArrayList<String>()
        if (xps.isNotEmpty()) parts.add("XP ${Fmt.format(xps.sum())} ✨")
        if (golds.isNotEmpty()) parts.add("Gold ${Fmt.format(golds.sum())} 🪙")
        else if (lucros.isNotEmpty()) parts.add("Lucro ${Fmt.format(lucros.sum())} 🪙")
        val txt = when {
            parts.isNotEmpty() -> parts.joinToString(" · ")
            list.any { it.state == "reconectando" } -> "Reconectando..."
            list.all { it.state == "iniciando" } -> "Iniciando..."
            else -> "Caçando..."
        }
        return "Poke Idle Keeper" to txt
    }

    private fun refreshNotification(force: Boolean) {
        if (stopping) return
        val (title, text) = notifContent()
        val now = SystemClock.elapsedRealtime()
        val key = "$title|$text"
        if (!force && key == lastNotifKey && now - lastNotifAtMs < 60_000L) return
        lastNotifKey = key
        lastNotifAtMs = now
        nm.notify(NOTIF_ID, buildNotification(title, text))
    }

    private fun createChannels() {
        nm.deleteNotificationChannel("pokeidle_alerts")
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Poke Idle Keeper", NotificationManager.IMPORTANCE_LOW)
        )
        for (sound in listOf(true, false)) {
            for (vib in listOf(true, false)) {
                val nome = when {
                    sound && vib -> "Alertas (som e vibração)"
                    sound -> "Alertas (só som)"
                    vib -> "Alertas (só vibração)"
                    else -> "Alertas (silencioso)"
                }
                val ch = NotificationChannel(alertChannelId(sound, vib), nome, NotificationManager.IMPORTANCE_HIGH)
                ch.enableVibration(vib)
                if (vib) ch.vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
                if (!sound) ch.setSound(null, null)
                ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun alertChannelId(sound: Boolean, vib: Boolean) =
        "alerts_" + (if (sound) "s" else "") + (if (vib) "v" else "") + (if (!sound && !vib) "n" else "")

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
                    Diag.log(this@AccountService, "conta$slot: navegador interno caiu, recriando")
                    handler.post { recreateWebView() }
                    return true
                }
            }
            loadUrl(GAME_URL)
        }
    }

    private fun recreateWebView() {
        if (stopping) return
        webView?.destroy()
        webView = createWebView()
        netErrorAtMs = -1L
        lastProgressMs = SystemClock.elapsedRealtime()
        onChanged?.invoke()
    }

    private fun buildNotification(title: String, text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setLargeIcon(largeIcon)
            .setColor(Color.parseColor("#A8523B"))
            .setColorized(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Sair", exitIntent)
            .addAction(android.R.drawable.ic_media_pause, "Pausar Tudo", pauseIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    private fun buildAlert(text: String): Notification =
        NotificationCompat.Builder(this, alertChannelId(config.sound, config.vibrate))
            .setContentTitle("Poke Idle Keeper: atenção")
            .setContentText("${nameOf(slot)} · $text")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    companion object {
        // Valem só dentro do processo da conta.
        var webView: WebView? = null
        var onChanged: (() -> Unit)? = null
        var alive = false

        const val GAME_URL = "https://pokeidle.io/app"
        const val UPDATE_MS = 10_000L
        const val STATE_MAX_AGE_MS = 30_000L
        const val PEER_MAX_AGE_MS = 40_000L
        const val RELOAD_GAP_MS = 180_000L
        const val STALL_MS = 180_000L
        const val ALERT_REPEAT_MS = 600_000L

        private const val CHANNEL_ID = "pokeidle_keepalive"
        private const val NOTIF_ID = 1
        private const val ALERT_BASE_ID = 20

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

        // Lê a bolinha (verde/cinza/vermelho), o texto de status, o nome do personagem e os números da tela.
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
                var name = '';
                var ni = lines.findIndex(function (l) { return /^nv\.?\s*\d+$/i.test(l); });
                if (ni > 0 && lines[ni - 1].length <= 24) name = lines[ni - 1];
                return {
                  dot: dot,
                  label: label,
                  outro: lower.indexOf('conta aberta em outro lugar') >= 0,
                  xp: val('xp treinador'),
                  gold: val('gold'),
                  lucro: val('lucro líquido'),
                  name: name
                };
              } catch (e) { return null; }
            })();
        """
    }
}

class Conta1Service : AccountService() {
    override val slot: Int get() = 1
}

class Conta2Service : AccountService() {
    override val slot: Int get() = 2
}
