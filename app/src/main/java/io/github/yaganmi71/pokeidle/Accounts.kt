package io.github.yaganmi71.pokeidle

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

// Nomes das mensagens trocadas entre o menu e as contas.
object Ipc {
    const val PKG = "io.github.yaganmi71.pokeidle"
    const val ACTION_STATUS = "$PKG.STATUS"
    const val ACTION_CONFIG = "$PKG.CONFIG"
    const val ACTION_CMD = "$PKG.CMD"
    const val ACTION_PING = "$PKG.PING"
    const val ACTION_WIPE = "$PKG.WIPE"
    const val ACTION_EXIT = "$PKG.EXIT"
    const val ACTION_PAUSE_ALL = "$PKG.PAUSE_ALL"
    const val MAX_ACCOUNTS = 2

    fun serviceClass(slot: Int): Class<*> =
        if (slot == 2) Conta2Service::class.java else Conta1Service::class.java

    fun activityClass(slot: Int): Class<*> =
        if (slot == 2) Conta2Activity::class.java else Conta1Activity::class.java

    fun cmd(ctx: Context, name: String, slot: Int = 0) {
        ctx.sendBroadcast(
            Intent(ACTION_CMD).setPackage(ctx.packageName).putExtra("cmd", name).putExtra("slot", slot)
        )
    }

    fun ping(ctx: Context) {
        ctx.sendBroadcast(Intent(ACTION_PING).setPackage(ctx.packageName))
    }

    fun sendConfig(ctx: Context, c: Config) {
        ctx.sendBroadcast(c.writeTo(Intent(ACTION_CONFIG).setPackage(ctx.packageName)))
    }
}

// Configurações do app. nicks = apelidos escolhidos (vazio = usa o nome do personagem).
data class Config(
    val notifSlot: Int = 0,
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val reconnectSec: Int = 45,
    val nicks: Map<Int, String> = emptyMap()
) {
    fun writeTo(i: Intent): Intent {
        i.putExtra("c_notif", notifSlot)
        i.putExtra("c_sound", sound)
        i.putExtra("c_vibrate", vibrate)
        i.putExtra("c_reconnect", reconnectSec)
        for ((slot, nick) in nicks) i.putExtra("c_nick$slot", nick)
        return i
    }

    companion object {
        fun has(i: Intent): Boolean = i.hasExtra("c_notif")

        fun from(i: Intent): Config = Config(
            notifSlot = i.getIntExtra("c_notif", 0),
            sound = i.getBooleanExtra("c_sound", true),
            vibrate = i.getBooleanExtra("c_vibrate", true),
            reconnectSec = i.getIntExtra("c_reconnect", 45),
            nicks = (1..Ipc.MAX_ACCOUNTS).associateWith { i.getStringExtra("c_nick$it").orEmpty() }
        )
    }
}

// Situação de uma conta, enviada pela conta para o menu e para a outra conta.
data class Status(
    val slot: Int,
    val running: Boolean,
    val state: String,      // iniciando, cacando, reconectando, problema
    val problem: String,
    val since: String,      // hora em que o problema começou (HH:mm)
    val xp: String,
    val gold: String,
    val lucro: String,
    val charName: String,
    val at: Long = SystemClock.elapsedRealtime()
) {
    fun writeTo(i: Intent): Intent {
        i.putExtra("slot", slot)
        i.putExtra("running", running)
        i.putExtra("state", state)
        i.putExtra("problem", problem)
        i.putExtra("since", since)
        i.putExtra("xp", xp)
        i.putExtra("gold", gold)
        i.putExtra("lucro", lucro)
        i.putExtra("charName", charName)
        return i
    }

    companion object {
        fun from(i: Intent): Status = Status(
            slot = i.getIntExtra("slot", 0),
            running = i.getBooleanExtra("running", false),
            state = i.getStringExtra("state").orEmpty(),
            problem = i.getStringExtra("problem").orEmpty(),
            since = i.getStringExtra("since").orEmpty(),
            xp = i.getStringExtra("xp").orEmpty(),
            gold = i.getStringExtra("gold").orEmpty(),
            lucro = i.getStringExtra("lucro").orEmpty(),
            charName = i.getStringExtra("charName").orEmpty()
        )
    }
}

class Account(var slot: Int, var nick: String, var charName: String) {
    fun display(): String = nick.ifBlank { charName }.ifBlank { "Conta $slot" }
}

// Guarda as contas (ordem = ordem da lista) e as configurações. Só o menu usa isto.
object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("keeper", Context.MODE_PRIVATE)

    fun accounts(ctx: Context): MutableList<Account> {
        val list = ArrayList<Account>()
        try {
            val arr = JSONArray(prefs(ctx).getString("accounts", "[]"))
            for (n in 0 until arr.length()) {
                val o = arr.getJSONObject(n)
                list.add(Account(o.getInt("slot"), o.optString("nick", ""), o.optString("char", "")))
            }
        } catch (e: Exception) {
        }
        return list
    }

    fun saveAccounts(ctx: Context, list: List<Account>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(JSONObject().put("slot", a.slot).put("nick", a.nick).put("char", a.charName))
        }
        prefs(ctx).edit().putString("accounts", arr.toString()).apply()
    }

    fun config(ctx: Context): Config {
        val p = prefs(ctx)
        return Config(
            notifSlot = p.getInt("notif", 0),
            sound = p.getBoolean("sound", true),
            vibrate = p.getBoolean("vibrate", true),
            reconnectSec = p.getInt("reconnect", 45),
            nicks = accounts(ctx).associate { it.slot to it.nick }
        )
    }

    fun setConfig(ctx: Context, c: Config) {
        prefs(ctx).edit()
            .putInt("notif", c.notifSlot)
            .putBoolean("sound", c.sound)
            .putBoolean("vibrate", c.vibrate)
            .putInt("reconnect", c.reconnectSec)
            .apply()
    }
}

// Lê e soma os números do jogo (ex.: "1.772.484", "1,2M").
object Fmt {
    private val fmt = NumberFormat.getIntegerInstance(Locale("pt", "BR"))

    fun parse(raw: String): Double? {
        val m = Regex("""\d[\d.,]*\s*[KkMmBbTt]?""").find(raw) ?: return null
        var t = m.value.trim()
        var mult = 1.0
        val last = t.last()
        if (last.isLetter()) {
            mult = when (last.uppercaseChar()) {
                'K' -> 1e3
                'M' -> 1e6
                'B' -> 1e9
                else -> 1e12
            }
            t = t.dropLast(1).trim()
        }
        t = t.trimEnd('.', ',')
        if (t.isEmpty()) return null
        val hasDot = t.contains('.')
        val hasComma = t.contains(',')
        val norm = when {
            hasDot && hasComma -> t.replace(".", "").replace(',', '.')
            hasDot -> if (Regex("""^\d{1,3}(\.\d{3})+$""").matches(t)) t.replace(".", "") else t
            hasComma -> if (Regex("""^\d{1,3}(,\d{3})+$""").matches(t)) t.replace(",", "") else t.replace(',', '.')
            else -> t
        }
        val v = norm.toDoubleOrNull() ?: return null
        return v * mult
    }

    fun format(d: Double): String = fmt.format(d.toLong())
}
