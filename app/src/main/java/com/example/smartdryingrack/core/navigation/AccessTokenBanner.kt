package com.example.smartdryingrack.core.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.AppColors

/** Shown on every main screen after the rack refuses a change with 401, until a token is saved. */
@Composable
fun AccessTokenBanner(onPair: () -> Unit, onSaveToken: (String) -> Boolean) {
    var entering by remember { mutableStateOf(false) }
    Surface(color = AppColors.Warning.copy(alpha = 0.16f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Key, contentDescription = null, tint = AppColors.Warning)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.token_banner_title), style = MaterialTheme.typography.titleSmall, color = AppColors.TextPrimary)
                    Text(stringResource(R.string.token_banner_body), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { entering = true }) { Text(stringResource(R.string.token_banner_enter)) }
                TextButton(onClick = onPair) { Text(stringResource(R.string.token_banner_pair)) }
            }
        }
    }
    if (entering) {
        var text by remember { mutableStateOf("") }
        var invalid by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { entering = false },
            icon = { Icon(Icons.Outlined.Key, contentDescription = null, tint = AppColors.Primary) },
            title = { Text(stringResource(R.string.token_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.token_dialog_body))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.trim(); invalid = false },
                        label = { Text(stringResource(R.string.remote_access_token_from_serial_monitor)) },
                        singleLine = true,
                        isError = invalid,
                        supportingText = { if (invalid) Text(stringResource(R.string.token_dialog_invalid)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { if (onSaveToken(text)) entering = false else invalid = true }, enabled = text.isNotBlank()) {
                    Text(stringResource(R.string.device_settings_save))
                }
            },
            dismissButton = { TextButton(onClick = { entering = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
