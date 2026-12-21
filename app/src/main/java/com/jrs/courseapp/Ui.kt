package com.jrs.courseapp

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

object Ui {
    const val ink = 0xFF202938.toInt()
    const val muted = 0xFF748094.toInt()
    const val blue = 0xFF3478F6.toInt()
    const val bg = 0xFFF4F6FA.toInt()
    const val line = 0xFFE6EAF0.toInt()
    const val green = 0xFF16A879.toInt()
    fun rounded(color: Int, radius: Float = 22f, stroke: Int = 0): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = radius; if (stroke != 0) setStroke(1, stroke) }
    fun page(context: Context): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
    fun header(context: Context, title: String, subtitle: String? = null, back: (() -> Unit)? = null): LinearLayout {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 20, 22, 18); background = rounded(0xFFFFFFFF.toInt(), 0f) }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        if (back != null) row.addView(TextView(context).apply { text = "‹"; textSize = 38f; setTextColor(blue); setPadding(0,0,18,0); setOnClickListener { back() } })
        row.addView(TextView(context).apply { text = title; textSize = 23f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setTextColor(ink); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        box.addView(row)
        if (!subtitle.isNullOrBlank()) box.addView(TextView(context).apply { text = subtitle; textSize = 13f; setTextColor(muted); setPadding(if (back == null) 0 else 54, 5, 0, 0) })
        return box
    }
    fun label(context: Context, text: String, size: Float = 14f, color: Int = muted, bold: Boolean = false): TextView = TextView(context).apply { this.text = text; textSize = size; setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD) }
    fun card(context: Context, padding: Int = 18): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(padding,padding,padding,padding); background = rounded(0xFFFFFFFF.toInt(), 22f, line); elevation = 2f }
    fun action(context: Context, text: String, color: Int = blue, onClick: () -> Unit): TextView = TextView(context).apply { this.text = text; gravity = Gravity.CENTER; textSize = 13f; typeface = Typeface.DEFAULT_BOLD; setTextColor(0xFFFFFFFF.toInt()); background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(color, (color and 0xFF000000.toInt()) or (((color shr 16) and 255) * 0xD0 / 255 shl 16) or (((color shr 8) and 255) * 0xD0 / 255 shl 8) or ((color and 255) * 0xD0 / 255))).apply { cornerRadius = 16f; setStroke(1, 0x44FFFFFF) }; setPadding(16,13,16,13); elevation = 7f; isClickable = true; isFocusable = true; setOnClickListener { onClick() } }
    fun scroll(context: Context, child: View): ScrollView = ScrollView(context).apply { isFillViewport = true; addView(child) }
    fun space(context: Context, height: Int = 12): View = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, height) }
}
