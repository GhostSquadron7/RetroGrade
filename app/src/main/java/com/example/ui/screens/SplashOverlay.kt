package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.components.SnaporaRainbowStripe
import com.example.ui.theme.EspressoCharcoal
import com.example.ui.theme.PlayfairDisplayFamily
import com.example.ui.theme.SoftBeige
import com.example.ui.theme.WarmCream
import com.example.ui.theme.WarmSlateInk
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AnimatedSplashOverlay(
    visible: Boolean,
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val iconScale = remember { Animatable(0.80f) }
    val textAlpha = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            // Run scale and text reveal concurrently for snappier cold start
            coroutineScope {
                launch {
                    iconScale.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                }
                launch {
                    delay(90)
                    textAlpha.animateTo(1f, animationSpec = tween(240, easing = FastOutSlowInEasing))
                }
            }
            delay(220)
            onFinished()
        }
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(240))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(WarmCream, SoftBeige)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(116.dp)
                        .graphicsLayer {
                            val s = iconScale.value
                            scaleX = s
                            scaleY = s
                        }
                ) {
                    val previewPainter = if (LocalInspectionMode.current) {
                        painterResource(R.drawable.img_icon_snapora_1798303789532)
                    } else null
                    val iconRequest = remember(context) {
                        ImageRequest.Builder(context)
                            .data(R.drawable.img_icon_snapora_1798303789532)
                            .size(320)
                            .allowRgb565(true)
                            .build()
                    }
                    AsyncImage(
                        model = iconRequest,
                        contentDescription = stringResource(R.string.app_name),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(28.dp))
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer { alpha = textAlpha.value }
                ) {
                    Text(
                        text = "RetroGrade",
                        fontFamily = PlayfairDisplayFamily,
                        fontSize = 32.sp,
                        letterSpacing = 2.sp,
                        maxLines = 1,
                        softWrap = false,
                        color = EspressoCharcoal
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SnaporaRainbowStripe(
                        stripeWidth = 4.dp,
                        stripeHeight = 22.dp,
                        horizontal = true
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.app_tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = WarmSlateInk
                    )
                }
            }
        }
    }
}
