package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch

class SettingsActivity : Activity() {

    private var cfg = Config()

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun update(f: (Config) -> Config) {
        cfg = f(cfg)
        Store.setConfig(this, cfg)
        Ipc.sendConfig(this, cfg)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(this@SettingsActivity, Ui.CARD, 18)
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.HEADER
        window.navigationBarColor = Ui.BG
        cfg = Store.config(this)
        val accounts = Store.accounts(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        val header = Ui.tv(this, "Configurações", 20f, Color.WHITE, true).apply {
            setBackgroundColor(Ui.HEADER)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        root.addView(header, Ui.lp(this, Ui.MATCH, Ui.WRAP))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        root.addView(ScrollView(this).apply { addView(box) }, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        setContentView(root)

        // 1) O que a notificação mostra
        val c1 = card()
        c1.addView(Ui.tv(this, "A notificação mostra", 16f, Ui.TEXT, true))
        val rg1 = RadioGroup(this)
        val opts = ArrayList<Pair<Int, String>>()
        opts.add(0 to "Total de todas as contas")
        accounts.forEach { opts.add(it.slot to "Só ${it.display()}") }
        opts.forEach { (sl, label) ->
            rg1.addView(RadioButton(this).apply {
                text = label
                id = 100 + sl
                setTextColor(Ui.TEXT)
            })
        }
        rg1.check(100 + (if (opts.any { it.first == cfg.notifSlot }) cfg.notifSlot else 0))
        rg1.setOnCheckedChangeListener { _, id -> update { it.copy(notifSlot = id - 100) } }
        c1.addView(rg1)
        box.addView(c1, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 0, 0, 12))

        // 2) Alertas
        val c2 = card()
        c2.addView(Ui.tv(this, "Alerta quando a caça para", 16f, Ui.TEXT, true))
        val sw1 = Switch(this).apply {
            text = "Tocar som"
            setTextColor(Ui.TEXT)
            isChecked = cfg.sound
            setOnCheckedChangeListener { _, v -> update { it.copy(sound = v) } }
        }
        val sw2 = Switch(this).apply {
            text = "Vibrar"
            setTextColor(Ui.TEXT)
            isChecked = cfg.vibrate
            setOnCheckedChangeListener { _, v -> update { it.copy(vibrate = v) } }
        }
        c2.addView(sw1, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 8, 0, 0))
        c2.addView(sw2, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 8, 0, 0))
        box.addView(c2, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 0, 0, 12))

        // 3) Tempo de espera para reconectar
        val c3 = card()
        c3.addView(Ui.tv(this, "Esperar antes de recarregar, se a conexão cair", 16f, Ui.TEXT, true))
        val rg3 = RadioGroup(this)
        for (sec in listOf(30, 45, 60, 90)) {
            rg3.addView(RadioButton(this).apply {
                text = "$sec segundos" + if (sec == 45) " (padrão)" else ""
                id = 200 + sec
                setTextColor(Ui.TEXT)
            })
        }
        val cur = if (cfg.reconnectSec in listOf(30, 45, 60, 90)) cfg.reconnectSec else 45
        rg3.check(200 + cur)
        rg3.setOnCheckedChangeListener { _, id -> update { it.copy(reconnectSec = id - 200) } }
        c3.addView(rg3)
        box.addView(c3, Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 0, 0, 12))

        // 4) Registro de diagnóstico
        box.addView(
            Ui.button(this, "Ver registro de diagnóstico", Ui.SOFT) { showLog() },
            Ui.lp(this, Ui.MATCH, Ui.WRAP, 0f, 0, 4, 0, 0)
        )
    }

    private fun showLog() {
        val tv = Ui.tv(this, Diag.read(this), 11f, Color.LTGRAY).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val sv = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("Registro de diagnóstico")
            .setView(sv)
            .setPositiveButton("Fechar", null)
            .setNeutralButton("Limpar") { _, _ -> Diag.clear(this) }
            .show()
    }
}
