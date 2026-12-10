package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout

open class GameActivity : Activity() {

    open val slot: Int get() = 1

    private lateinit var box: FrameLayout
    private val handler = Handler(Looper.getMainLooper())
    private var tries = 0
    private var gone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        box = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(box)
        AccountService.onChanged = {
            runOnUiThread {
                tries = 0
                attach()
            }
        }
        Diag.log(this, "conta$slot: tela cheia aberta")
        attach()
    }

    // Coloca na tela o navegador que vive no serviço da conta (espera ele ficar pronto).
    private fun attach() {
        if (gone) return
        handler.removeCallbacksAndMessages(null)
        val w = AccountService.webView
        if (w == null) {
            tries++
            if (tries > 40) {
                finish()
                return
            }
            handler.postDelayed({ attach() }, 300)
            return
        }
        if (w.parent !== box) {
            (w.parent as? ViewGroup)?.removeView(w)
            box.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onBackPressed() {
        finish()
    }

    override fun onDestroy() {
        gone = true
        handler.removeCallbacksAndMessages(null)
        AccountService.onChanged = null
        AccountService.webView?.let { w ->
            if (w.parent === box) box.removeView(w)
        }
        Diag.log(this, "conta$slot: tela cheia fechada")
        super.onDestroy()
    }
}

class Conta1Activity : GameActivity() {
    override val slot: Int get() = 1
}

class Conta2Activity : GameActivity() {
    override val slot: Int get() = 2
}
