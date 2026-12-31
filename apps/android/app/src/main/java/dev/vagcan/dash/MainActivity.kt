package dev.vagcan.dash

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val dp = resources.displayMetrics.density
        fun Int.dp(): Int = (this * dp).toInt()

        val versionName = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.5.0-poc"
        } catch (_: Exception) {
            "0.5.0-poc"
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0F14"))
            setPadding(24.dp(), 56.dp(), 24.dp(), 32.dp())
            gravity = Gravity.START
        }

        fun addText(
            text: String,
            sizeSp: Float,
            colorHex: String,
            bold: Boolean = false,
            mono: Boolean = false,
            topMarginDp: Int = 0,
        ) {
            val view = TextView(this).apply {
                this.text = text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
                setTextColor(Color.parseColor(colorHex))
                typeface = when {
                    mono && bold -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    mono -> Typeface.MONOSPACE
                    bold -> Typeface.DEFAULT_BOLD
                    else -> Typeface.DEFAULT
                }
                setLineSpacing(4f * dp, 1f)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = topMarginDp.dp()
            }
            container.addView(view, lp)
        }

        addText("vagcan", 28f, "#F8FAFC", bold = true)
        addText("Android Auto PoC · Sideload Gate", 14f, "#38BDF8", topMarginDp = 4)
        addText(
            "package: $packageName\nversion: $versionName",
            13f,
            "#94A3B8",
            mono = true,
            topMarginDp = 16,
        )
        addText("Android Auto checklist", 16f, "#E2E8F0", bold = true, topMarginDp = 28)
        addText(
            "1. Open Settings -> Connected devices -> Connection preferences -> Android Auto.\n" +
                "2. Tap Version 10x to unlock Developer settings.\n" +
                "3. Open menu -> Developer settings:\n" +
                "   • Set Application mode = Developer\n" +
                "   • Enable Unknown sources\n" +
                "4. For DHU: tap Start head unit server, then run `just aa-dhu`.\n" +
                "5. In-car: launch `vagcan` from the Android Auto app drawer.",
            14f,
            "#CBD5E1",
            topMarginDp = 10,
        )

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0F14"))
            addView(container)
        }
        setContentView(scroll)
    }
}
