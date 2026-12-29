package com.terir66.bypasskit.ui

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class PowerButtonState { Off, Busy, On, NoPermission }

@Composable
fun BkCard(
    modifier: Modifier = Modifier,
    padding: Int = 16,
    content: @Composable () -> Unit,
) {
    val c = BkTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = c.card,
        border = BorderStroke(1.dp, c.cardBorder),
        shadowElevation = 1.dp,
    ) {
        Box(Modifier.padding(padding.dp)) { content() }
    }
}

@Composable
fun BkPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    height: Int = 42,
) {
    val c = BkTheme.colors
    val bg = when {
        primary && enabled -> c.accent
        primary -> c.accent.copy(alpha = 0.35f)
        enabled -> c.card
        else -> c.btnDisabledBg
    }
    val fg = when {
        primary -> Color.White
        enabled -> c.text
        else -> c.text3
    }
    val border = when {
        primary -> null
        enabled -> BorderStroke(1.dp, c.cardBorder)
        else -> BorderStroke(1.dp, c.btnDisabledBorder)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height.dp),
        shape = RoundedCornerShape(height.dp / 2),
        color = bg,
        contentColor = fg,
        border = border,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun BkSelectorRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = BkTheme.colors
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((value, label) in options) {
            val sel = value == selected
            Surface(
                onClick = { onSelect(value) },
                enabled = enabled,
                shape = RoundedCornerShape(18.dp),
                color = if (sel) c.accent else if (enabled) c.card else c.btnDisabledBg,
                contentColor = if (sel) Color.White else if (enabled) c.text else c.text3,
                border = if (sel) null else BorderStroke(1.dp, if (enabled) c.cardBorder else c.btnDisabledBorder),
            ) {
                Text(
                    label, fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun BkSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = BkTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.text2, fontSize = 11.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked, onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = c.accent, checkedBorderColor = c.accent,
                uncheckedThumbColor = Color.White, uncheckedTrackColor = c.toggleOff, uncheckedBorderColor = c.toggleOff,
            ),
        )
    }
}

@Composable
fun BkSectionLabel(text: String) {
    val c = BkTheme.colors
    Text(
        text, color = c.text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
fun BkDivider() {
    val c = BkTheme.colors
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(c.divider))
}

@Composable
fun StatusBadge(text: String, dot: Color) {
    val c = BkTheme.colors
    Surface(shape = RoundedCornerShape(17.dp), color = c.card, border = BorderStroke(1.dp, c.cardBorder)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(7.dp))
            Text(text, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun PowerButton(
    state: PowerButtonState,
    progress: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = BkTheme.colors
    val transition = rememberInfiniteTransition(label = "power")
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "phase",
    )
    val caption = when (state) {
        PowerButtonState.Busy -> "ОТМЕНА"
        PowerButtonState.On -> "ВЫКЛЮЧИТЬ"
        PowerButtonState.Off -> "ВКЛЮЧИТЬ"
        PowerButtonState.NoPermission -> "ВКЛЮЧИТЬ"
    }
    val captionColor = when (state) {
        PowerButtonState.Busy, PowerButtonState.On -> Color.White
        else -> c.text3
    }
    Box(modifier = modifier.size(212.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(212.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outer = size.minDimension / 2f - 2.dp.toPx()
            val ringW = 11.dp.toPx()
            val faceR = outer - ringW - 7.dp.toPx()
            val busyOrOn = state == PowerButtonState.Busy || state == PowerButtonState.On
            // кольцо
            drawCircle(color = if (busyOrOn) c.accentSoft else c.cardBorder, radius = outer, center = Offset(cx, cy))
            // дуга прогресса/вращения
            if (state == PowerButtonState.Busy) {
                val sw = if (progress > 0) -360f * progress / 100f else -95f
                val start = if (progress > 0) 90f else 90f - phase * 360f
                drawArc(
                    color = c.accent, startAngle = start, sweepAngle = sw, useCenter = false,
                    topLeft = Offset(cx - outer, cy - outer), size = Size(outer * 2, outer * 2),
                    style = Stroke(width = ringW, cap = StrokeCap.Round),
                )
            }
            if (state == PowerButtonState.On || state == PowerButtonState.Busy) {
                drawCircle(brush = Brush.verticalGradient(listOf(c.gradA, c.gradB), startY = cy - faceR, endY = cy + faceR), radius = faceR, center = Offset(cx, cy))
                drawCircle(color = Color.White.copy(alpha = 0.9f), radius = faceR - 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
                drawArc(color = Color.White.copy(alpha = 0.35f), startAngle = 35f, sweepAngle = 110f, useCenter = false,
                    topLeft = Offset(cx - faceR + 6.dp.toPx(), cy - faceR + 6.dp.toPx()),
                    size = Size((faceR - 6.dp.toPx()) * 2, (faceR - 6.dp.toPx()) * 2), style = Stroke(width = 2.dp.toPx()))
            } else {
                drawCircle(color = c.card, radius = faceR, center = Offset(cx, cy))
                drawCircle(color = c.cardBorder, radius = faceR, center = Offset(cx, cy), style = Stroke(width = 1.5.dp.toPx()))
                drawCircle(color = c.divider, radius = faceR - 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(width = 1.2.dp.toPx()))
            }
            // глиф питания
            val glyphColor = if (busyOrOn) Color.White else c.text3
            val gr = 19.dp.toPx()
            val gy = cy - 14.dp.toPx()
            drawArc(color = glyphColor, startAngle = 120f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(cx - gr, gy - gr), size = Size(gr * 2, gr * 2), style = Stroke(width = 4.6.dp.toPx(), cap = StrokeCap.Round))
            drawLine(color = glyphColor, start = Offset(cx, gy - gr - 2.dp.toPx()), end = Offset(cx, gy - gr * 0.1f), strokeWidth = 4.6.dp.toPx(), cap = StrokeCap.Round)
        }
        Text(
            caption, color = captionColor, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
            modifier = Modifier.align(Alignment.Center).offset(y = 40.dp),
        )
    }
}

@Composable
fun BackHeader(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    val c = BkTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад", tint = c.text)
        }
        Text(title, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) action()
    }
}

@Composable
fun RadioDot(selected: Boolean, color: Color, modifier: Modifier = Modifier) {
    val c = BkTheme.colors
    Canvas(modifier.size(18.dp)) {
        val r = size.minDimension / 2f - 1.dp.toPx()
        drawCircle(color = if (selected) color else c.grayDot.copy(alpha = 0.8f), radius = r, center = center, style = Stroke(width = 2.dp.toPx()))
        if (selected) drawCircle(color = color, radius = r * 0.52f, center = center)
    }
}

@Composable
fun CheckMark(on: Boolean) {
    if (on) {
        val c = BkTheme.colors
        Icon(Icons.Filled.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun CenteredHint(text: String, modifier: Modifier = Modifier) {
    val c = BkTheme.colors
    Text(text, color = c.text2, fontSize = 12.sp, textAlign = TextAlign.Center, lineHeight = 17.sp, modifier = modifier.fillMaxWidth())
}
