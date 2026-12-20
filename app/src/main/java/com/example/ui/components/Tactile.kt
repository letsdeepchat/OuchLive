package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Danger
import com.example.ui.theme.Violet300
import com.example.ui.theme.Violet400
import com.example.ui.theme.VioletGradient

/** Wraps [action] so taps closer together than [windowMs] run it once. See [com.example.domain.TapThrottle]. */
@Composable
fun rememberThrottled(windowMs: Long = 700, action: () -> Unit): () -> Unit {
    val latest = androidx.compose.runtime.rememberUpdatedState(action)
    val throttle = remember(windowMs) { com.example.domain.TapThrottle(windowMs) { android.os.SystemClock.elapsedRealtime() } }
    return remember(throttle) { { if (throttle.tryAcquire()) latest.value() } }
}

/** Press scale used everywhere: everything you tap shrinks a little while your finger is on it. */
const val PRESSED_SCALE = 0.96f

/**
 * Makes anything tappable with OuchLive's press feedback: it scales to 96% while pressed,
 * shows a ripple, and (through [pressed]) lets the caller brighten its border or glow.
 */
@Composable
fun Modifier.tactile(
    onClick: () -> Unit,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp),
    role: Role = Role.Button,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() }
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) PRESSED_SCALE else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "press-scale"
    )
    return this
        .scale(scale)
        .clip(shape)
        .clickable(
            interactionSource = interaction,
            indication = ripple(color = MaterialTheme.colorScheme.primary),
            enabled = enabled,
            role = role,
            onClick = onClick
        )
}

enum class OuchButtonStyle { PRIMARY, SECONDARY, DANGER, GHOST }

/** OuchLive's button: violet gradient (primary), outlined (secondary), red (danger) or text-only (ghost). */
@Composable
fun OuchButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: OuchButtonStyle = OuchButtonStyle.PRIMARY,
    shape: Shape = RoundedCornerShape(16.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scheme = MaterialTheme.colorScheme
    val background: Brush = when (style) {
        OuchButtonStyle.PRIMARY -> VioletGradient
        OuchButtonStyle.DANGER -> SolidColor(Danger)
        OuchButtonStyle.SECONDARY -> SolidColor(if (pressed) scheme.primary.copy(alpha = 0.12f) else scheme.surface)
        OuchButtonStyle.GHOST -> SolidColor(if (pressed) scheme.primary.copy(alpha = 0.10f) else Color.Transparent)
    }
    val contentColor = when (style) {
        OuchButtonStyle.PRIMARY, OuchButtonStyle.DANGER -> Color.White
        OuchButtonStyle.SECONDARY, OuchButtonStyle.GHOST -> scheme.primary
    }
    val borderWidth by animateDpAsState(if (pressed) 2.dp else 1.dp, label = "button-border")
    val borderColor = when (style) {
        OuchButtonStyle.SECONDARY -> if (pressed) scheme.primary else scheme.primary.copy(alpha = 0.55f)
        OuchButtonStyle.PRIMARY -> if (pressed) Violet300 else Color.Transparent
        else -> Color.Transparent
    }
    val glow by animateDpAsState(if (pressed && style == OuchButtonStyle.PRIMARY) 14.dp else if (style == OuchButtonStyle.PRIMARY) 6.dp else 0.dp, label = "button-glow")
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .shadow(glow, shape, ambientColor = scheme.primary, spotColor = scheme.primary)
            .tactile(onClick, enabled, shape, interaction = interaction)
            .background(background, shape)
            .border(BorderStroke(borderWidth, borderColor), shape)
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

/**
 * A choice that is unmistakably on or off.
 * Off: muted border, faint fill, secondary text.
 * On:  violet gradient fill, bright border, glow, white text and a check mark.
 *
 * Geometry never depends on [selected] (or on light/dark mode): the border width, font weight and
 * the check mark's slot are the same in both states, so toggling only changes colours. Before this,
 * the selected chip got a bolder label plus an 18 dp check icon, which made its text wrap and its
 * height differ from its neighbour's (e.g. Profile's Light/Dark chips swapped sizes with the theme).
 */
@Composable
fun SelectChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    sublabel: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    shape: Shape = RoundedCornerShape(14.dp),
    showCheck: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scheme = MaterialTheme.colorScheme
    val borderColor by animateColorAsState(
        when {
            selected -> Violet300
            pressed -> scheme.primary
            else -> scheme.outline.copy(alpha = 0.7f)
        },
        label = "chip-border"
    )
    val glow by animateDpAsState(if (selected) 10.dp else 0.dp, label = "chip-glow")
    val textColor = if (selected) Color.White else scheme.onSurfaceVariant
    val background: Brush = if (selected) VioletGradient else SolidColor(scheme.onSurface.copy(alpha = if (pressed) 0.08f else 0.04f))
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .shadow(glow, shape, ambientColor = Violet400, spotColor = Violet400)
            .tactile(onClick, enabled, shape, role = Role.Checkbox, interaction = interaction)
            .semantics { stateDescription = if (selected) "Selected" else "Not selected" }
            .background(background, shape)
            .border(CHIP_BORDER, borderColor, shape)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            leading?.let {
                CompositionLocalProvider(LocalContentColor provides textColor) { it() }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    color = textColor,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Start
                )
                sublabel?.let {
                    Text(it, color = textColor.copy(alpha = if (selected) 0.9f else 0.8f), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (showCheck) {
                // Always laid out; only shown when selected, so the label wraps the same either way.
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp).alpha(if (selected) 1f else 0f)
                )
            }
        }
    }
}

/** One stroke width for chips and cards in every state, so selection and theme never move anything. */
val CHIP_BORDER = 1.5.dp

/** A round icon button with press feedback and an optional "on" state (used on the call screen). */
@Composable
fun RoundAction(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    danger: Boolean = false,
    size: Dp = 60.dp,
    enabled: Boolean = true,
    icon: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg: Brush = when {
        danger -> SolidColor(Danger)
        active -> SolidColor(Color.White)
        else -> SolidColor(Color.White.copy(alpha = if (pressed) 0.28f else 0.16f))
    }
    val tint = when {
        danger -> Color.White
        active -> Color(0xFF16141F)
        else -> Color.White
    }
    Box(
        modifier
            .size(size)
            .semantics { this.contentDescription = contentDescription }
            .alpha(if (enabled) 1f else 0.4f)
            .tactile(onClick, enabled, CircleShape, interaction = interaction)
            .background(bg, CircleShape)
            .border(if (pressed) 2.dp else 0.dp, if (pressed) Violet300 else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) { icon() }
    }
}
