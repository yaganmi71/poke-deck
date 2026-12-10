package io.github.yaganmi71.pokeidle

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Ipc.ACTION_PAUSE_ALL -> Exit.pauseAll(context)
            Ipc.ACTION_EXIT -> Exit.all(context)
        }
    }
}

object Exit {
    // Pausa todas as contas (cada uma salva o login e encerra o seu processo).
    fun pauseAll(ctx: Context) {
        Diag.log(ctx, "menu: pausar tudo")
        Ipc.cmd(ctx, "stop_all")
    }

    // Pausa tudo, fecha a tela do app e encerra o processo do menu.
    fun all(ctx: Context) {
        Diag.log(ctx, "menu: saindo")
        Ipc.cmd(ctx, "stop_all")
        MainActivity.instance?.finishAndRemoveTask()
        Thread {
            try {
                Thread.sleep(2500)
            } catch (e: Exception) {
            }
            android.os.Process.killProcess(android.os.Process.myPid())
        }.start()
    }
}
