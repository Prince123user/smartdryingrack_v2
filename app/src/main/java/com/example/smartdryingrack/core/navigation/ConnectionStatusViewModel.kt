package com.example.smartdryingrack.core.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.smartdryingrack.data.hardware.HybridRackController
import com.example.smartdryingrack.data.hardware.RackLink
import com.example.smartdryingrack.domain.model.ConnectionState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** What the top-bar connection chip shows. */
enum class ConnectionBadge { WIFI, BLUETOOTH, REMOTE, CONNECTING, OFFLINE }

fun connectionBadge(link: RackLink, connection: ConnectionState): ConnectionBadge = when {
    connection == ConnectionState.ONLINE && link == RackLink.WIFI -> ConnectionBadge.WIFI
    connection == ConnectionState.ONLINE && link == RackLink.BLUETOOTH -> ConnectionBadge.BLUETOOTH
    connection == ConnectionState.ONLINE && link == RackLink.REMOTE -> ConnectionBadge.REMOTE
    connection == ConnectionState.CONNECTING -> ConnectionBadge.CONNECTING
    else -> ConnectionBadge.OFFLINE
}

@HiltViewModel
class ConnectionStatusViewModel @Inject constructor(hybrid: HybridRackController) : ViewModel() {
    val badge: StateFlow<ConnectionBadge> = combine(hybrid.activeLink, hybrid.observeConnection(), ::connectionBadge)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectionBadge.OFFLINE)
}
