// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable fun Shield(modifier: Modifier = Modifier, compact: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "Shield animation")
    val orbit by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "Orbit")
    val glow by transition.animateFloat(0.40f, 0.75f, infiniteRepeatable(tween(2400), RepeatMode.Reverse), label = "Glow")
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.semantics { contentDescription = "TextWipe shield" }) {
        val s = size.minDimension
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.13f * glow), Color.Transparent), c, s * 0.5f), s * 0.5f, c)
        if (!compact) {
            drawCircle(accent.copy(alpha = 0.10f), s * 0.45f, c, style = Stroke(1.dp.toPx()))
            drawCircle(accent.copy(alpha = 0.09f), s * 0.36f, c, style = Stroke(1.dp.toPx()))
            rotate(orbit, c) {
                drawArc(accent.copy(alpha = 0.6f), 235f, 55f, false, Offset(c.x - s * 0.45f, c.y - s * 0.45f), Size(s * 0.9f, s * 0.9f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(accent, 3.dp.toPx(), Offset(c.x, c.y - s * 0.45f))
            }
            for (i in 0..23) {
                val a = i * PI / 12
                val r = s * 0.395f
                val start = Offset(c.x + cos(a).toFloat() * r, c.y + sin(a).toFloat() * r)
                val end = Offset(c.x + cos(a).toFloat() * (r + s * 0.012f), c.y + sin(a).toFloat() * (r + s * 0.012f))
                drawLine(accent.copy(alpha = 0.22f), start, end, 1.dp.toPx())
            }
        }
        val path = Path().apply {
            moveTo(c.x, c.y - s * 0.29f)
            lineTo(c.x + s * 0.23f, c.y - s * 0.20f)
            lineTo(c.x + s * 0.23f, c.y + s * 0.015f)
            cubicTo(c.x + s * 0.23f, c.y + s * 0.16f, c.x + s * 0.11f, c.y + s * 0.26f, c.x, c.y + s * 0.31f)
            cubicTo(c.x - s * 0.11f, c.y + s * 0.26f, c.x - s * 0.23f, c.y + s * 0.16f, c.x - s * 0.23f, c.y + s * 0.015f)
            lineTo(c.x - s * 0.23f, c.y - s * 0.20f)
            close()
        }
        drawPath(path, Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.02f))))
        drawPath(path, accent.copy(alpha = 0.85f), style = Stroke(1.8.dp.toPx()))
        val tick = Path().apply {
            moveTo(c.x - s * 0.095f, c.y + s * 0.005f)
            lineTo(c.x - s * 0.025f, c.y + s * 0.075f)
            lineTo(c.x + s * 0.105f, c.y - s * 0.065f)
        }
        drawPath(tick, accent, style = Stroke(s * 0.024f, cap = StrokeCap.Round))
    }
}

@Composable fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(24.dp), color = colors.surface.copy(alpha = 0.93f),
        border = BorderStroke(1.dp, Brush.linearGradient(listOf(colors.outline.copy(alpha = 0.6f), colors.outlineVariant.copy(alpha = 0.4f))))) {
        Column(Modifier.background(Brush.linearGradient(listOf(colors.onSurface.copy(alpha = 0.025f), Color.Transparent))).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable fun Eyebrow(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
}

@Composable fun StatusPill(text: String, good: Boolean = false) {
    val color = if (good) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    Row(Modifier.background(color.copy(alpha = 0.10f), CircleShape).border(1.dp, color.copy(alpha = 0.25f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(5.dp).background(color, CircleShape))
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, softWrap = false)
    }
}

@Composable fun IconBadge(icon: ImageVector, color: Color = MaterialTheme.colorScheme.primary) {
    Box(Modifier.size(42.dp).background(color.copy(alpha = 0.10f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = color)
    }
}

@Composable fun ActionRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The whole row is the switch, so a screen reader speaks the title with it and any part can be tapped. */
@Composable fun ToggleRow(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(checked, null, enabled = enabled)
    }
}

@Composable fun CheckLine(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.secondary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(16.dp)) { Text(text) }
}

@Composable fun TextWipeNavigationBar(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("Overview", "Commands", "History", "Access", "Settings")
    val icons = listOf(Icons.Rounded.Shield, Icons.Rounded.Terminal, Icons.Rounded.History, Icons.Rounded.VerifiedUser, Icons.Rounded.Settings)
    // Five labels share the width, so large text grows only as far as each still fits on one line.
    val density = LocalDensity.current
    val roomy = (LocalWindowInfo.current.containerSize.width / density.density / 320f).coerceIn(1f, 1.3f)
    val labelDensity = Density(density.density, density.fontScale.coerceAtMost(roomy))
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp, windowInsets = WindowInsets.navigationBars) {
        labels.forEachIndexed { index, label -> NavigationBarItem(selected = selected == index, onClick = { onSelect(index) }, icon = { Icon(icons[index], null) }, label = { CompositionLocalProvider(LocalDensity provides labelDensity) { Text(label, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible) } }, alwaysShowLabel = true,
            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer, selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary)) }
    }
}
