package com.example.smartdryingrack.feature.settings

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.domain.model.RackState
import kotlin.math.roundToInt

@Composable
fun AutomationSettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel(),
                             controls: com.example.smartdryingrack.feature.control.ControlViewModel = hiltViewModel()) {
    val controlState by controls.uiState.collectAsStateWithLifecycle()
    var advanced by remember { mutableStateOf(false) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var sensitivity by remember(settings.rainSensitivity) { mutableStateOf(settings.rainSensitivity) }
    var threshold by remember(settings.dryThresholdPercent) { mutableStateOf(settings.dryThresholdPercent.toFloat()) }
    ScreenColumn {
        SettingsHeading(stringResource(R.string.automation_settings_automation), onBack)
        ModeSelector(controlState.mode, controls::setMode, Modifier.fillMaxWidth())
        ReferenceRack(Modifier.fillMaxWidth().height(250.dp), rain = true)
        NeonToggleRow(stringResource(R.string.intro_rain_title), stringResource(R.string.automation_settings_automatically_retracts_the_rack_when),
            androidx.compose.material.icons.Icons.Outlined.Umbrella, checked = true, enabled = false)
        GlassCard(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.automation_settings_rain_sensor_calibration), style = MaterialTheme.typography.titleMedium)
            Text(controlState.rainRaw?.let { stringResource(R.string.automation_raw_reading, it) } ?: stringResource(R.string.automation_settings_raw_reading_requires_updated_esp32),
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            Text(stringResource(R.string.automation_settings_record_dry_and_wet_readings),
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        WeatherForecastCard(viewModel)
        TextButton(onClick = { advanced = !advanced }, modifier = Modifier.fillMaxWidth()) {
            Text(if (advanced) stringResource(R.string.automation_settings_hide_advanced_settings) else stringResource(R.string.automation_settings_advanced_settings))
        }
        if (advanced) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.automation_settings_forecast_rain_sensitivity), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.automation_settings_applies_only_to_a_configured),
                    style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                Slider(value = sensitivity, onValueChange = { sensitivity = it },
                    onValueChangeFinished = { viewModel.update { it.copy(rainSensitivity = sensitivity) } })
            }
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.automation_dry_target, threshold.roundToInt()), style = MaterialTheme.typography.titleMedium)
                Slider(value = threshold, onValueChange = { threshold = it }, valueRange = 50f..100f,
                    onValueChangeFinished = { viewModel.update { it.copy(dryThresholdPercent = threshold.roundToInt()) } })
                Text(stringResource(R.string.automation_settings_requires_a_calibrated_dryness_sensor), color = AppColors.TextSecondary)
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.automation_settings_choose_auto_or_manual_and),
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
    }
}

@Composable
private fun WeatherForecastCard(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val forecast by viewModel.forecast.collectAsStateWithLifecycle()
    val problem by viewModel.forecastProblem.collectAsStateWithLifecycle()
    val search by viewModel.locationSearch.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    val location = settings.weatherLocation
    NeonToggleRow(stringResource(R.string.automation_settings_rain_forecast), location?.let { stringResource(R.string.automation_forecast_for, it.name) } ?: stringResource(R.string.automation_settings_choose_a_place_to_use),
        androidx.compose.material.icons.Icons.Outlined.Cloud, checked = settings.useWeather && location != null,
        enabled = location != null, onChange = { enabled -> viewModel.update { it.copy(useWeather = enabled) } })
    GlassCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.automation_settings_forecast_location), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.automation_settings_in_auto_mode_a_likely),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        val submit = { focus.clearFocus(); viewModel.searchLocation(query) }
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text(stringResource(R.string.automation_settings_city_or_town)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            trailingIcon = {
                if (search.searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else IconButton(onClick = submit, enabled = query.isNotBlank()) {
                    Icon(androidx.compose.material.icons.Icons.Outlined.Search, contentDescription = stringResource(R.string.automation_settings_search_place))
                }
            })
        search.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.Warning) }
        search.results.forEach { place ->
            TextButton(onClick = { query = ""; viewModel.chooseLocation(place) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(place.name, modifier = Modifier.fillMaxWidth())
            }
        }
        if (settings.useWeather && location != null) {
            Spacer(Modifier.height(8.dp))
            val current = forecast
            Text(when {
                current != null -> stringResource(R.string.automation_current_forecast, current.condition, current.temperature.roundToInt(), current.rainProbability)
                else -> problem ?: stringResource(R.string.automation_settings_loading_forecast)
            }, style = MaterialTheme.typography.bodyMedium,
                color = if (current == null && problem != null) AppColors.Warning else AppColors.TextPrimary)
        }
    }
}
