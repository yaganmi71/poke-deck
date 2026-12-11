package io.github.yaganmi71.pokeidle

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private var accounts: MutableList<Account> = ArrayList()
    private val statuses = HashMap<Int, Status>()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var listBox: LinearLayout
    private lateinit var subtitle: TextView
    private var backPressedAt = 0L
    private var lastWipeAt = 0L
    private var registered = false

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != Ipc.ACTION_STATUS) return
            val s = Status.from(i)
            if (s.running) statuses[s.slot] = s else statuses.remove(s.slot)
            val acc = accounts.find { it.slot == s.slot }
            if (acc != null && s.charName.isNotBlank() && acc.charName != s.charName) {
                acc.charName = s.charName
                Store.saveAccounts(this@MainActivity, accounts)
            }
            render()
        }
    }

    private val refresher = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 15000L)
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instance = this
        accounts = Store.accounts(this)
        window.statusBarColor = Ui.HEADER
        window.navigationBarColor = Ui.BG
        buildUi()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        Diag.log(this, "menu: aberto")
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.HEADER)
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val icon = ImageView(this).apply { setImageResource(R.drawable.ic_notif_large) }
        header.addView(icon, Ui.lp(this, dp(48), dp(48), 0f, 0, 0, 14, 0))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.tv(this, "Poke Idle Keeper", 20f, Color.WHITE, true))
        subtitle = Ui.tv(this, "", 13f, Color.parseColor("#F5DCD0"))
        col.addView(subtitle)
        header.addView(col)
        root.addView(header, Ui.lp(this, Ui.MATCH, Ui.WRAP))

        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { addView(listBox) }
        root.addView(scroll, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        accounts = Store.accounts(this)
        ContextCompat.registerReceiver(
            this, rx, IntentFilter(Ipc.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        registered = true
        Ipc.ping(this)
        render()
        handler.postDelayed(refresher, 15000L)
    }

    override fun onStop() {
        handler.removeCallbacks(refresher)
        if (registered) {
            try {
                unregisterReceiver(rx)
            } catch (e: Exception) {
            }
            registered = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onBackPressed() {
        val now = SystemClock.elapsedRealtime()
        if (now - backPressedAt < 2000L) {
            Exit.all(this)
        } else {
            backPressedAt = now
            Toast.makeText(this, "Aperte voltar de novo para sair (pausa todas as contas)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun render() {
        if (!::listBox.isInitialized) return
        val now = SystemClock.elapsedRealtime()
        val iter = statuses.entries.iterator()
        while (iter.hasNext()) if (now - iter.next().value.at > STALE_MS) iter.remove()

        val running = accounts.mapNotNull { statuses[it.slot] }
        subtitle.text = if (running.isEmpty()) "Nenhuma conta ativa"
        else "${running.size} de ${accounts.size} contas ativas"

        listBox.removeAllViews()

        if (running.isNotEmpty()) {
            val xps = running.mapNotNull { Fmt.parse(it.xp) }
            val golds = running.mapNotNull { Fmt.parse(it.gold) }
            val lucros = running.mapNotNull { Fmt.parse(it.lucro) }
            val xpTxt = if (xps.isEmpty()) "—" else Fmt.format(xps.sum())
            val gold = if (golds.isNotEmpty()) "GOLD" to Fmt.format(golds.sum())
            else if (lucros.isNotEmpty()) "LUCRO LÍQUIDO" to Fmt.format(lucros.sum())
            else "GOLD" to "—"
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(statBox("XP TOTAL", xpTxt, Ui.TEXT, Ui.CARD), Ui.lp(this, 0, Ui.WRAP, 1f, 0, 0, 6, 0))
            row.addView(statBox(gold.first + " TOTAL", gold.second, Ui.GREEN, Ui.CARD), Ui.lp(this, 0, Ui.WRAP, 1f, 6, 0, 0, 0))
            listBox.addView(row, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 0, 0, 12))
        }

        if (accounts.isEmpty()) {
            val empty = Ui.tv(
                this,
                "Nenhuma conta ainda. Toque em \"Adicionar nova conta\" para entrar no jogo.",
                15f, Ui.SUB
            ).apply {
                background = Ui.rounded(this@MainActivity, Ui.CARD, 20)
                setPadding(dp(16), dp(20), dp(16), dp(20))
            }
            listBox.addView(empty, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 0, 0, 12))
        }

        for (a in accounts) {
            listBox.addView(card(a), Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 0, 0, 12))
        }

        if (accounts.size < Ipc.MAX_ACCOUNTS) {
            listBox.addView(
                Ui.button(this, "+ Adicionar nova conta", Ui.PURPLE) { addAccount() },
                Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 4, 0, 12)
            )
        }

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(
            Ui.button(this, "Configurações", Ui.SOFT) {
                startActivity(Intent(this, SettingsActivity::class.java))
            },
            Ui.lp(this, 0, Ui.WRAP, 1f, 0, 0, 6, 0)
        )
        bottom.addView(
            Ui.button(this, "Sair", Ui.DANGER) { Exit.all(this) },
            Ui.lp(this, 0, Ui.WRAP, 1f, 6, 0, 0, 0)
        )
        listBox.addView(bottom, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 8, 0, 16))

        val hint = Ui.tv(
            this,
            "Ao sair do app (voltar duas vezes ou \"Sair\"), todas as contas ficam pausadas.",
            12f, Ui.SUB
        ).apply { gravity = Gravity.CENTER }
        listBox.addView(hint, Ui.lp(this, Ui.MATCH, Ui.WRAP))
    }

    private fun statBox(label: String, value: String, valueColor: Int, bg: Int): View {
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@MainActivity, bg, 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        b.addView(Ui.tv(this, label, 11f, Ui.SUB))
        b.addView(Ui.tv(this, value, 20f, valueColor, true))
        return b
    }

    private fun statusOf(s: Status?): Pair<String, Int> = when {
        s == null -> "Pausada" to Ui.GRAY
        s.state == "problema" ->
            ("ATENÇÃO: ${s.problem}" + if (s.since.isNotBlank()) " (desde ${s.since})" else "") to Ui.RED
        s.state == "reconectando" -> "Reconectando..." to Ui.ORANGE
        s.state == "iniciando" -> "Iniciando..." to Ui.ORANGE
        else -> "Caçando" to Ui.GREEN
    }

    private fun card(a: Account): View {
        val s = statuses[a.slot]
        val (statusText, statusColor) = statusOf(s)

        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.CARD, 20)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = View(this).apply { background = Ui.oval(statusColor) }
        top.addView(dot, Ui.lp(this, dp(14), dp(14), 0f, 0, 0, 12, 0))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.tv(this, a.display(), 18f, Ui.TEXT, true))
        col.addView(Ui.tv(this, statusText, 13f, statusColor))
        top.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val more = Ui.tv(this, "⋯", 28f, Ui.TEXT, true).apply {
            setPadding(dp(12), 0, dp(4), 0)
            isClickable = true
            setOnClickListener { showMenu(a) }
        }
        top.addView(more)
        c.addView(top)

        if (s != null) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val gold = if (s.gold.isNotBlank()) "GOLD" to s.gold else "LUCRO LÍQUIDO" to s.lucro
            row.addView(
                statBox("XP TREINADOR", s.xp.ifBlank { "—" }, Ui.TEXT, Ui.INNER),
                Ui.lp(this, 0, Ui.WRAP, 1f, 0, 0, 6, 0)
            )
            row.addView(
                statBox(gold.first, gold.second.ifBlank { "—" }, Ui.GREEN, Ui.INNER),
                Ui.lp(this, 0, Ui.WRAP, 1f, 6, 0, 0, 0)
            )
            c.addView(row, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 12, 0, 0))
        }

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val open = Ui.button(this, "Abrir", Ui.PURPLE) {
            if (statuses[a.slot] == null) {
                Toast.makeText(this, "Ative a conta primeiro", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(Intent(this, Ipc.activityClass(a.slot)))
            }
        }
        open.alpha = if (s == null) 0.4f else 1f
        val toggle = if (s == null) {
            Ui.button(this, "Ativar", Ui.SOFT) { startAccount(a.slot) }
        } else {
            Ui.button(this, "Desativar", Ui.DANGER) { Ipc.cmd(this, "stop_slot", a.slot) }
        }
        btns.addView(open, Ui.lp(this, 0, Ui.WRAP, 1f, 0, 0, 6, 0))
        btns.addView(toggle, Ui.lp(this, 0, Ui.WRAP, 1f, 6, 0, 0, 0))
        c.addView(btns, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 12, 0, 0))
        return c
    }

    private fun startAccount(slot: Int) {
        val i = Intent(this, Ipc.serviceClass(slot))
        Store.config(this).writeTo(i)
        ContextCompat.startForegroundService(this, i)
        statuses[slot] = Status(
            slot, true, "iniciando", "", "", "", "", "",
            accounts.find { it.slot == slot }?.charName.orEmpty()
        )
        render()
    }

    private fun addAccount() {
        if (SystemClock.elapsedRealtime() - lastWipeAt < 4000L) {
            Toast.makeText(this, "Aguarde um instante", Toast.LENGTH_SHORT).show()
            return
        }
        val used = accounts.map { it.slot }.toSet()
        val slot = (1..Ipc.MAX_ACCOUNTS).firstOrNull { it !in used } ?: return
        accounts.add(Account(slot, "", ""))
        Store.saveAccounts(this, accounts)
        Diag.log(this, "menu: nova conta no espaço $slot")
        startAccount(slot)
        startActivity(Intent(this, Ipc.activityClass(slot)))
    }

    private fun showMenu(a: Account) {
        AlertDialog.Builder(this)
            .setTitle(a.display())
            .setItems(arrayOf("Renomear", "Mover para cima", "Mover para baixo", "Remover conta")) { _, which ->
                when (which) {
                    0 -> rename(a)
                    1 -> move(a, -1)
                    2 -> move(a, 1)
                    3 -> confirmRemove(a)
                }
            }
            .show()
    }

    private fun rename(a: Account) {
        val input = EditText(this).apply {
            setText(a.nick)
            hint = if (a.charName.isNotBlank()) a.charName else "Conta ${a.slot}"
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle("Apelido da conta")
            .setMessage("Deixe vazio para usar o nome do personagem.")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                a.nick = input.text.toString().trim().take(24)
                Store.saveAccounts(this, accounts)
                Ipc.sendConfig(this, Store.config(this))
                render()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun move(a: Account, d: Int) {
        val i = accounts.indexOf(a)
        val j = i + d
        if (i < 0 || j !in accounts.indices) return
        accounts.removeAt(i)
        accounts.add(j, a)
        Store.saveAccounts(this, accounts)
        render()
    }

    private fun confirmRemove(a: Account) {
        AlertDialog.Builder(this)
            .setTitle("Remover ${a.display()}?")
            .setMessage("Isso apaga o login salvo desta conta no app. Para usar de novo, será preciso entrar outra vez.")
            .setPositiveButton("Remover") { _, _ -> removeAccount(a) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun removeAccount(a: Account) {
        val i = Intent(this, Ipc.serviceClass(a.slot)).setAction(Ipc.ACTION_WIPE)
        Store.config(this).writeTo(i)
        ContextCompat.startForegroundService(this, i)
        lastWipeAt = SystemClock.elapsedRealtime()
        Diag.log(this, "menu: removendo conta do espaço ${a.slot}")
        accounts.remove(a)
        Store.saveAccounts(this, accounts)
        statuses.remove(a.slot)
        render()
    }

    companion object {
        var instance: MainActivity? = null
        private const val STALE_MS = 40_000L
    }
}
