package beyond

import kotlin.math.pow

/** The color mode a person picked; [SYSTEM] follows `prefers-color-scheme`. Stored in the [THEME_COOKIE] cookie. */
enum class Theme(val label: String) {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark");

    val value: String get() = name.lowercase()

    companion object {
        fun parse(value: String?): Theme = entries.firstOrNull { it.value == value } ?: SYSTEM
    }
}

/** The cookie that keeps the person's [Theme] across visits. */
const val THEME_COOKIE = "theme"

/** One color mode's colors. Every color on the pages comes from these, through CSS custom properties. */
data class Palette(
    val name: String,
    val bg: String,
    val card: String,
    val surface: String,
    val text: String,
    val muted: String,
    val border: String,
    val controlBorder: String,
    val link: String,
    val primary: String,
    val onPrimary: String,
    val focus: String,
    val noticeBg: String,
    val noticeBorder: String,
    val errorBg: String,
    val errorBorder: String,
    val errorText: String,
    val successBg: String,
    val successBorder: String,
    val badgeBg: String,
    val badgeText: String,
    val kindBg: String,
    val kindText: String,
) {
    /** Custom property name to color, in declaration order. */
    val variables: List<Pair<String, String>>
        get() = listOf(
            "bg" to bg, "card" to card, "surface" to surface, "text" to text, "muted" to muted, "border" to border,
            "control-border" to controlBorder, "link" to link, "primary" to primary, "on-primary" to onPrimary,
            "focus" to focus, "notice-bg" to noticeBg, "notice-border" to noticeBorder, "error-bg" to errorBg,
            "error-border" to errorBorder, "error-text" to errorText, "success-bg" to successBg,
            "success-border" to successBorder, "badge-bg" to badgeBg, "badge-text" to badgeText,
            "kind-bg" to kindBg, "kind-text" to kindText,
        )

    /** The foreground and background pairs the stylesheet uses, with the WCAG AA minimum each must meet. */
    fun contrastPairs(): List<ContrastPair> {
        val textMinimum = 4.5
        val uiMinimum = 3.0
        return listOf(
            ContrastPair("text on page", text, bg, textMinimum),
            ContrastPair("text on card", text, card, textMinimum),
            ContrastPair("text on surface", text, surface, textMinimum),
            ContrastPair("muted text on page", muted, bg, textMinimum),
            ContrastPair("muted text on card", muted, card, textMinimum),
            ContrastPair("muted text on surface", muted, surface, textMinimum),
            ContrastPair("link on page", link, bg, textMinimum),
            ContrastPair("link on card", link, card, textMinimum),
            ContrastPair("link on surface", link, surface, textMinimum),
            ContrastPair("primary button label", onPrimary, primary, textMinimum),
            ContrastPair("primary button and progress bar on page", primary, bg, uiMinimum),
            ContrastPair("primary button on card", primary, card, uiMinimum),
            ContrastPair("progress indicator on track", primary, surface, uiMinimum),
            ContrastPair("control border on page", controlBorder, bg, uiMinimum),
            ContrastPair("control border on card", controlBorder, card, uiMinimum),
            ContrastPair("control border on surface", controlBorder, surface, uiMinimum),
            ContrastPair("focus ring on page", focus, bg, uiMinimum),
            ContrastPair("focus ring on card", focus, card, uiMinimum),
            ContrastPair("focus ring on surface", focus, surface, uiMinimum),
            ContrastPair("text in notice", text, noticeBg, textMinimum),
            ContrastPair("error text", errorText, errorBg, textMinimum),
            ContrastPair("text in next step and goal reached", text, successBg, textMinimum),
            ContrastPair("muted text in next step", muted, successBg, textMinimum),
            ContrastPair("link in next step", link, successBg, textMinimum),
            ContrastPair("control border in next step", controlBorder, successBg, uiMinimum),
            ContrastPair("focus ring in next step", focus, successBg, uiMinimum),
            ContrastPair("next step edge", successBorder, bg, uiMinimum),
            ContrastPair("badge", badgeText, badgeBg, textMinimum),
            ContrastPair("goal kind", kindText, kindBg, textMinimum),
        )
    }
}

/** A foreground color on a background color that must reach [minimum] contrast. */
data class ContrastPair(val label: String, val foreground: String, val background: String, val minimum: Double)

val LIGHT_PALETTE = Palette(
    name = "light",
    bg = "#f8f9fc",
    card = "#ffffff",
    surface = "#f0f1f6",
    text = "#181821",
    muted = "#575866",
    border = "#dfe1ea",
    controlBorder = "#797c8b",
    link = "#4338ca",
    primary = "#4338ca",
    onPrimary = "#ffffff",
    focus = "#4338ca",
    noticeBg = "#fff4d6",
    noticeBorder = "#a86b00",
    errorBg = "#fdecec",
    errorBorder = "#c5221f",
    errorText = "#8c1d18",
    successBg = "#e7f4ea",
    successBorder = "#1e7e34",
    badgeBg = "#1b6e2e",
    badgeText = "#ffffff",
    kindBg = "#eef0ff",
    kindText = "#3730a3",
)

val DARK_PALETTE = Palette(
    name = "dark",
    bg = "#111218",
    card = "#191a23",
    surface = "#252633",
    text = "#eeeef5",
    muted = "#aeb0c0",
    border = "#343646",
    controlBorder = "#808398",
    link = "#b4baff",
    primary = "#a5b4fc",
    onPrimary = "#17153a",
    focus = "#a5b4fc",
    noticeBg = "#33290d",
    noticeBorder = "#d6a52c",
    errorBg = "#3a1716",
    errorBorder = "#f28b82",
    errorText = "#ffb4ab",
    successBg = "#11291a",
    successBorder = "#5bb974",
    badgeBg = "#5bb974",
    badgeText = "#0b2312",
    kindBg = "#262d4f",
    kindText = "#c6cdf7",
)

/** WCAG 2 contrast ratio between two `#rrggbb` colors, from 1 to 21. */
fun contrastRatio(a: String, b: String): Double {
    val (light, dark) = listOf(relativeLuminance(a), relativeLuminance(b)).sortedDescending()
    return (light + 0.05) / (dark + 0.05)
}

private fun relativeLuminance(hex: String): Double {
    val (r, g, b) = (0..2).map { i ->
        val channel = hex.removePrefix("#").substring(i * 2, i * 2 + 2).toInt(16) / 255.0
        if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}
