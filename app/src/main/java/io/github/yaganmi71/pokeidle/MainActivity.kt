package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

class MainActivity : Activity() {

    private lateinit var container: FrameLayout
    private lateinit var splash: FrameLayout
    private lateinit var splashImage: ImageView
    private val handler = Handler(Looper.getMainLooper())
    private var visible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        container = FrameLayout(this)
        root.addView(
            container,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Animação de abertura: fundo marrom com a Ultra Ball, por cima do jogo.
        val sizePx = (260 * resources.displayMetrics.density).toInt()
        splashImage = ImageView(this).apply { setImageResource(R.drawable.ic_launcher_foreground) }
        splash = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#B5664E"))
            visibility = View.GONE
            addView(splashImage, FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER))
        }
        root.addView(
            splash,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        startForegroundService(Intent(this, KeepAliveService::class.java))
    }

    override fun onResume() {
        super.onResume()
        visible = true
        KeepAliveService.onChanged = { attachWebView() }
        attachWebView()
        playSplash()
    }

    override fun onPause() {
        // Não tira o WebView daqui, para não piscar ao desbloquear.
        visible = false
        KeepAliveService.onChanged = null
        stopSplash()
        super.onPause()
    }

    override fun onDestroy() {
        // Solta o WebView só quando a tela do app é destruída, para o serviço poder reaproveitá-lo.
        container.removeAllViews()
        super.onDestroy()
    }

    // A bola entra voando de baixo para cima, para o centro, e depois a tela some suavemente.
    private fun playSplash() {
        splash.animate().cancel()
        splashImage.animate().cancel()

        val d = resources.displayMetrics.density
        splash.visibility = View.VISIBLE
        splash.alpha = 1f
        splashImage.alpha = 0f
        splashImage.scaleX = 0.85f
        splashImage.scaleY = 0.85f
        splashImage.translationX = -70f * d
        splashImage.translationY = 50f * d

        splashImage.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationX(0f)
            .translationY(0f)
            .setDuration(450)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                splash.animate()
                    .alpha(0f)
                    .setStartDelay(200)
                    .setDuration(400)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction { splash.visibility = View.GONE }
                    .start()
            }
            .start()
    }

    private fun stopSplash() {
        splash.animate().cancel()
        splashImage.animate().cancel()
        splash.visibility = View.GONE
    }

    private fun attachWebView() {
        val web = KeepAliveService.webView
        if (web == null) {
            if (visible) handler.postDelayed({ attachWebView() }, 300)
            return
        }
        // Se já está nesta tela, não mexe.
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
