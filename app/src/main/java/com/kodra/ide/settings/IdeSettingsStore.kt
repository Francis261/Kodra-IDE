package com.kodra.ide.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kodraSettingsDataStore by preferencesDataStore(name = "kodra_ide_settings")

data class IdeSettings(
    val editorFontSizeSp: Int = 13,
    val editorThemeId: String = "obsidian",
    val tabSize: Int = 2,
    val autoSave: Boolean = true,
    val autoIndent: Boolean = true,
    val wordWrap: Boolean = false,
    val showLineNumbers: Boolean = true,
    val showMinimap: Boolean = true,
    val syntaxHighlighting: Boolean = true,
    val autoComplete: Boolean = true,
    val autoFixHints: Boolean = true,
    val optimizerEnabled: Boolean = true,
    val defaultBuildType: String = "DEBUG",
    val remoteBuildServerUrl: String = "",
    val releaseKeystoreAlias: String = "",
    val releaseKeystoreDn: String = ""
)

class IdeSettingsStore(private val context: Context) {

    private object Keys {
        val FONT_SIZE = intPreferencesKey("editor_font_size")
        val THEME_ID = stringPreferencesKey("editor_theme_id")
        val TAB_SIZE = intPreferencesKey("tab_size")
        val AUTO_SAVE = booleanPreferencesKey("auto_save")
        val AUTO_INDENT = booleanPreferencesKey("auto_indent")
        val WORD_WRAP = booleanPreferencesKey("word_wrap")
        val LINE_NUMBERS = booleanPreferencesKey("show_line_numbers")
        val MINIMAP = booleanPreferencesKey("show_minimap")
        val SYNTAX_HIGHLIGHT = booleanPreferencesKey("syntax_highlighting")
        val AUTO_COMPLETE = booleanPreferencesKey("auto_complete")
        val AUTO_FIX_HINTS = booleanPreferencesKey("auto_fix_hints")
        val OPTIMIZER_ENABLED = booleanPreferencesKey("optimizer_enabled")
        val DEFAULT_BUILD_TYPE = stringPreferencesKey("default_build_type")
        val REMOTE_SERVER_URL = stringPreferencesKey("remote_build_server_url")
        val RELEASE_ALIAS = stringPreferencesKey("release_keystore_alias")
        val RELEASE_DN = stringPreferencesKey("release_keystore_dn")
    }

    val settings: Flow<IdeSettings> = context.kodraSettingsDataStore.data.map { prefs ->
        IdeSettings(
            editorFontSizeSp = (prefs[Keys.FONT_SIZE] ?: 13).coerceIn(10, 22),
            editorThemeId = prefs[Keys.THEME_ID] ?: "obsidian",
            tabSize = (prefs[Keys.TAB_SIZE] ?: 2).coerceIn(2, 8),
            autoSave = prefs[Keys.AUTO_SAVE] ?: true,
            autoIndent = prefs[Keys.AUTO_INDENT] ?: true,
            wordWrap = prefs[Keys.WORD_WRAP] ?: false,
            showLineNumbers = prefs[Keys.LINE_NUMBERS] ?: true,
            showMinimap = prefs[Keys.MINIMAP] ?: true,
            syntaxHighlighting = prefs[Keys.SYNTAX_HIGHLIGHT] ?: true,
            autoComplete = prefs[Keys.AUTO_COMPLETE] ?: true,
            autoFixHints = prefs[Keys.AUTO_FIX_HINTS] ?: true,
            optimizerEnabled = prefs[Keys.OPTIMIZER_ENABLED] ?: true,
            defaultBuildType = prefs[Keys.DEFAULT_BUILD_TYPE] ?: "DEBUG",
            remoteBuildServerUrl = prefs[Keys.REMOTE_SERVER_URL] ?: "",
            releaseKeystoreAlias = prefs[Keys.RELEASE_ALIAS] ?: "",
            releaseKeystoreDn = prefs[Keys.RELEASE_DN] ?: ""
        )
    }

    suspend fun update(transform: (IdeSettings) -> IdeSettings) {
        context.kodraSettingsDataStore.edit { prefs ->
            val current = IdeSettings(
                editorFontSizeSp = prefs[Keys.FONT_SIZE] ?: 13,
                editorThemeId = prefs[Keys.THEME_ID] ?: "obsidian",
                tabSize = prefs[Keys.TAB_SIZE] ?: 2,
                autoSave = prefs[Keys.AUTO_SAVE] ?: true,
                autoIndent = prefs[Keys.AUTO_INDENT] ?: true,
                wordWrap = prefs[Keys.WORD_WRAP] ?: false,
                showLineNumbers = prefs[Keys.LINE_NUMBERS] ?: true,
                showMinimap = prefs[Keys.MINIMAP] ?: true,
                syntaxHighlighting = prefs[Keys.SYNTAX_HIGHLIGHT] ?: true,
                autoComplete = prefs[Keys.AUTO_COMPLETE] ?: true,
                autoFixHints = prefs[Keys.AUTO_FIX_HINTS] ?: true,
                optimizerEnabled = prefs[Keys.OPTIMIZER_ENABLED] ?: true,
                defaultBuildType = prefs[Keys.DEFAULT_BUILD_TYPE] ?: "DEBUG",
                remoteBuildServerUrl = prefs[Keys.REMOTE_SERVER_URL] ?: "",
                releaseKeystoreAlias = prefs[Keys.RELEASE_ALIAS] ?: "",
                releaseKeystoreDn = prefs[Keys.RELEASE_DN] ?: ""
            )
            val updated = transform(current)
            prefs[Keys.FONT_SIZE] = updated.editorFontSizeSp.coerceIn(10, 22)
            prefs[Keys.THEME_ID] = updated.editorThemeId
            prefs[Keys.TAB_SIZE] = updated.tabSize.coerceIn(2, 8)
            prefs[Keys.AUTO_SAVE] = updated.autoSave
            prefs[Keys.AUTO_INDENT] = updated.autoIndent
            prefs[Keys.WORD_WRAP] = updated.wordWrap
            prefs[Keys.LINE_NUMBERS] = updated.showLineNumbers
            prefs[Keys.MINIMAP] = updated.showMinimap
            prefs[Keys.SYNTAX_HIGHLIGHT] = updated.syntaxHighlighting
            prefs[Keys.AUTO_COMPLETE] = updated.autoComplete
            prefs[Keys.AUTO_FIX_HINTS] = updated.autoFixHints
            prefs[Keys.OPTIMIZER_ENABLED] = updated.optimizerEnabled
            prefs[Keys.DEFAULT_BUILD_TYPE] = updated.defaultBuildType
            prefs[Keys.REMOTE_SERVER_URL] = updated.remoteBuildServerUrl.trim()
            prefs[Keys.RELEASE_ALIAS] = updated.releaseKeystoreAlias.trim()
            prefs[Keys.RELEASE_DN] = updated.releaseKeystoreDn.trim()
        }
    }
}
