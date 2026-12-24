package com.dessalines.thumbkey.ui.components.keyboard

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration

const val LONG_PRESS_PREFS = "long_press"
const val LONG_PRESS_KEY = "millis"

/** The chosen long press time, or the phone's own when none was chosen. */
fun longPressMillis(
    context: Context,
    system: Long,
): Long = context.getSharedPreferences(LONG_PRESS_PREFS, Context.MODE_PRIVATE).getLong(LONG_PRESS_KEY, system)

/** Applies the keyboard's long press time to everything in [content]. */
@Composable
fun WithLongPressTime(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val base = LocalViewConfiguration.current
    val prefs = remember { context.getSharedPreferences(LONG_PRESS_PREFS, Context.MODE_PRIVATE) }
    var millis by remember { mutableLongStateOf(longPressMillis(context, base.longPressTimeoutMillis)) }
    // Follow the slider while the keyboard stays open
    DisposableEffect(prefs) {
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                millis = longPressMillis(context, base.longPressTimeoutMillis)
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val configuration =
        remember(base, millis) {
            object : ViewConfiguration by base {
                override val longPressTimeoutMillis = millis
            }
        }
    CompositionLocalProvider(LocalViewConfiguration provides configuration, content = content)
}
