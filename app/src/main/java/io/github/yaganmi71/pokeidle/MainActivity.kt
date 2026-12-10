package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var registro: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diag.installCrashHandler(this)
        Diag.log(this, "menu: onCreate")

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        layout.addView(TextView(this).apply {
            text = "Teste de duas contas"
            textSize = 20f
            gravity = Gravity.CENTER
        }, larguraTotal())

        layout.addView(Button(this).apply {
            text = "Abrir conta A"
            setOnClickListener {
                Diag.log(this@MainActivity, "menu: abrir conta A")
                startActivity(Intent(this@MainActivity, Conta1Activity::class.java))
            }
        }, larguraTotal())

        layout.addView(Button(this).apply {
            text = "Abrir conta B"
            setOnClickListener {
                Diag.log(this@MainActivity, "menu: abrir conta B")
                startActivity(Intent(this@MainActivity, Conta2Activity::class.java))
            }
        }, larguraTotal())

        layout.addView(Button(this).apply {
            text = "Limpar registro"
            setOnClickListener {
                Diag.clear(this@MainActivity)
                mostrarRegistro()
            }
        }, larguraTotal())

        layout.addView(TextView(this).apply {
            text = "Registro (tire um print disto):"
            textSize = 12f
        }, larguraTotal())

        registro = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextIsSelectable(true)
        }
        val rolagem = ScrollView(this).apply { addView(registro) }
        layout.addView(rolagem, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(layout)
    }

    override fun onResume() {
        super.onResume()
        Diag.log(this, "menu: onResume")
        mostrarRegistro()
    }

    override fun onDestroy() {
        Diag.log(this, "menu: onDestroy (fechando=$isFinishing)")
        super.onDestroy()
    }

    private fun mostrarRegistro() {
        val texto = Diag.read(this)
        registro.text = if (texto.isBlank()) "(vazio)" else texto
    }

    private fun larguraTotal() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
}
