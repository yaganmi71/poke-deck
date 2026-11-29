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
        // Não tira mais o WebView aqui, para não piscar ao desbloquear.
        visible = false
        KeepAliveService.onChanged = null
        super.onPause()
    }

    override fun onDestroy() {
        // Solta o WebView só quando a tela do app é destruída, para o serviço poder reaproveitá-lo.
        container.removeAllViews()
        super.onDestroy()
    }

    private fun attachWebView() {
        val web = KeepAliveService.webView
        if (web == null) {
            if (visible) handler.postDelayed({ attachWebView() }, 300)
            return
        }
        // Se já está nesta tela, não mexe: é isso que evita a piscada.
        if (web.parent === container) return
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
        moveTaskToBack(true)
    }
}
