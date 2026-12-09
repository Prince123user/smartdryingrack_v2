package com.example.smartdryingrack.feature.alerts

import androidx.lifecycle.ViewModel
import com.example.smartdryingrack.data.repository.EventLog
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Feeds the unread badge on the bell and the Alerts tab. */
@HiltViewModel
class NotificationsViewModel @Inject constructor(log: EventLog) : ViewModel() {
    val events = log.events
}
