package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient

// Tela que abre o jogo em tela cheia. Cada conta usa uma subclasse dessa,
// com o seu próprio processo (definido no manifesto) e a sua pasta de navegador.
open class GameActivity : Activity() {

    // Nome da pasta de dados do navegador desta conta.
    open val suffix: String
        get() = "teste"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Precisa ser chamado antes de qualquer WebView deste processo.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WebView.setDataDirectorySuffix(suffix)
        }

        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl(GAME_URL)
        }
        setContentView(web)
    }

    // Voltar fecha esta conta e volta ao menu.
    override fun onBackPressed() {
        finish()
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
