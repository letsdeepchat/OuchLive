package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onSplashComplete: () -> Unit
) {
    // Elegant scale anim for premium feel
    val logoScale = remember { Animatable(0.4f) }

    LaunchedEffect(Unit) {
        // Smooth scale-in animation
        logoScale.animateTo(
            targetValue = 1.0f,
            animationSpec = tween(durationMillis = 1000)
        )
        // Keep splash displaying for exactly 2.5 seconds total
        delay(1500)
        onSplashComplete()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0F172A), // Slate Dark Blue
                        Color(0xFF1E1B4B), // Indigo Velvet
                        Color(0xFF020617)  // Pure Pitch Dark
                    )
                )
            )
            .testTag("splash_screen_root"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Render our newly created gorgeous custom Vector logo
            Image(
                painter = painterResource(id = R.drawable.ic_ouch_logo),
                contentDescription = "OuchLive Logo",
                modifier = Modifier
                    .size(160.dp)
                    .scale(logoScale.value)
                    .testTag("splash_logo_image")
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Premium brand title pairing Serifs with Bold Accent Colors
            Text(
                text = "OuchLive",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Black,
                fontSize = 32.sp,
                color = Color.White
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Secure Anonymous Peer-to-Peer Voice Calls",
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f)
            )

            Spacer(modifier = Modifier.height(48.dp))

            // Circular progress with secondary neon tint mirroring high-visibility mint-teal
            CircularProgressIndicator(
                color = Color(0xFF00FFA6),
                trackColor = Color.White.copy(alpha = 0.08f),
                strokeWidth = 3.dp,
                modifier = Modifier.size(28.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Establishing Secure Socket Tunnel...",
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.4f)
            )
        }
    }
}
