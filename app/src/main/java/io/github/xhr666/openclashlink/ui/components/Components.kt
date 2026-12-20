package io.github.xhr666.openclashlink.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.xhr666.openclashlink.ActionFeedback
import io.github.xhr666.openclashlink.data.ModeSwitchTask
import io.github.xhr666.openclashlink.data.SpeedPoint
import io.github.xhr666.openclashlink.ui.theme.LocalSignalPalette
import kotlinx.coroutines.CancellationException

@Composable
fun SignalCard(
    modifier: Modifier = Modifier,
    highlightBorder: Color? = null,
    animateSize: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalSignalPalette.current
    val shape = RoundedCornerShape(18.dp)
    val border = BorderStroke(if (highlightBorder != null) 1.5.dp else 1.dp, highlightBorder ?: p.hairline)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier)
            .then(if (animateSize && !p.reduceMotion) Modifier.animateContentSize(tween(180)) else Modifier),
        shape = shape,
        color = p.card,
        border = border
    ) {
        Column(modifier = Modifier.padding(p.cardPadding), content = content)
    }
}

/**
 * GPU-accelerated, finger-tracking predictive back overlay container (Android 13-16).
 * Tracks edge swipe progress 1:1 on the render thread via graphicsLayer (zero recomposition jank),
 * with spring cancellation and smooth completion slide-out.
 */
@Composable
fun PredictiveBackOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val p = LocalSignalPalette.current
    var shouldCompose by remember { mutableStateOf(visible) }
    val progress = remember { Animatable(if (visible) 0f else 1f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    LaunchedEffect(visible) {
        if (visible) {
            shouldCompose = true
            if (p.reduceMotion) {
                progress.snapTo(0f)
            } else {
                progress.snapTo(1f)
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        } else if (shouldCompose) {
            if (!p.reduceMotion && progress.value < 0.99f) {
                progress.animateTo(1f, tween(170, easing = FastOutSlowInEasing))
            }
            shouldCompose = false
        }
    }

    if (!shouldCompose) return

    PredictiveBackHandler(enabled = visible) { backEvents ->
        try {
            backEvents.collect { event ->
                swipeEdge = event.swipeEdge
                // Follow finger 1:1 with gentle easing
                progress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            // Committed: finish sliding off-screen smoothly then dismiss
            if (!p.reduceMotion) {
                progress.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
            }
            shouldCompose = false
            onDismiss()
        } catch (_: CancellationException) {
            // Cancelled: spring smoothly back to full screen
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx().coerceAtLeast(1f) }

        // Background dimming scrim fades strictly in draw/layer phase (0 recompositions per frame!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val prog = progress.value
                    alpha = (1f - prog).coerceIn(0f, 1f) * 0.36f
                }
                .background(Color.Black)
        )

        // Foreground page tracks finger 1:1 strictly on GPU via graphicsLayer (0 recompositions!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val prog = progress.value
                    val direction = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                    translationX = direction * prog * widthPx * 0.92f
                    val s = 1f - (prog * 0.045f)
                    scaleX = s
                    scaleY = s
                    val corner = (22f * prog).dp.toPx()
                    shape = RoundedCornerShape(corner)
                    clip = prog > 0.005f
                    shadowElevation = if (prog > 0.005f) 18.dp.toPx() else 0f
                }
        ) {
            content()
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val p = LocalSignalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = p.ink)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun StatusPill(
    text: String,
    tone: Color,
    pulsing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = LocalSignalPalette.current
    val alpha = if (pulsing && !p.reduceMotion) {
        val inf = rememberInfiniteTransition(label = "pulse")
        inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "dotAlpha"
        ).value
    } else 1f

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(tone.copy(alpha = if (p.isDark) 0.16f else 0.11f))
            .border(1.dp, tone.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(tone.copy(alpha = alpha))
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = tone,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FeedbackBanner(
    snapshot: ActionFeedback.Snapshot,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalSignalPalette.current
    val visible = snapshot.phase != ActionFeedback.Phase.IDLE && snapshot.message.isNotBlank()
    val targetTone = when (snapshot.phase) {
        ActionFeedback.Phase.RUNNING -> p.accent
        ActionFeedback.Phase.SUCCESS -> p.healthy
        ActionFeedback.Phase.FAILURE -> p.danger
        ActionFeedback.Phase.IDLE -> p.inkMuted
    }
    val tone by animateColorAsState(targetTone, tween(if (p.reduceMotion) 0 else 200), label = "fbTone")

    AnimatedVisibility(
        visible = visible,
        enter = if (p.reduceMotion) fadeIn(tween(0)) else fadeIn(tween(180)) + expandVertically(),
        exit = if (p.reduceMotion) fadeOut(tween(0)) else fadeOut(tween(160)) + shrinkVertically(),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tone.copy(alpha = if (p.isDark) 0.16f else 0.10f))
                .border(1.dp, tone.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
                .clickable(enabled = snapshot.isFinal, onClick = onDismiss)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = snapshot.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = p.ink,
                    modifier = Modifier.weight(1f)
                )
                if (snapshot.isFinal) {
                    Text(
                        text = "收起",
                        style = MaterialTheme.typography.labelMedium,
                        color = tone,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            if (snapshot.isRunning) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = tone,
                    trackColor = tone.copy(alpha = 0.2f)
                )
            }
        }
    }
}

