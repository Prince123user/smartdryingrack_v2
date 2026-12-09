package com.example.smartdryingrack.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.ui.res.stringResource
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.*

@Composable
internal fun PageDots(active: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) { index ->
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (index == active) AppColors.Primary else AppColors.Border))
        }
    }
}

@Composable
fun OnboardingScreen(onFinish: () -> Unit, onConnect: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    // Back on the second page returns to the first, not out of the introduction.
    BackHandler(enabled = page == 1) { page = 0 }
    Box(Modifier.fillMaxSize()) {
        CircuitBackground()
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(42.dp))
            Text(stringResource(if (page == 0) R.string.intro_monitoring_title else R.string.intro_rain_title), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            Text(stringResource(if (page == 0) R.string.intro_monitoring_body else R.string.intro_rain_body),
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp))
            if (page == 0) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TutorialSensor("30°C", stringResource(R.string.sensor_temperature), Icons.Outlined.Thermostat, AppColors.Temperature, Modifier.weight(1f))
                    TutorialSensor("65%", stringResource(R.string.sensor_humidity), Icons.Outlined.WaterDrop, AppColors.Humidity, Modifier.weight(1f))
                    TutorialSensor(stringResource(R.string.sensor_no_rain), stringResource(R.string.sensor_rain_status), Icons.Outlined.Cloud, AppColors.Humidity, Modifier.weight(1f))
                }
                Text(stringResource(R.string.intro_readings_note), style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
            }
            ReferenceRack(Modifier.fillMaxWidth().weight(1f).padding(vertical = 16.dp), rain = page == 1)
            PageDots(page + 1, 3)
            Spacer(Modifier.height(16.dp))
            NeonAction(stringResource(if (page == 0) R.string.next else R.string.continue_label), Icons.AutoMirrored.Outlined.ArrowForward,
                { if (page == 0) page = 1 else onConnect() }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.intro_skip)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TutorialSensor(value: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                           color: Color, modifier: Modifier) {
    GlassCard(modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = color, modifier = Modifier.size(30.dp))
            Text(value, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
        }
    }
}
