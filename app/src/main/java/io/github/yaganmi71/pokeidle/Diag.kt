package io.github.yaganmi71.pokeidle

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Registro de diagnóstico: só hora e evento. Nada de login ou senha.
object Diag {
    private const val FILE = "registro.txt"

    private fun tag(): String = try {
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName().substringAfter(":", "menu") else "?"
    } catch (e: Exception) {
        "?"
    }

    @Synchronized
    fun log(ctx: Context, msg: String) {
        try {
            val f = File(ctx.filesDir, FILE)
            if (f.exists() && f.length() > 60_000) {
                f.writeText(f.readText().takeLast(30_000))
            }
            val hora = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
            f.appendText("$hora [${tag()}] $msg\n")
        } catch (e: Exception) {
        }
    }

    fun read(ctx: Context): String = try {
        val f = File(ctx.filesDir, FILE)
        if (f.exists() && f.length() > 0) f.readText() else "(registro vazio)"
    } catch (e: Exception) {
        "(não foi possível ler o registro)"
    }

    fun clear(ctx: Context) {
        try {
            File(ctx.filesDir, FILE).writeText("")
        } catch (e: Exception) {
        }
    }

    fun installCrashHandler(ctx: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            log(ctx, "ERRO: " + android.util.Log.getStackTraceString(e).take(1500))
            previous?.uncaughtException(t, e)
        }
    }
}
