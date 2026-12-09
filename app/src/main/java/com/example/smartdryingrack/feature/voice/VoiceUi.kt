package com.example.smartdryingrack.feature.voice

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.AppColors
import java.util.Locale

/** Opens Android's speech prompt; the result goes to [viewModel]. Returns the function that starts listening. */
@Composable
fun rememberVoiceInput(viewModel: VoiceViewModel, onUnavailable: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.voice_unavailable)
    val prompt = stringResource(R.string.voice_prompt)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
            if (heard.isNotEmpty()) viewModel.onHeard(heard)
        }
    }
    return remember(launcher) {
        {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            try { launcher.launch(intent) } catch (e: ActivityNotFoundException) { onUnavailable(unavailable) }
            Unit
        }
    }
}

@Composable
fun VoiceButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Outlined.Mic, contentDescription = stringResource(R.string.voice_button), tint = AppColors.Primary)
    }
}

/** Result messages, the rain confirmation and the list of commands. */
@Composable
fun VoiceFeedback(viewModel: VoiceViewModel, snackbar: SnackbarHostState, onSpeakAgain: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state.message, state.working) {
        val message = state.message ?: return@LaunchedEffect
        if (state.showHelp || state.confirm != null) return@LaunchedEffect
        if (!state.working) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(message, duration = if (state.working) SnackbarDuration.Indefinite else SnackbarDuration.Short)
    }
    state.confirm?.let {
        AlertDialog(onDismissRequest = viewModel::dismiss,
            icon = { Icon(Icons.Outlined.Umbrella, contentDescription = null, tint = AppColors.Warning) },
            title = { Text(stringResource(R.string.voice_confirm_title)) },
            text = { Text(stringResource(R.string.voice_confirm_body)) },
            confirmButton = { TextButton(onClick = viewModel::confirm) { Text(stringResource(R.string.control_extend_anyway), color = AppColors.Warning) } },
            dismissButton = { TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.cancel)) } })
    }
    if (state.showHelp) {
        AlertDialog(onDismissRequest = viewModel::dismiss,
            icon = { Icon(Icons.Outlined.Mic, contentDescription = null, tint = AppColors.Primary) },
            title = { Text(stringResource(R.string.voice_help_title)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    state.message?.let { Text(it, color = AppColors.Warning) }
                    Text(stringResource(R.string.voice_help_body))
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.dismiss(); onSpeakAgain() }) { Text(stringResource(R.string.voice_try_again)) } },
            dismissButton = { TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.voice_close)) } })
    }
}
