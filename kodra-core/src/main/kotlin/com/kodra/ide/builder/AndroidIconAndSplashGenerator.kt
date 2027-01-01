package com.kodra.ide.builder

import com.kodra.ide.compiler.ir.IrApp

/**
 * Generates valid Android adaptive launcher icon resources (API 26+ with Android 13+ monochrome
 * themed layer) and Android 12+ splash screen styles from an [IrApp]'s theme palette.
 *
 * Pure Kotlin — zero Android SDK imports; produces XML files ready for `aapt2 compile` and Gradle.
 */
object AndroidIconAndSplashGenerator {

    private val HEX_6 = Regex("^#[0-9A-Fa-f]{6}$")
    private val HEX_8 = Regex("^#[0-9A-Fa-f]{8}$")

    /**
     * Returns a map of Android resource relative paths (starting with `res/`) to XML contents.
     */
    fun generate(ir: IrApp, styleName: String = "KodraTheme"): Map<String, String> {
        val primary = normalizeHexColor(ir.primaryColor, "#22D3EE")
        val secondary = normalizeHexColor(ir.secondaryColor, "#818CF8")
        val bg = normalizeHexColor(ir.backgroundColor, "#0B0F14")
        val surface = normalizeHexColor(ir.surfaceColor, "#151C26")
        val appLabel = escapeXml(ir.name.ifBlank { "Kodra App" })

        return linkedMapOf(
            "res/drawable/ic_launcher_background.xml" to backgroundVectorXml(bg, surface),
            "res/drawable/ic_launcher_foreground.xml" to foregroundVectorXml(primary, secondary, appLabel),
            "res/drawable/ic_launcher_monochrome.xml" to monochromeVectorXml(appLabel),
            "res/mipmap-anydpi-v26/ic_launcher.xml" to adaptiveIconXml(),
            "res/mipmap-anydpi-v26/ic_launcher_round.xml" to adaptiveIconXml(),
            "res/values-v31/styles.xml" to splashV31StylesXml(bg, styleName)
        )
    }

    /**
     * Validates `#RRGGBB` / `#AARRGGBB` hex colors so malformed theme input never breaks `aapt2`.
     */
    fun normalizeHexColor(raw: String?, fallback: String): String {
        val trimmed = raw?.trim().orEmpty()
        return when {
            HEX_6.matches(trimmed) || HEX_8.matches(trimmed) -> trimmed.uppercase()
            else -> fallback
        }
    }

    private fun adaptiveIconXml(): String = """
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
""".trimIndent() + "\n"

    private fun backgroundVectorXml(bgHex: String, surfaceHex: String): String = """
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="$bgHex"
        android:pathData="M0,0h108v108h-108z" />
    <path
        android:fillColor="$surfaceHex"
        android:fillAlpha="0.65"
        android:pathData="M0,70 C32,54 76,54 108,70 L108,108 L0,108 Z" />
</vector>
""".trimIndent() + "\n"

    private fun foregroundVectorXml(primaryHex: String, secondaryHex: String, appLabel: String): String = """
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Adaptive icon badge for $appLabel (kept inside 66x66 safe zone: x,y in 21..87) -->
    <path
        android:fillColor="$primaryHex"
        android:pathData="M54,24 L79,39 L79,69 L54,84 L29,69 L29,39 Z" />
    <path
        android:fillColor="$secondaryHex"
        android:pathData="M54,33 L70,42 L70,66 L54,75 L38,66 L38,42 Z" />
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M48,43 L62,54 L48,65 Z" />
</vector>
""".trimIndent() + "\n"

    private fun monochromeVectorXml(appLabel: String): String = """
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Monochrome themed icon layer for $appLabel -->
    <path
        android:fillColor="#000000"
        android:pathData="M54,24 L79,39 L79,69 L54,84 L29,69 L29,39 Z M54,33 L38,42 L38,66 L54,75 L70,66 L70,42 Z" />
    <path
        android:fillColor="#000000"
        android:pathData="M48,43 L62,54 L48,65 Z" />
</vector>
""".trimIndent() + "\n"

    private fun splashV31StylesXml(bgHex: String, styleName: String): String = """
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="${escapeXml(styleName)}" parent="@android:style/Theme.DeviceDefault.NoActionBar">
        <item name="android:windowBackground">@color/kodra_splash_bg</item>
        <item name="android:statusBarColor">@color/kodra_splash_bg</item>
        <item name="android:windowSplashScreenBackground">$bgHex</item>
        <item name="android:windowSplashScreenAnimatedIcon">@mipmap/ic_launcher</item>
        <item name="android:windowSplashScreenIconBackgroundColor">@color/kodra_splash_bg</item>
    </style>
</resources>
""".trimIndent() + "\n"

    private fun escapeXml(s: String): String =
        s.replace("--", "-")
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
