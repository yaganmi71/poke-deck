package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {

    private lateinit var web: WebView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    // Se a página cair, tenta recarregar sozinha depois de um tempo.
                    if (request.isForMainFrame) {
                        handler.postDelayed({ view.loadUrl(GAME_URL) }, RELOAD_DELAY_MS)
                    }
                }
            }
        }
        setContentView(web)
        web.loadUrl(GAME_URL)

        startForegroundService(Intent(this, KeepAliveService::class.java))
    }

    override fun onPause() {
        super.onPause()
        // Não chamamos web.onPause(), assim o JS do jogo continua com a tela desligada.
        web.resumeTimers()
    }

    override fun onResume() {
        super.onResume()
        web.resumeTimers()
    }

    override fun onBackPressed() {
        // Voltar só manda o app para o fundo, sem fechar o jogo.
        moveTaskToBack(true)
    }

    companion object {
        const val GAME_URL = "https://pokeidle.io/app"
        const val RELOAD_DELAY_MS = 15_000L
    }
}
