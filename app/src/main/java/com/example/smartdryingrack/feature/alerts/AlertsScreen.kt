package com.example.smartdryingrack.feature.alerts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.domain.model.AlertCategory

@Composable
fun AlertsRoute(viewModel: AlertsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AlertsScreen(state, viewModel)
}

/** The single inbox for alerts and, on request, all rack activity. Its title is in the top bar. */
@Composable
fun AlertsScreen(state: AlertsUiState, viewModel: AlertsViewModel) {
    var clearRequested by remember { mutableStateOf(false) }
    val unread = state.alerts.filterNot { it.read }
    val read = state.alerts.filter { it.read }
    ScreenColumn {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !state.allActivity && state.filter == null, onClick = { viewModel.setFilter(null) },
                label = { Text(stringResource(R.string.alerts_filter_all)) })
            AlertCategory.entries.forEach { category -> FilterChip(selected = state.filter == category,
                onClick = { viewModel.setFilter(category) }, label = { Text(category.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
            FilterChip(selected = state.allActivity, onClick = viewModel::showAllActivity,
                label = { Text(stringResource(R.string.alerts_filter_activity)) })
        }
        Text(stringResource(R.string.alerts_unread), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() })
        if (unread.isEmpty()) {
            if (state.allActivity) EmptyStateCard(stringResource(R.string.alerts_empty_activity_title),
                stringResource(R.string.alerts_empty_activity_body), Icons.Outlined.NotificationsNone)
            else EmptyStateCard(stringResource(R.string.alerts_empty_title), stringResource(R.string.alerts_empty_body), Icons.Outlined.CheckCircle)
        }
        unread.forEach { event -> key(event.id) { EventCard(event, viewModel::markRead) } }
        if (read.isNotEmpty()) {
            Text(stringResource(R.string.alerts_read), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.alerts_read_note), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            read.forEach { event -> key(event.id) { EventCard(event, viewModel::markRead) } }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = viewModel::markAllRead, enabled = unread.isNotEmpty()) { Text(stringResource(R.string.alerts_mark_all)) }
            TextButton(onClick = { clearRequested = true }, enabled = state.alerts.isNotEmpty()) { Text(stringResource(R.string.alerts_clear)) }
        }
    }
    if (clearRequested) AlertDialog(onDismissRequest = { clearRequested = false }, title = { Text(stringResource(R.string.alerts_clear_title)) },
        text = { Text(stringResource(R.string.alerts_clear_body)) },
        confirmButton = { TextButton(onClick = { viewModel.clearAll(); clearRequested = false }) { Text(stringResource(R.string.alerts_clear_confirm)) } },
        dismissButton = { TextButton(onClick = { clearRequested = false }) { Text(stringResource(R.string.cancel)) } })
}
