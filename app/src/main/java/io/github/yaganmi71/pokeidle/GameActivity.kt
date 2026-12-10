package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ScrollView
import android.widget.TextView

// Tela que abre o jogo em tela cheia. Cada conta usa uma subclasse dessa,
// com o seu próprio processo (definido no manifesto) e a sua pasta de navegador.
open class GameActivity : Activity() {

    // Nome da pasta de dados do navegador desta conta.
    open val suffix: String
        get() = "teste"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diag.installCrashHandler(this)
        Diag.log(this, "$suffix: onCreate")

        try {
            // Precisa ser chamado antes de qualquer WebView deste processo.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WebView.setDataDirectorySuffix(suffix)
                Diag.log(this, "$suffix: pasta do navegador definida")
            }

            val web = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        Diag.log(this@GameActivity, "$suffix: página carregada")
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError
                    ) {
                        if (request.isForMainFrame) {
                            Diag.log(this@GameActivity, "$suffix: erro de rede ${error.description}")
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: RenderProcessGoneDetail
                    ): Boolean {
                        Diag.log(this@GameActivity, "$suffix: navegador interno caiu (crash=${detail.didCrash()})")
                        finish()
                        return true
                    }
                }
                loadUrl(GAME_URL)
            }
            Diag.log(this, "$suffix: WebView criado")
            setContentView(web)
        } catch (e: Throwable) {
            val texto = "Erro ao abrir $suffix:\n" + e.stackTraceToString().take(1500)
            Diag.log(this, "$suffix: $texto")
            setContentView(ScrollView(this).apply {
                addView(TextView(this@GameActivity).apply {
                    this.text = texto
                    textSize = 11f
                    setPadding(24, 24, 24, 24)
                    setTextIsSelectable(true)
                })
            })
        }
    }

    // Voltar fecha esta conta e volta ao menu.
    override fun onBackPressed() {
        Diag.log(this, "$suffix: voltar apertado")
        finish()
    }

    override fun onDestroy() {
        Diag.log(this, "$suffix: onDestroy (fechando=$isFinishing)")
        super.onDestroy()
    }

    companion object {
        const val GAME_URL = "https://pokeidle.io/app"
    }
}

class Conta1Activity : GameActivity() {
    override val suffix: String
        get() = "conta1"
}

class Conta2Activity : GameActivity() {
    override val suffix: String
        get() = "conta2"
}