@Composable
fun SpeedSparkline(
    points: List<SpeedPoint>,
    modifier: Modifier = Modifier
) {
    val p = LocalSignalPalette.current
    val downColor = p.healthy
    val upColor = p.accent
    val gridColor = p.hairline.copy(alpha = 0.55f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .semantics { contentDescription = "实时上下行速率趋势图" }
    ) {
        val w = size.width
        val h = size.height
        // Subtle 3 horizontal gridlines
        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        if (points.size < 2) return@Canvas
        val maxVal = (points.maxOf { maxOf(it.downBps, it.upBps) }.coerceAtLeast(1024L)).toFloat() * 1.15f
        val stepX = w / (points.size - 1).coerceAtLeast(1)

        fun drawSeries(selector: (SpeedPoint) -> Long, color: Color, fillAlpha: Float) {
            val line = Path()
            val fill = Path()
            points.forEachIndexed { idx, pt ->
                val x = idx * stepX
                val ratio = (selector(pt).coerceAtLeast(0L) / maxVal).coerceIn(0f, 1f)
                val y = h - 6f - ratio * (h - 14f)
                if (idx == 0) {
                    line.moveTo(x, y)
                    fill.moveTo(x, h)
                    fill.lineTo(x, y)
                } else {
                    val prevX = (idx - 1) * stepX
                    val prevRatio = (selector(points[idx - 1]).coerceAtLeast(0L) / maxVal).coerceIn(0f, 1f)
                    val prevY = h - 6f - prevRatio * (h - 14f)
                    val midX = (prevX + x) / 2f
                    line.cubicTo(midX, prevY, midX, y, x, y)
                    fill.cubicTo(midX, prevY, midX, y, x, y)
                }
            }
            fill.lineTo(w, h)
            fill.close()
            drawPath(
                path = fill,
                brush = Brush.verticalGradient(listOf(color.copy(alpha = fillAlpha), Color.Transparent))
            )
            drawPath(
                path = line,
                color = color,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        drawSeries({ it.downBps }, downColor, 0.24f)
        drawSeries({ it.upBps }, upColor, 0.14f)
    }
}

@Composable
fun GaugeRing(
    fraction: Float,
    label: String,
    valueText: String,
    subText: String = "",
    tone: Color,
    size: Dp = 84.dp
) {
    val p = LocalSignalPalette.current
    val anim by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(if (p.reduceMotion) 0 else 450, easing = FastOutSlowInEasing),
        label = "gauge"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
            Canvas(modifier = Modifier.size(size)) {
                val stroke = 7.dp.toPx()
                val pad = stroke / 2f
                val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
                drawArc(
                    color = p.hairline,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    color = tone,
                    startAngle = 135f,
                    sweepAngle = 270f * anim,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(valueText, style = MaterialTheme.typography.titleMedium, color = p.ink, fontWeight = FontWeight.Bold)
                if (subText.isNotEmpty()) {
                    Text(subText, style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = p.inkMuted)
    }
}

val CompactButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
val TightButtonPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)

@Composable
fun SingleLineLabel(
    text: String,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    style: TextStyle = LocalTextStyle.current
) {
    Text(
        text = text,
        color = color,
        fontWeight = fontWeight,
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun MetricKvRow(label: String, value: String, valueColor: Color? = null) {
    val p = LocalSignalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = p.inkMuted,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value.ifBlank { "—" },
            style = MaterialTheme.typography.labelMedium,
            color = valueColor ?: p.ink,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun SkeletonCard(height: Dp = 110.dp) {
    val p = LocalSignalPalette.current
    val alpha = if (p.reduceMotion) 0.55f else {
        val inf = rememberInfiniteTransition(label = "skel")
        inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.75f,
            animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
            label = "skelAlpha"
        ).value
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .background(p.cardElevated.copy(alpha = alpha))
            .border(1.dp, p.hairline.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
    )
}

/**
 * Strict 2-step confirmation dialog (e.g. Manual LeakGuard Block or Router Reboot).
 * Requires either ticking an explicit risk acknowledgement checkbox or typing a keyword.
 */
@Composable
fun TwoStepConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    checkboxLabel: String? = "我已了解影响，确认执行此操作",
    requiredKeyword: String? = null,
    danger: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val p = LocalSignalPalette.current
    var checked by remember { mutableStateOf(checkboxLabel == null) }
    var typed by remember { mutableStateOf("") }
    val ready = checked && (requiredKeyword == null || typed.trim() == requiredKeyword)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card,
        titleContentColor = p.ink,
        textContentColor = p.inkMuted,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = p.inkMuted)
                if (checkboxLabel != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { checked = !checked }
                            .padding(vertical = 4.dp)
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { checked = it })
                        Spacer(Modifier.width(6.dp))
                        Text(checkboxLabel, style = MaterialTheme.typography.bodySmall, color = p.ink)
                    }
                }
                if (requiredKeyword != null) {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        singleLine = true,
                        label = { Text("请输入 $requiredKeyword 以确认") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, contentPadding = CompactButtonPadding) { SingleLineLabel("取消") }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = ready,
                contentPadding = CompactButtonPadding,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (danger) p.danger else p.accent,
                    contentColor = Color.White
                )
            ) {
                SingleLineLabel(confirmLabel)
            }
        }
    )
}

