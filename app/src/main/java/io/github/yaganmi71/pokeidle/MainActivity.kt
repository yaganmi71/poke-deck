package io.github.yaganmi71.pokeidle

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        layout.addView(TextView(this).apply {
            text = "Teste de duas contas"
            textSize = 20f
            gravity = Gravity.CENTER
        })

        layout.addView(Button(this).apply {
            text = "Abrir conta A"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, Conta1Activity::class.java))
            }
        })

        layout.addView(Button(this).apply {
            text = "Abrir conta B"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, Conta2Activity::class.java))
            }
        })

        setContentView(layout)
    }
}
