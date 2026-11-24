package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout

class MainActivity : Activity() {

    private lateinit var container: FrameLayout
    private val handler = Handler(Looper.getMainLooper())
    private var visible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        container = FrameLayout(this)
        setContentView(container)
        startForegroundService(Intent(this, KeepAliveService::class.java))
    }

    override fun onResume() {
        super.onResume()
        visible = true
        KeepAliveService.onChanged = { attachWebView() }
        attachWebView()
    }

    override fun onPause() {
        // Tira o WebView da tela, mas ele continua vivo dentro do serviço.
        visible = false
        KeepAliveService.onChanged = null
        container.removeAllViews()
        super.onPause()
    }

    private fun attachWebView() {
        val web = KeepAliveService.webView
        if (web == null) {
            // O serviço ainda está iniciando: tenta de novo daqui a pouco.
            if (visible) handler.postDelayed({ attachWebView() }, 300)
            return
        }
        (web.parent as? ViewGroup)?.removeView(web)
        container.removeAllViews()
        container.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    override fun onBackPressed() {
        // Voltar só manda o app para o fundo, sem fechar o jogo.
        moveTaskToBack(true)
    }
}
