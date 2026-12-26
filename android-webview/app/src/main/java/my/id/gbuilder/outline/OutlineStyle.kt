package my.id.gbuilder.outline

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Token visual yang disalin dari tema resmi Outline web
 * (`shared/styles/theme.ts`: buildLightTheme/buildDarkTheme) supaya layar
 * native menyatu dengan versi web — bukan meniru dari ingatan:
 * light: background #FFFFFF, sidebar/input hsl(212 31% 95%),
 * text #111319, textSecondary #394351, divider #DAE1E9, accent #0366D6,
 * codeBackground #F4F7FA; dark: background #111319, sidebar #08090C,
 * text #E6E6E6, accent #137FFB, codeBackground #1D202A.
 * Font web adalah system sans (Inter/Roboto) dengan bobot 400/500/600 —
 * padanan Android: sans-serif regular / sans-serif-medium.
 */
object OutlineStyle {

    data class Palette(
        val background: Int,
        val surface: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val textTertiary: Int,
        val divider: Int,
        val accent: Int,
        val buttonBackground: Int,
        val buttonBorder: Int,
        val inputBackground: Int,
        val codeBackground: Int,
        val codeBorder: Int,
        val codeText: Int,
        val quoteBar: Int,
        val highlight: Int
    )

    fun isDark(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    fun palette(context: Context): Palette =
        if (isDark(context)) Dark else Light

    private val Light = Palette(
        background = Color.parseColor("#FFFFFF"),
        surface = Color.parseColor("#EEF2F6"), // hsl(212 31% 95%)
        textPrimary = Color.parseColor("#111319"), // almostBlack
        textSecondary = Color.parseColor("#394351"), // slateDark
        textTertiary = Color.parseColor("#66778F"), // slate
        divider = Color.parseColor("#DAE1E9"), // slateLight
        accent = Color.parseColor("#0366D6"),
        buttonBackground = Color.WHITE,
        buttonBorder = Color.parseColor("#D9E1EA"), // hsl(212 31% 88%)
        inputBackground = Color.parseColor("#EEF2F6"), // warmGrey
        codeBackground = Color.parseColor("#F4F7FA"), // smoke
        codeBorder = Color.parseColor("#E8EBED"), // smokeDark
        codeText = Color.parseColor("#2F3336"), // lightBlack
        quoteBar = Color.parseColor("#DAE1E9"), // slateLight
        highlight = Color.parseColor("#FDEA9B")
    )

    private val Dark = Palette(
        background = Color.parseColor("#111319"), // almostBlack
        surface = Color.parseColor("#08090C"), // veryDarkBlue (sidebar)
        textPrimary = Color.parseColor("#E6E6E6"), // almostWhite
        textSecondary = Color.parseColor("#8A97AB"),
        textTertiary = Color.parseColor("#66778F"), // slate
        divider = Color.parseColor("#2A2E38"),
        accent = Color.parseColor("#137FFB"),
        buttonBackground = Color.parseColor("#111319"),
        buttonBorder = Color.parseColor("#394351"), // slateDark
        inputBackground = Color.parseColor("#262D36"),
        codeBackground = Color.parseColor("#1D202A"),
        codeBorder = Color.parseColor("#343A4A"),
        codeText = Color.parseColor("#E6E6E6"),
        quoteBar = Color.parseColor("#E6E6E6"),
        highlight = Color.parseColor("#FDEA9B")
    )

    /** Bobot 500 khas Outline (sans-serif-medium). */
    fun mediumTypeface(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun roundedBackground(context: Context, fill: Int, stroke: Int?, radiusDp: Float = 8f): GradientDrawable {
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fill)
            if (stroke != null) setStroke((1 * density).toInt().coerceAtLeast(1), stroke)
        }
    }

    /** Tombol netral gaya Outline: putih/permukaan, teks almostBlack, border tipis membulat. */
    fun styleNeutralButton(button: Button, context: Context) {
        val p = palette(context)
        button.background = roundedBackground(context, p.buttonBackground, p.buttonBorder)
        button.setTextColor(p.textPrimary)
        button.typeface = mediumTypeface()
        button.isAllCaps = false
        button.textSize = 14f
    }

    /** Input gaya web: latar warmGrey, border slateLight, sudut membulat. */
    fun styleInput(input: EditText, context: Context) {
        val p = palette(context)
        input.background = roundedBackground(context, p.inputBackground, p.divider)
        input.setTextColor(p.textPrimary)
        input.setHintTextColor(p.textTertiary)
        input.setPadding(
            (12 * context.resources.displayMetrics.density).toInt(),
            (10 * context.resources.displayMetrics.density).toInt(),
            (12 * context.resources.displayMetrics.density).toInt(),
            (10 * context.resources.displayMetrics.density).toInt()
        )
    }

    /** Garis pemisah 1dp warna slateLight (divider tema). */
    fun dividerView(context: Context): View = View(context).apply {
        val density = context.resources.displayMetrics.density
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (1 * density).toInt().coerceAtLeast(1)
        )
        setBackgroundColor(palette(context).divider)
    }
}
