package io.github.yaganmi71.pokeidle

import android.app.Application
import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Anota o que acontece no app num arquivo, para a gente ver o que deu errado.
// O arquivo é compartilhado entre os processos das contas e o menu.
object Diag {

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "registro.txt")

    fun log(ctx: Context, msg: String) {
        try {
            val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val processo = try {
                Application.getProcessName().substringAfterLast(':', "menu")
            } catch (e: Throwable) {
                "?"
            }
            file(ctx).appendText("$hora [$processo] $msg\n")
        } catch (e: Throwable) {
            // Se não der para anotar, segue sem anotar.
        }
    }

    fun read(ctx: Context): String = try {
        val f = file(ctx)
        if (f.exists()) f.readText() else ""
    } catch (e: Throwable) {
        ""
    }

    fun clear(ctx: Context) {
        try {
            file(ctx).delete()
        } catch (e: Throwable) {
        }
    }

    // Se o app quebrar, anota o erro antes de fechar.
    fun installCrashHandler(ctx: Context) {
        val app = ctx.applicationContext
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, erro ->
            log(app, "ERRO: " + erro.stackTraceToString().take(1500))
            anterior?.uncaughtException(thread, erro)
        }
    }
}
