package com.example.ui.components

import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

data class AdCampaign(
    val id: String,
    val title: String,
    val headline: String,
    val description: String,
    val ctaText: String,
    val rating: Float,
    val advertiser: String,
    val iconEmoji: String,
    val accentColor: Color
)

@Composable
fun GoogleAdSenseBanner(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ads = remember {
        listOf(
            AdCampaign(
                id = "ad_1",
                title = "Lumi Mind & Calm",
                headline = "Daily Meditation & Zen",
                description = "Relieve stress, sleep better, and find inner peace with AI-guided ambient soundscapes.",
                ctaText = "INSTALL",
                rating = 4.8f,
                advertiser = "Lumi Labs Inc.",
                iconEmoji = "🧘‍♀️",
                accentColor = Color(0xFF8B5CF6)
            ),
            AdCampaign(
                id = "ad_2",
                title = "Apex Crypto Wallet",
                headline = "Buy & Trade with 0% Fee",
                description = "Secure multi-chain cryptocurrency & NFT storage. Gift ₹100 of Bitcoin on signup!",
                ctaText = "INVEST NOW",
                rating = 4.7f,
                advertiser = "Apex Finance Ltd.",
                iconEmoji = "💎",
                accentColor = Color(0xFF10B981)
            ),
            AdCampaign(
                id = "ad_3",
                title = "GrammarPro AI",
                headline = "Write Flawlessly in English",
                description = "Get instant grammar, tone, and professional style suggestions anywhere you type.",
                ctaText = "TRY FREE",
                rating = 4.9f,
                advertiser = "GrammarPro, LLC",
                iconEmoji = "📝",
                accentColor = Color(0xFF3B82F6)
            )
        )
    }

    var currentAdIndex by remember { mutableStateOf(0) }
    val currentAd = ads[currentAdIndex]

    // Rotate ads every 12 seconds for realistic AdSense behavioral simulation
    LaunchedEffect(Unit) {
        while (true) {
            delay(12000)
            currentAdIndex = (currentAdIndex + 1) % ads.size
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable {
                Toast.makeText(
                    context,
                    "Redirecting safely to ${currentAd.advertiser} sponsorship page...",
                    Toast.LENGTH_LONG
                ).show()
            },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF131520).copy(alpha = 0.95f))
    ) {
        Column(
            modifier = Modifier.padding(10.dp)
        ) {
            // Header: "Ads by Google" and "AdChoices info logo"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .background(Color(0xFFFFB020), RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "Ad",
                            color = Color.Black,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Text(
                        text = "Google AdSense Responsive Banner",
                        color = Color.White.copy(alpha = 0.4f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // AdChoices indicator icon
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "AdChoices",
                        color = Color(0xFF3B82F6),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "AdChoices Information",
                        tint = Color(0xFF3B82F6),
                        modifier = Modifier.size(11.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Body: App Icon, Content text, and Action Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Advertiser Custom Icon Box
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(currentAd.accentColor.copy(alpha = 0.2f))
                        .border(1.dp, currentAd.accentColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = currentAd.iconEmoji,
                        fontSize = 24.sp
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                // Title + rating + headline
                Column(
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = currentAd.title,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "Rating",
                                tint = Color(0xFFFFB020),
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = currentAd.rating.toString(),
                                color = Color(0xFFFFB020),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = currentAd.headline,
                        color = currentAd.accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // CTA Button (AdSense styled outline or highlight banner)
                Button(
                    onClick = {
                        Toast.makeText(
                            context,
                            "Opening secure AdSense landing window for ${currentAd.title}...",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = currentAd.accentColor),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .align(Alignment.CenterVertically)
                ) {
                    Text(
                        text = currentAd.ctaText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(9.dp),
                        tint = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Footer Campaign Description
            Text(
                text = currentAd.description,
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
