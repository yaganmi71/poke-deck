package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ScrollView
import android.widget.TextView

open class GameActivity : Activity() {

    open val suffix: String = "conta"
    private var webView: WebView? = null

    companion object {
        // Vale só para este processo. Cada conta roda no seu próprio processo,
        // então a pasta é definida uma única vez por conta.
        private var pastaDefinida = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diag.installCrashHandler(this)
        Diag.log(this, "$suffix: onCreate")

        try {
            if (!pastaDefinida) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    WebView.setDataDirectorySuffix(suffix)
                }
                pastaDefinida = true
                Diag.log(this, "$suffix: pasta do navegador definida")
            } else {
                Diag.log(this, "$suffix: pasta já estava definida (processo reaproveitado)")
            }

            val wv = WebView(this)
            wv.setBackgroundColor(Color.BLACK)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    Diag.log(this@GameActivity, "$suffix: página carregada")
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        Diag.log(this@GameActivity, "$suffix: erro de rede: ${error?.description}")
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: android.webkit.RenderProcessGoneDetail?
                ): Boolean {
                    Diag.log(this@GameActivity, "$suffix: navegador interno caiu")
                    finish()
                    return true
                }
            }
            webView = wv
            setContentView(
                wv,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            Diag.log(this, "$suffix: WebView criado")
            wv.loadUrl("https://pokeidle.io/app")
        } catch (e: Throwable) {
            val msg = "Erro ao abrir $suffix:\n" + android.util.Log.getStackTraceString(e)
            Diag.log(this, "$suffix: ERRO ao abrir: ${e.message}")
            val tv = TextView(this)
            tv.text = msg
            tv.setTextColor(Color.LTGRAY)
            tv.textSize = 12f
            tv.setPadding(24, 24, 24, 24)
            val sv = ScrollView(this)
            sv.setBackgroundColor(Color.parseColor("#1A1A1A"))
            sv.addView(tv)
            setContentView(sv)
        }
    }

    override fun onBackPressed() {
        Diag.log(this, "$suffix: voltar apertado")
        finish()
    }

    override fun onDestroy() {
        Diag.log(this, "$suffix: onDestroy (fechando=$isFinishing)")
        webView?.destroy()
        webView = null
        super.onDestroy()
    }
}

class Conta1Activity : GameActivity() {
    override val suffix: String = "conta1"
}

class Conta2Activity : GameActivity() {
    override val suffix: String = "conta2"
}
