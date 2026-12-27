package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BotanicalSage
import com.example.ui.theme.DustyBlue
import com.example.ui.theme.MustardGold
import com.example.ui.theme.PlayfairDisplayFamily
import com.example.ui.theme.TerracottaCoral

/**
 * Signature muted retro pastel stripe inspired by classic instant cameras.
 */
@Composable
fun SnaporaRainbowStripe(
    modifier: Modifier = Modifier,
    stripeWidth: Dp = 6.dp,
    stripeHeight: Dp = 18.dp,
    horizontal: Boolean = false
) {
    val colors = listOf(TerracottaCoral, MustardGold, BotanicalSage, DustyBlue)
    if (horizontal) {
        Row(
            modifier = modifier.clip(RoundedCornerShape(4.dp)),
            horizontalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            colors.forEach { c ->
                Box(
                    modifier = Modifier
                        .width(stripeHeight)
                        .height(stripeWidth)
                        .background(c)
                )
            }
        }
    } else {
        Row(
            modifier = modifier.clip(RoundedCornerShape(3.dp)),
            horizontalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            colors.forEach { c ->
                Box(
                    modifier = Modifier
                        .width(stripeWidth)
                        .height(stripeHeight)
                        .background(c)
                )
            }
        }
    }
}

@Composable
fun SnaporaWordmark(
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onBackground,
    fontSizeSp: Float = 22f
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SnaporaRainbowStripe(stripeWidth = 4.dp, stripeHeight = 16.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "RetroGrade",
            fontFamily = PlayfairDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = fontSizeSp.sp,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            softWrap = false,
            color = textColor
        )
    }
}

@Composable
fun VintageLedIndicator(
    active: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = TerracottaCoral
) {
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (active) activeColor else Color.White.copy(alpha = 0.25f))
    )
}
