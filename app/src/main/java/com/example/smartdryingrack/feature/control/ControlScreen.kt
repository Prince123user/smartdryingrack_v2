package com.example.smartdryingrack.feature.control

import android.text.format.DateFormat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import com.example.smartdryingrack.core.designsystem.MovementAction
import com.example.smartdryingrack.core.designsystem.NeonFeatureRow
import com.example.smartdryingrack.core.designsystem.NeonToggleRow
import com.example.smartdryingrack.core.designsystem.RackHero
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.AppColors
import com.example.smartdryingrack.core.designsystem.AdaptivePanes
import com.example.smartdryingrack.core.designsystem.Dimens
import com.example.smartdryingrack.core.designsystem.EmergencyStopButton
import com.example.smartdryingrack.core.designsystem.FuturisticToggle
import com.example.smartdryingrack.core.designsystem.GlassCard
import com.example.smartdryingrack.core.designsystem.ModeSelector
import com.example.smartdryingrack.core.designsystem.ScreenColumn
import com.example.smartdryingrack.domain.model.RackAction
import com.example.smartdryingrack.domain.model.ConnectionState
import com.example.smartdryingrack.domain.model.RackMode
import com.example.smartdryingrack.domain.model.RackState
import com.example.smartdryingrack.domain.model.RejectReason
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun ControlRoute(onHouseLights: () -> Unit = {}, onConnectionSettings: () -> Unit = {}, viewModel: ControlViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ControlScreen(state, viewModel, onHouseLights, onConnectionSettings)
}

@StringRes
private fun RejectReason.res(): Int = when (this) {
    RejectReason.OFFLINE -> R.string.reject_offline
    RejectReason.ALREADY_THERE -> R.string.reject_already
    RejectReason.BUSY -> R.string.reject_busy
    RejectReason.ERROR -> R.string.reject_error
    RejectReason.EMERGENCY_HOLD -> R.string.reject_hold
    RejectReason.NOT_A_COMMAND -> R.string.reject_none
    RejectReason.DEVICE_REFUSED -> R.string.reject_refused
}

