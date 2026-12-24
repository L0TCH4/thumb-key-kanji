package com.dessalines.thumbkey.ui.components.settings.behavior

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Abc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dessalines.thumbkey.R
import com.dessalines.thumbkey.textprocessors.JapaneseTextProcessor
import me.zhanghai.compose.preference.Preference

@Composable
fun UserDictionaryPreference() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(JapaneseTextProcessor.PREFS, Context.MODE_PRIVATE) }
    var draft by remember { mutableStateOf<String?>(null) } // non-null while the dialog is open

    Preference(
        title = { Text(stringResource(R.string.ja_dictionary)) },
        summary = { Text(stringResource(R.string.ja_dictionary_description)) },
        icon = { Icon(imageVector = Icons.Outlined.Abc, contentDescription = null) },
        onClick = { draft = prefs.getString(JapaneseTextProcessor.PREF_USER_DICTIONARY, "").orEmpty() },
    )

    draft?.let { text ->
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text(stringResource(R.string.ja_dictionary)) },
            text = {
                Column {
                    Text(stringResource(R.string.ja_dictionary_help))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp),
                    )
                    TextButton(
                        onClick = {
                            context
                                .getSharedPreferences(JapaneseTextProcessor.HISTORY_PREFS, Context.MODE_PRIVATE)
                                .edit()
                                .clear()
                                .apply()
                        },
                    ) { Text(stringResource(R.string.ja_clear_history)) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        prefs.edit().putString(JapaneseTextProcessor.PREF_USER_DICTIONARY, text).apply()
                        draft = null
                    },
                ) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { draft = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}
