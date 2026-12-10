package io.github.yaganmi71.pokeidle

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    val BG = Color.parseColor("#2B1A20")
    val HEADER = Color.parseColor("#A8523B")
    val CARD = Color.parseColor("#3B1D29")
    val INNER = Color.parseColor("#2B1620")
    val TEXT = Color.parseColor("#FFE9DD")
    val SUB = Color.parseColor("#C9A9A0")
    val PURPLE = Color.parseColor("#7B2CB0")
    val DANGER = Color.parseColor("#7C2A3C")
    val SOFT = Color.parseColor("#4A2030")
    val GREEN = Color.parseColor("#3DDC66")
    val ORANGE = Color.parseColor("#FFA640")
    val RED = Color.parseColor("#FF6B6B")
    val GRAY = Color.parseColor("#8C7A80")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(ctx: Context, color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radius).toFloat()
        }

    fun oval(color: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }

    fun tv(ctx: Context, t: String, sp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = t
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(ctx: Context, t: String, color: Int, onClick: () -> Unit): TextView =
        tv(ctx, t, 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(ctx, color, 16)
            setPadding(dp(ctx, 12), dp(ctx, 14), dp(ctx, 12), dp(ctx, 14))
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun lp(
        ctx: Context, w: Int, h: Int, weight: Float = 0f,
        l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0
    ): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply {
            setMargins(dp(ctx, l), dp(ctx, t), dp(ctx, r), dp(ctx, b))
        }
}
