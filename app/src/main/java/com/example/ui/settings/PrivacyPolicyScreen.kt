package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import com.example.ui.system.immersiveSafeAreaPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R

@Composable
fun PrivacyPolicyScreen(
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .immersiveSafeAreaPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("privacy_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
            Text(
                text = stringResource(R.string.privacy_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PrivacySectionCard(
                heading = "1. Everything Stays on Your Device",
                body = "RetroGrade is designed as an offline-first instant photography camera. Every photograph you capture, develop, edit, caption, or save is processed exclusively on your Android device. RetroGrade never uploads your photos to any server or cloud; internet access is used strictly on demand when you tap Check for Updates in Settings."
            )
            PrivacySectionCard(
                heading = "2. Zero Accounts, Tracking, or Ads",
                body = "RetroGrade requires no account registration, email, or login. The app contains no analytics SDKs, no advertising networks, no telemetry, no paywalls, and no third-party payment systems."
            )
            PrivacySectionCard(
                heading = "3. Minimal Permissions Used",
                body = "• Camera: Requested only when you capture photos through the viewfinder.\n• Vibration: Used for optional tactile shutter, ejection, and shake-to-develop feedback.\n• Android Photo Picker & MediaStore: Used without broad storage permissions so you can safely import photos or export finished prints to Pictures/RetroGrade.\n• On-Demand Network & Package Install: Used exclusively when you choose to check for and install verified GitHub releases."
            )
            PrivacySectionCard(
                heading = "4. Full Control Over Your Photos",
                body = "Your prints and original captures are stored in RetroGrade's private local storage on your phone. Deleting a photo in RetroGrade immediately and permanently removes both the database record and the image files from your device."
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PrivacySectionCard(
    heading: String,
    body: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
