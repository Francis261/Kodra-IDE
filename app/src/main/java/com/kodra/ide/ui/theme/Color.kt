package com.kodra.ide.ui.theme

import androidx.compose.ui.graphics.Color

// Core Obsidian IDE Palette
val ObsidianBg = Color(0xFF0B0F14)
val ObsidianSurface = Color(0xFF111720)
val ObsidianSurfaceElevated = Color(0xFF161E2A)
val ObsidianSurfaceHighest = Color(0xFF1E2836)
val ObsidianBorder = Color(0xFF243041)
val ObsidianBorderSubtle = Color(0xFF1B2432)

val CyanAccent = Color(0xFF22D3EE)
val CyanAccentDim = Color(0xFF0E7490)
val EmeraldAccent = Color(0xFF34D399)
val EmeraldContainer = Color(0xFF0D2B22)
val IndigoAccent = Color(0xFF818CF8)
val IndigoContainer = Color(0xFF1E1F42)
val AmberWarning = Color(0xFFFBBF24)
val AmberContainer = Color(0xFF2E2208)
val RoseError = Color(0xFFF87171)
val RoseContainer = Color(0xFF351317)

val TextPrimary = Color(0xFFE6EDF3)
val TextSecondary = Color(0xFF91A0B5)
val TextMuted = Color(0xFF5D6B80)

// Syntax Highlighting Palette (Editor Theme Support)
data class EditorSyntaxTheme(
    val id: String,
    val displayName: String,
    val background: Color,
    val gutterBg: Color,
    val lineHighlight: Color,
    val textDefault: Color,
    val lineNumber: Color,
    val lineNumberActive: Color,
    val key: Color,
    val string: Color,
    val number: Color,
    val booleanNull: Color,
    val keyword: Color,
    val typeName: Color,
    val punctuation: Color,
    val bracketMatchBg: Color,
    val comment: Color,
    val errorBg: Color,
    val errorUnderline: Color,
    val warningBg: Color,
    val warningUnderline: Color,
    val searchMatchBg: Color,
    val selectionBg: Color
)

val ObsidianDarkSyntaxTheme = EditorSyntaxTheme(
    id = "obsidian",
    displayName = "Obsidian Dark",
    background = Color(0xFF0B0F14),
    gutterBg = Color(0xFF0E131A),
    lineHighlight = Color(0xFF151C26),
    textDefault = Color(0xFFE6EDF3),
    lineNumber = Color(0xFF475569),
    lineNumberActive = Color(0xFF22D3EE),
    key = Color(0xFF7DD3FC),
    string = Color(0xFF86EFAC),
    number = Color(0xFFFCD34D),
    booleanNull = Color(0xFFC084FC),
    keyword = Color(0xFFF472B6),
    typeName = Color(0xFF38BDF8),
    punctuation = Color(0xFF7C8CA3),
    bracketMatchBg = Color(0xFF1F4E5F),
    comment = Color(0xFF5E6D82),
    errorBg = Color(0x33F87171),
    errorUnderline = Color(0xFFF87171),
    warningBg = Color(0x28FBBF24),
    warningUnderline = Color(0xFFFBBF24),
    searchMatchBg = Color(0x4D22D3EE),
    selectionBg = Color(0x4022D3EE)
)

val MidnightSlateSyntaxTheme = EditorSyntaxTheme(
    id = "midnight",
    displayName = "Midnight Slate",
    background = Color(0xFF0F172A),
    gutterBg = Color(0xFF111C33),
    lineHighlight = Color(0xFF1A2642),
    textDefault = Color(0xFFF1F5F9),
    lineNumber = Color(0xFF4E607D),
    lineNumberActive = Color(0xFF818CF8),
    key = Color(0xFF93C5FD),
    string = Color(0xFF6EE7B7),
    number = Color(0xFFFDBA74),
    booleanNull = Color(0xFFD8B4FE),
    keyword = Color(0xFFFB7185),
    typeName = Color(0xFF67E8F9),
    punctuation = Color(0xFF94A3B8),
    bracketMatchBg = Color(0xFF312E81),
    comment = Color(0xFF64748B),
    errorBg = Color(0x33EF4444),
    errorUnderline = Color(0xFFF87171),
    warningBg = Color(0x28F59E0B),
    warningUnderline = Color(0xFFFBBF24),
    searchMatchBg = Color(0x55818CF8),
    selectionBg = Color(0x45818CF8)
)

val MonokaiProSyntaxTheme = EditorSyntaxTheme(
    id = "monokai",
    displayName = "Monokai Pro",
    background = Color(0xFF1D1A1F),
    gutterBg = Color(0xFF211D24),
    lineHighlight = Color(0xFF2B2630),
    textDefault = Color(0xFFFCFCFA),
    lineNumber = Color(0xFF655D6E),
    lineNumberActive = Color(0xFFFFD866),
    key = Color(0xFF78DCE8),
    string = Color(0xFFFFD866),
    number = Color(0xFFAB9DF2),
    booleanNull = Color(0xFFFC9867),
    keyword = Color(0xFFFF6188),
    typeName = Color(0xFFA9DC76),
    punctuation = Color(0xFF939293),
    bracketMatchBg = Color(0xFF4E3F5C),
    comment = Color(0xFF727072),
    errorBg = Color(0x33FF6188),
    errorUnderline = Color(0xFFFF6188),
    warningBg = Color(0x28FFD866),
    warningUnderline = Color(0xFFFFD866),
    searchMatchBg = Color(0x4DFFD866),
    selectionBg = Color(0x40AB9DF2)
)

val HighContrastSyntaxTheme = EditorSyntaxTheme(
    id = "high_contrast",
    displayName = "High Contrast",
    background = Color(0xFF000000),
    gutterBg = Color(0xFF050505),
    lineHighlight = Color(0xFF14181F),
    textDefault = Color(0xFFFFFFFF),
    lineNumber = Color(0xFF738091),
    lineNumberActive = Color(0xFF00F0FF),
    key = Color(0xFF00E5FF),
    string = Color(0xFF00FF9C),
    number = Color(0xFFFFEA00),
    booleanNull = Color(0xFFFF80FF),
    keyword = Color(0xFFFF5252),
    typeName = Color(0xFF40C4FF),
    punctuation = Color(0xFFB0BEC5),
    bracketMatchBg = Color(0xFF005B66),
    comment = Color(0xFF8C96A5),
    errorBg = Color(0x44FF1744),
    errorUnderline = Color(0xFFFF5252),
    warningBg = Color(0x33FFEA00),
    warningUnderline = Color(0xFFFFEA00),
    searchMatchBg = Color(0x5500F0FF),
    selectionBg = Color(0x5500E5FF)
)

val AllEditorThemes = listOf(
    ObsidianDarkSyntaxTheme,
    MidnightSlateSyntaxTheme,
    MonokaiProSyntaxTheme,
    HighContrastSyntaxTheme
)

fun editorThemeById(id: String): EditorSyntaxTheme =
    AllEditorThemes.firstOrNull { it.id == id } ?: ObsidianDarkSyntaxTheme
