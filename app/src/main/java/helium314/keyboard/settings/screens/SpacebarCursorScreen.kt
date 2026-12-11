// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.dialogs.SliderDialog
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.SliderPreference
import helium314.keyboard.settings.preferences.SwitchPreference
import kotlin.math.roundToInt

@Composable
fun SpacebarCursorScreen(
    onClickBack: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    val b = (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    val enabled = prefs.getBoolean(Settings.PREF_SPACEBAR_CURSOR, Defaults.PREF_SPACEBAR_CURSOR)
    val selectWord = prefs.getBoolean(Settings.PREF_SPACEBAR_CURSOR_SELECT_WORD, Defaults.PREF_SPACEBAR_CURSOR_SELECT_WORD)
    val edge = prefs.getBoolean(Settings.PREF_SPACEBAR_CURSOR_EDGE, Defaults.PREF_SPACEBAR_CURSOR_EDGE)
    val items = listOf(
        Settings.PREF_SPACEBAR_CURSOR,
        if (enabled) Settings.PREF_SPACEBAR_CURSOR_HOLD_TIME else null,
        if (enabled) Settings.PREF_SPACEBAR_CURSOR_SELECT_WORD else null,
        if (enabled && selectWord) Settings.PREF_SPACEBAR_CURSOR_STILL_TIME else null,
        if (enabled) Settings.PREF_SPACEBAR_CURSOR_SPEED else null,
        if (enabled) Settings.PREF_SPACEBAR_CURSOR_EDGE else null,
        if (enabled && edge) Settings.PREF_SPACEBAR_CURSOR_EDGE_START else null,
        if (enabled && edge) Settings.PREF_SPACEBAR_CURSOR_EDGE_TOP else null,
        if (enabled) Settings.PREF_SPACEBAR_CURSOR_TOOLBAR else null,
        if (enabled) Settings.PREF_SPACEBAR_CURSOR_COPY_MENU else null,
    )
    SearchSettingsScreen(
        onClickBack = onClickBack,
        title = stringResource(R.string.settings_screen_spacebar_cursor),
        settings = items
    )
}

fun createSpacebarCursorSettings(context: Context) = listOf(
    Setting(context, Settings.PREF_SPACEBAR_CURSOR, R.string.spacebar_cursor_enabled, R.string.spacebar_cursor_enabled_summary) {
        SwitchPreference(it, Defaults.PREF_SPACEBAR_CURSOR)
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_HOLD_TIME, R.string.spacebar_cursor_hold_time) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_SPACEBAR_CURSOR_HOLD_TIME,
            range = 100f..1000f,
            description = { stringResource(R.string.abbreviation_unit_milliseconds, it.toString()) }
        )
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_SELECT_WORD, R.string.spacebar_cursor_select_word, R.string.spacebar_cursor_select_word_summary) {
        SwitchPreference(it, Defaults.PREF_SPACEBAR_CURSOR_SELECT_WORD)
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_STILL_TIME, R.string.spacebar_cursor_still_time) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_SPACEBAR_CURSOR_STILL_TIME,
            range = 400f..3000f,
            description = { stringResource(R.string.abbreviation_unit_milliseconds, it.toString()) }
        )
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_SPEED, R.string.spacebar_cursor_speed) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = Defaults.PREF_SPACEBAR_CURSOR_SPEED,
            range = 0f..100f,
            description = { it.toString() }
        )
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_EDGE, R.string.spacebar_cursor_edge, R.string.spacebar_cursor_edge_summary) {
        SwitchPreference(it, Defaults.PREF_SPACEBAR_CURSOR_EDGE)
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_EDGE_START, R.string.spacebar_cursor_edge_start) {
        EdgePacePreference(
            name = it.title,
            key = it.key,
            paces = START_PACES,
            defaultMs = Defaults.PREF_SPACEBAR_CURSOR_EDGE_START,
        )
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_EDGE_TOP, R.string.spacebar_cursor_edge_top) {
        EdgePacePreference(
            name = it.title,
            key = it.key,
            paces = TOP_PACES,
            defaultMs = Defaults.PREF_SPACEBAR_CURSOR_EDGE_TOP,
        )
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_TOOLBAR, R.string.spacebar_cursor_toolbar, R.string.spacebar_cursor_toolbar_summary) {
        SwitchPreference(it, Defaults.PREF_SPACEBAR_CURSOR_TOOLBAR)
    },
    Setting(context, Settings.PREF_SPACEBAR_CURSOR_COPY_MENU, R.string.spacebar_cursor_copy_menu, R.string.spacebar_cursor_copy_menu_summary) {
        SwitchPreference(it, Defaults.PREF_SPACEBAR_CURSOR_COPY_MENU)
    },
)

private val START_PACES = intArrayOf(200, 175, 150, 125, 100, 75, 50, 25)
private val TOP_PACES = intArrayOf(36, 32, 28, 24, 20, 16, 12, 8)

@Composable
private fun EdgePacePreference(
    name: String,
    key: String,
    paces: IntArray,
    defaultMs: Int,
) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val b = (ctx.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()
    if ((b?.value ?: 0) < 0)
        Log.v("irrelevant", "stupid way to trigger recomposition on preference change")
    val saved = prefs.getInt(key, defaultMs)
    val pace = if (saved in paces) saved else defaultMs
    val index = paces.indexOf(pace)
    var showDialog by rememberSaveable { mutableStateOf(false) }
    Preference(
        name = name,
        onClick = { showDialog = true },
        description = stringResource(R.string.abbreviation_unit_milliseconds, pace.toString()),
    )
    if (showDialog) {
        SliderDialog(
            onDismissRequest = { showDialog = false },
            onDone = { sliderIndex ->
                val chosen = paces[sliderIndex.roundToInt().coerceIn(0, paces.lastIndex)]
                prefs.edit { putInt(key, chosen) }
            },
            initialValue = index.toFloat(),
            range = 0f..(paces.lastIndex.toFloat()),
            intermediateSteps = paces.size - 2,
            slowerLabel = stringResource(R.string.spacebar_cursor_edge_slower),
            fasterLabel = stringResource(R.string.spacebar_cursor_edge_faster),
            title = { Text(name) },
            showDefault = true,
            onDefault = { prefs.edit { remove(key) } },
            positionString = { sliderIndex ->
                val ms = paces[sliderIndex.roundToInt().coerceIn(0, paces.lastIndex)]
                stringResource(R.string.abbreviation_unit_milliseconds, ms.toString())
            },
        )
    }
}

@Preview
@Composable
private fun Preview() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            SpacebarCursorScreen { }
        }
    }
}