@Composable
fun ControlScreen(state: ControlUiState, actions: ControlActions, onHouseLights: () -> Unit = {}, onConnectionSettings: () -> Unit = {}) {
    val online = state.connection == ConnectionState.ONLINE
    val haptic = LocalHapticFeedback.current
    var confirmExtend by rememberSaveable { mutableStateOf(false) }
    val move = { action: RackAction ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        actions.send(action)
    }
    // Emergency stop is pinned below the scrolling content so it can never scroll out of sight.
    ScreenColumn(wide = true, footer = { EmergencyStopButton(onClick = actions::emergencyStop, modifier = Modifier.fillMaxWidth()) }) {
      AdaptivePanes(start = {
        ModeSelector(state.mode, actions::setMode, Modifier.fillMaxWidth())

        if (!online) {
            GlassCard(Modifier.fillMaxWidth(), AppColors.Warning) {
                StatusText(Icons.Outlined.CloudOff, stringResource(if (state.pendingMovement != null) R.string.control_lost_moving else R.string.control_unavailable),
                    AppColors.Warning, bold = true)
                Text(stringResource(R.string.control_unverified), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onConnectionSettings) { Text(stringResource(R.string.control_connection_settings)) }
            }
        }
        RackHero(if (online) state.rackState else RackState.UNKNOWN)
        MotionStatus(state, online)
        if (online) state.rainWarning?.let { warning ->
            StatusText(Icons.Outlined.Umbrella, if (warning.detected) stringResource(R.string.control_rain_now)
                else stringResource(R.string.control_rain_forecast, warning.probability ?: 0), AppColors.Warning)
        }
      }, end = {

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MovementAction(stringResource(R.string.control_extend), Icons.Outlined.KeyboardDoubleArrowUp,
                state.availability.extend == null, {
                    // Extending in MANUAL while rain is likely is surprising: the rack will not come back in by itself.
                    if (state.mode == RackMode.MANUAL && state.rainWarning != null) confirmExtend = true else move(RackAction.EXTEND)
                }, Modifier.weight(1f))
            MovementAction(stringResource(R.string.control_retract), Icons.Outlined.KeyboardDoubleArrowDown,
                state.availability.retract == null, { move(RackAction.RETRACT) }, Modifier.weight(1f))
        }
        // The reason a command was refused sits right under the buttons that were refused.
        state.rejection?.let {
            val text = if (it == RejectReason.DEVICE_REFUSED) state.refusal ?: stringResource(it.res()) else stringResource(it.res())
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = AppColors.Warning)
                Text(text, color = AppColors.Warning, style = MaterialTheme.typography.bodyMedium)
            }
        }

        NeonFeatureRow(stringResource(R.string.control_house_lights), stringResource(R.string.control_house_lights_body),
            Icons.Outlined.Lightbulb, onHouseLights)
        NeonToggleRow(stringResource(R.string.control_buzzer), stringResource(when {
            !online -> R.string.control_buzzer_offline
            state.buzzerAvailable == false -> R.string.control_buzzer_unavailable
            state.mode == RackMode.AUTO && state.buzzerAutoRequired == true -> R.string.control_buzzer_auto
            state.mode == RackMode.AUTO -> R.string.control_buzzer_auto_old
            state.buzzerUpdating -> R.string.control_buzzer_waiting
            state.buzzerEnabled == null -> R.string.control_buzzer_old
            state.buzzerEnabled -> R.string.control_buzzer_on
            else -> R.string.control_buzzer_off
        }), Icons.AutoMirrored.Outlined.VolumeUp, checked = state.buzzerAvailable != false &&
                ((state.mode == RackMode.AUTO && state.buzzerAutoRequired == true) || state.buzzerEnabled == true),
            onChange = actions::setBuzzerEnabled,
            enabled = state.mode == RackMode.MANUAL && state.connection == ConnectionState.ONLINE && state.buzzerEnabled != null && state.buzzerAvailable != false && !state.buzzerUpdating)
        state.deviceMessage?.let { Text(it, color = AppColors.Warning, style = MaterialTheme.typography.bodySmall) }
        state.rainRaw?.let { Text(stringResource(if (online) R.string.control_rain_raw else R.string.control_rain_raw_stale, it),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary) }
        state.motionReason?.let { Text(stringResource(R.string.control_motion_reason, it.lowercase().replace('_', ' ')),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary) }

        NeonFeatureRow(stringResource(R.string.control_rain_protection), stringResource(R.string.control_rain_protection_body), Icons.Outlined.Umbrella)
        ScheduleCard(state, actions)
        Text(stringResource(R.string.control_stop_note), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
      })
    }

    if (confirmExtend) {
        val warning = state.rainWarning
        AlertDialog(onDismissRequest = { confirmExtend = false },
            icon = { Icon(Icons.Outlined.Umbrella, contentDescription = null, tint = AppColors.Warning) },
            title = { Text(stringResource(R.string.control_extend_rain_title)) },
            text = { Text(if (warning == null || warning.detected) stringResource(R.string.control_extend_rain_detected)
                else stringResource(R.string.control_extend_rain_forecast, warning.probability ?: 0)) },
            confirmButton = { TextButton(onClick = { confirmExtend = false; move(RackAction.EXTEND) }) {
                Text(stringResource(R.string.control_extend_anyway), color = AppColors.Warning) } },
            dismissButton = { TextButton(onClick = { confirmExtend = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

/** What the rack is doing right now, with progress while it moves. */
@Composable
private fun MotionStatus(state: ControlUiState, online: Boolean) {
    if (!online) return
    val moving = when {
        state.rackState == RackState.EXTENDING || state.pendingMovement == RackState.EXTENDED -> R.string.control_extending
        state.rackState == RackState.RETRACTING || state.pendingMovement == RackState.RETRACTED -> R.string.control_retracting
        else -> null
    }
    when {
        moving != null -> Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(moving), color = AppColors.Primary, fontWeight = FontWeight.SemiBold)
            if (state.pendingMovement != null && state.rackState !in setOf(RackState.EXTENDING, RackState.RETRACTING))
                Text(stringResource(R.string.control_waiting_state), color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = AppColors.Primary, trackColor = AppColors.Border)
        }
        state.rackState == RackState.UNKNOWN -> StatusText(Icons.Outlined.HelpOutline, stringResource(R.string.control_unknown_position), AppColors.Warning)
        state.rackState == RackState.ERROR -> StatusText(Icons.Outlined.ErrorOutline, stringResource(R.string.control_fault), AppColors.Danger)
    }
}

/** Status shown with an icon and words, never colour alone. */
@Composable
private fun StatusText(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: androidx.compose.ui.graphics.Color, bold: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = color)
        Text(text, color = color, fontWeight = if (bold) FontWeight.Bold else null, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleCard(state: ControlUiState, actions: ControlActions) {
    var editing by remember { mutableStateOf<Boolean?>(null) }
    val schedule = state.schedule
    val formatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }

    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.schedule), style = MaterialTheme.typography.titleMedium, color = AppColors.TextPrimary, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        FuturisticToggle(stringResource(R.string.schedule_enabled), schedule.enabled) { actions.setScheduleEnabled(it) }
        TimeRow(stringResource(R.string.schedule_out), formatter.format(schedule.extendTime)) { editing = true }
        TimeRow(stringResource(R.string.schedule_in), formatter.format(schedule.retractTime)) { editing = false }
        Spacer(Modifier.height(8.dp))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach { day ->
                val full = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
                FilterChip(
                    selected = schedule.isDayEnabled(day),
                    onClick = { actions.setDay(day, !schedule.isDayEnabled(day)) },
                    label = { Text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault())) },
                    modifier = Modifier.semantics { contentDescription = full }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (!schedule.extendTime.isBefore(schedule.retractTime)) {
            Text(stringResource(R.string.schedule_order), color = AppColors.Danger)
        }
        Text(stringResource(R.string.schedule_note),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
    }

    editing?.let { isExtend ->
        TimeDialog(
            initial = if (isExtend) schedule.extendTime else schedule.retractTime,
            onDismiss = { editing = null },
            onConfirm = {
                if (isExtend) actions.setExtendTime(it) else actions.setRetractTime(it)
                editing = null
            }
        )
    }
}

@Composable
private fun TimeRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.MinTouch).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = AppColors.TextPrimary)
        Text(value, color = AppColors.Primary, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onConfirm: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(picker.hour, picker.minute)) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimePicker(state = picker) }
    )
}