@Composable
fun ModeSwitchProgressDialog(
    task: ModeSwitchTask,
    onClose: () -> Unit,
    onManualRollback: () -> Unit
) {
    val p = LocalSignalPalette.current
    val progressAnim by animateFloatAsState(
        targetValue = (task.progress / 100f).coerceIn(0.05f, 1f),
        animationSpec = tween(if (p.reduceMotion) 0 else 280),
        label = "modeProg"
    )
    val tone = when (task.state) {
        "succeeded" -> p.healthy
        "rolled_back" -> p.warning
        "failed" -> p.danger
        "rolling_back" -> p.warning
        else -> p.accent
    }
    AlertDialog(
        onDismissRequest = { if (task.isDone) onClose() },
        containerColor = p.card,
        title = {
            Text(
                text = when (task.state) {
                    "succeeded" -> "模式切换已完成"
                    "rolled_back" -> "切换失败 · 已自动回滚"
                    "failed" -> "模式切换失败"
                    "rolling_back" -> "校验未通过 · 正在自动回滚"
                    else -> "正在切换模式 (${task.from} → ${task.to})"
                },
                color = tone,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(task.message.ifBlank { "正在与路由器同步状态…" }, style = MaterialTheme.typography.bodyMedium, color = p.ink)
                LinearProgressIndicator(
                    progress = { progressAnim },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)),
                    color = tone,
                    trackColor = p.hairline
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("阶段: ${task.stage.ifBlank { "准备中" }}", style = MaterialTheme.typography.labelSmall, color = p.inkMuted)
                    Text("${task.progress}%", style = MaterialTheme.typography.labelSmall, color = tone)
                }
                if (task.error.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = p.dangerSoft,
                        border = BorderStroke(1.dp, p.danger.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = "原因：${task.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.danger,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (task.isDone) {
                Button(onClick = onClose, contentPadding = CompactButtonPadding) { SingleLineLabel("完成") }
            }
        },
        dismissButton = {
            if (task.state == "failed") {
                OutlinedButton(onClick = onManualRollback, contentPadding = CompactButtonPadding) { SingleLineLabel("手动回滚") }
            }
        }
    )
}
