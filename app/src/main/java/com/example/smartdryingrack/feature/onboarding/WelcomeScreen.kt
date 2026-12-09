package com.example.smartdryingrack.feature.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.smartdryingrack.R
import com.example.smartdryingrack.core.designsystem.*

/** First screen on a new install: what the rack does, and the two ways to continue. */
@Composable
fun WelcomeScreen(onGetStarted: () -> Unit, onHaveDevice: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        CircuitBackground()
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            ReferenceArtwork(R.drawable.reference_intro, 60, 370, Modifier.fillMaxWidth().height(130.dp))
            Text(stringResource(R.string.welcome_title), color = AppColors.TextPrimary, fontSize = 30.sp, lineHeight = 32.sp,
                fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.welcome_tagline), color = AppColors.Primary, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.welcome_body),
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 10.dp))
            ReferenceArtwork(R.drawable.reference_intro, 720, 1450, Modifier.fillMaxWidth().weight(1f),
                stringResource(R.string.welcome_artwork))
            PageDots(0, 3)
            Spacer(Modifier.height(18.dp))
            NeonAction(stringResource(R.string.welcome_get_started), Icons.AutoMirrored.Outlined.ArrowForward, onGetStarted,
                modifier = Modifier.fillMaxWidth())
            TextButton(onClick = onHaveDevice, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.welcome_have_device))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
