package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.MubasheerBlue
import com.example.ui.theme.MubasheerCyan
import com.example.ui.theme.SplashDeepNavy
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MubasheerSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alphaAnim = remember { Animatable(0f) }
    val scaleAnim = remember { Animatable(0.86f) }

    LaunchedEffect(Unit) {
        launch {
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            )
        }
        launch {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
            )
        }
        delay(680L)
        onFinished()
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.mubasheer_browser_logo_1798561662504)
    } else {
        null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SplashDeepNavy),
        contentAlignment = Alignment.Center,
    ) {
        // Subtle blue + cyan radial aura behind logo
        Box(
            modifier = Modifier
                .size(280.dp)
                .alpha(alphaAnim.value * 0.55f)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MubasheerCyan.copy(alpha = 0.28f),
                            MubasheerBlue.copy(alpha = 0.16f),
                            SplashDeepNavy.copy(alpha = 0f),
                        ),
                    ),
                ),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .alpha(alphaAnim.value)
                .scale(scaleAnim.value),
        ) {
            AsyncImage(
                model = R.drawable.mubasheer_browser_logo_1798561662504,
                contentDescription = stringResource(R.string.cd_brand_logo),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(128.dp)
                    .clip(CircleShape),
            )
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = stringResource(R.string.brand_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.6.sp,
                ),
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.brand_tagline),
                style = MaterialTheme.typography.bodySmall.copy(letterSpacing = 0.4.sp),
                color = TextSecondary,
            )
        }
    }
}
