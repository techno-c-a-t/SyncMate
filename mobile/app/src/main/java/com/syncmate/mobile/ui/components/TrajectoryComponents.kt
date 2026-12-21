package com.syncmate.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.ParticipantTelemetry
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.model.ToastMessage
import com.syncmate.mobile.model.TrackPoint
import com.syncmate.mobile.ui.theme.Accent
import com.syncmate.mobile.ui.theme.AccentSoft
import com.syncmate.mobile.ui.theme.BgApp
import com.syncmate.mobile.ui.theme.BgSurface
import com.syncmate.mobile.ui.theme.BgSurfaceAlt
import com.syncmate.mobile.ui.theme.BorderColor
import com.syncmate.mobile.ui.theme.Danger
import com.syncmate.mobile.ui.theme.DangerSoft
import com.syncmate.mobile.ui.theme.Info
import com.syncmate.mobile.ui.theme.InfoSoft
import com.syncmate.mobile.ui.theme.SyncMateTheme
import com.syncmate.mobile.ui.theme.TextMuted
import com.syncmate.mobile.ui.theme.TextPrimary
import com.syncmate.mobile.ui.theme.TextSecondary
import com.syncmate.mobile.ui.theme.Warning
import com.syncmate.mobile.ui.theme.WarningSoft
import com.syncmate.mobile.ui.theme.parseHexColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private data class MetricPoint(val x: Float, val y: Float, val breakBefore: Boolean = false)

private data class CubicSegment(
    val c1x: Float,
    val c1y: Float,
    val c2x: Float,
    val c2y: Float,
    val endX: Float,
    val endY: Float,
    val move: Boolean = false
)

private data class PreparedTrajectory(
    val start: MetricPoint,
    val end: MetricPoint,
    val segments: List<CubicSegment>,
    val midX: Float,
    val midY: Float,
    val dxSpan: Float,
    val dySpan: Float,
    val spanMeters: Int
)

/**
 * Проецирует трек в локальные метры, фильтрует микродубли и предрасчитывает
 * центрипетальные кубические сегменты Catmull-Rom (аффинно-инвариантные).
 */
private fun prepareTrajectory(raw: List<TrackPoint>): PreparedTrajectory? {
    // A lone bad first fix should not affect the scale of the recovered route.
    val points = if (raw.getOrNull(1)?.breakBefore == true) raw.drop(1) else raw
    if (points.size < 2) return null

    val origin = points.first()
    val cosLat0 = cos(Math.toRadians(origin.lat)).coerceAtLeast(1e-6)
    val filtered = ArrayList<MetricPoint>(points.size)

    for (idx in points.indices) {
        val pt = points[idx]
        val mx = ((pt.lon - origin.lon) * cosLat0 * 111_320.0).toFloat()
        val my = ((pt.lat - origin.lat) * 111_320.0).toFloat()
        val isLast = idx == points.lastIndex
        if (filtered.isEmpty() || pt.breakBefore) {
            filtered.add(MetricPoint(mx, my, pt.breakBefore))
        } else {
            val prev = filtered.last()
            val ddx = mx - prev.x
            val ddy = my - prev.y
            val distSq = ddx * ddx + ddy * ddy
            if (distSq >= 0.0025f || (isLast && filtered.size == 1)) {
                filtered.add(MetricPoint(mx, my))
            } else if (isLast) {
                filtered[filtered.lastIndex] = MetricPoint(mx, my, prev.breakBefore)
            }
        }
    }

    if (filtered.size < 2) return null

    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (p in filtered) {
        if (p.x < minX) minX = p.x
        if (p.x > maxX) maxX = p.x
        if (p.y < minY) minY = p.y
        if (p.y > maxY) maxY = p.y
    }

    val dxSpan = maxX - minX
    val dySpan = maxY - minY
    val midX = (minX + maxX) * 0.5f
    val midY = (minY + maxY) * 0.5f
    val spanMeters = max(dxSpan, dySpan).roundToInt()

    // Центрипетальный Catmull-Rom (alpha = 0.5) → кубические Безье, строго проходящие через каждую точку
    val segments = ArrayList<CubicSegment>(filtered.size - 1)
    for (i in 0 until filtered.size - 1) {
        val p1 = filtered[i]
        val p2 = filtered[i + 1]
        if (p2.breakBefore) {
            segments.add(CubicSegment(0f, 0f, 0f, 0f, p2.x, p2.y, move = true))
            continue
        }
        val p0 = if (i > 0 && !p1.breakBefore) {
            filtered[i - 1]
        } else {
            MetricPoint(2f * p1.x - p2.x, 2f * p1.y - p2.y)
        }
        val p3 = if (i + 2 < filtered.size && !filtered[i + 2].breakBefore) {
            filtered[i + 2]
        } else {
            MetricPoint(2f * p2.x - p1.x, 2f * p2.y - p1.y)
        }

        val d1 = sqrt(hypot(p1.x - p0.x, p1.y - p0.y))
        val d2 = sqrt(hypot(p2.x - p1.x, p2.y - p1.y))
        val d3 = sqrt(hypot(p3.x - p2.x, p3.y - p2.y))

        val c1x: Float
        val c1y: Float
        if (d1 < 1e-4f || d2 < 1e-4f) {
            c1x = p1.x + (p2.x - p1.x) / 3f
            c1y = p1.y + (p2.y - p1.y) / 3f
        } else {
            val d1Sq = d1 * d1
            val d2Sq = d2 * d2
            val denom1 = 3f * d1 * (d1 + d2)
            c1x = (d1Sq * p2.x - d2Sq * p0.x + (2f * d1Sq + 3f * d1 * d2 + d2Sq) * p1.x) / denom1
            c1y = (d1Sq * p2.y - d2Sq * p0.y + (2f * d1Sq + 3f * d1 * d2 + d2Sq) * p1.y) / denom1
        }

        val c2x: Float
        val c2y: Float
        if (d3 < 1e-4f || d2 < 1e-4f) {
            c2x = p2.x - (p2.x - p1.x) / 3f
            c2y = p2.y - (p2.y - p1.y) / 3f
        } else {
            val d3Sq = d3 * d3
            val d2Sq = d2 * d2
            val denom2 = 3f * d3 * (d3 + d2)
            c2x = (d3Sq * p1.x - d2Sq * p3.x + (2f * d3Sq + 3f * d3 * d2 + d2Sq) * p2.x) / denom2
            c2y = (d3Sq * p1.y - d2Sq * p3.y + (2f * d3Sq + 3f * d3 * d2 + d2Sq) * p2.y) / denom2
        }

        segments.add(CubicSegment(c1x, c1y, c2x, c2y, p2.x, p2.y))
    }

    return PreparedTrajectory(
        start = filtered.first(),
        end = filtered.last(),
        segments = segments,
        midX = midX,
        midY = midY,
        dxSpan = dxSpan,
        dySpan = dySpan,
        spanMeters = spanMeters
    )
}

/**
 * Рисует плавную форму траектории участника без привязки к географической карте:
 * локальная метрическая проекция + кубические кривые Безье (Catmull-Rom) с кешированием Path
 * в remember(points) и drawWithCache для экономии батареи.
 */
@Composable
fun TrajectoryCanvas(
    points: List<TrackPoint>,
    accentColorHex: String,
    modifier: Modifier = Modifier
) {
    val accentColor = remember(accentColorHex) { parseHexColor(accentColorHex, Accent) }
    val prepared = remember(points) { prepareTrajectory(points) }

    val drawModifier = remember(prepared, accentColor) {
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val gridColor = BorderColor.copy(alpha = 0.45f)
                val gridStrokePx = 1.dp.toPx()

                val outerGlowStroke = Stroke(
                    width = 9.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val innerGlowStroke = Stroke(
                    width = 5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val coreStroke = Stroke(
                    width = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val startOutlineStroke = Stroke(width = 1.6.dp.toPx())
                val idleOutlineStroke = Stroke(width = 1.5.dp.toPx())

                val outerGlowColor = accentColor.copy(alpha = 0.14f)
                val innerGlowColor = accentColor.copy(alpha = 0.30f)
                val endHaloOuterColor = accentColor.copy(alpha = 0.18f)
                val endHaloInnerColor = accentColor.copy(alpha = 0.38f)

                val rStartOuter = 5.dp.toPx()
                val rStartCore = 2.dp.toPx()
                val rEndHaloOuter = 13.dp.toPx()
                val rEndHaloInner = 8.dp.toPx()
                val rEndBody = 4.6.dp.toPx()
                val rEndCore = 2.dp.toPx()
                val rIdleOuter = 18.dp.toPx()
                val rIdleInner = 6.dp.toPx()

                val breaks = mutableListOf<Offset>()
                var cachedPath: Path? = null
                var cachedStart = Offset(w * 0.5f, h * 0.5f)
                var cachedEnd = Offset(w * 0.5f, h * 0.5f)

                if (prepared != null && w > 0f && h > 0f) {
                    val padding = 16.dp.toPx()
                    val availW = (w - padding * 2f).coerceAtLeast(1f)
                    val availH = (h - padding * 2f).coerceAtLeast(1f)
                    val halfW = w * 0.5f
                    val halfH = h * 0.5f

                    if (prepared.dxSpan < 0.5f && prepared.dySpan < 0.5f) {
                        cachedStart = Offset(halfW, halfH)
                        cachedEnd = Offset(halfW, halfH)
                        cachedPath = Path().apply {
                            moveTo(halfW, halfH)
                            lineTo(halfW, halfH)
                        }
                    } else {
                        val safeSpanX = prepared.dxSpan.coerceAtLeast(1f)
                        val safeSpanY = prepared.dySpan.coerceAtLeast(1f)
                        val scale = min(availW / safeSpanX, availH / safeSpanY)
                        val midX = prepared.midX
                        val midY = prepared.midY

                        fun mapX(mx: Float): Float = halfW + (mx - midX) * scale
                        fun mapY(my: Float): Float = halfH - (my - midY) * scale

                        cachedStart = Offset(mapX(prepared.start.x), mapY(prepared.start.y))
                        cachedEnd = Offset(mapX(prepared.end.x), mapY(prepared.end.y))

                        val path = Path()
                        path.moveTo(cachedStart.x, cachedStart.y)
                        if (prepared.start.breakBefore) breaks.add(cachedStart)
                        for (seg in prepared.segments) {
                            if (seg.move) {
                                val sectionStart = Offset(mapX(seg.endX), mapY(seg.endY))
                                path.moveTo(sectionStart.x, sectionStart.y)
                                breaks.add(sectionStart)
                                continue
                            }
                            path.cubicTo(
                                mapX(seg.c1x),
                                mapY(seg.c1y),
                                mapX(seg.c2x),
                                mapY(seg.c2y),
                                mapX(seg.endX),
                                mapY(seg.endY)
                            )
                        }
                        cachedPath = path
                    }
                }

                onDrawBehind {
                    // Тонкая координатная сетка
                    val cols = 4
                    val rows = 3
                    for (i in 1 until cols) {
                        val x = w * i / cols
                        drawLine(
                            color = gridColor,
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = gridStrokePx
                        )
                    }
                    for (j in 1 until rows) {
                        val y = h * j / rows
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = gridStrokePx
                        )
                    }

                    val path = cachedPath
                    if (path == null) {
                        val center = Offset(w * 0.5f, h * 0.5f)
                        drawCircle(
                            color = outerGlowColor,
                            radius = rIdleOuter,
                            center = center
                        )
                        drawCircle(
                            color = accentColor.copy(alpha = 0.35f),
                            radius = rIdleInner,
                            center = center,
                            style = idleOutlineStroke
                        )
                        return@onDrawBehind
                    }

                    // Мягкое внешнее свечение под плавным треком
                    drawPath(path = path, color = outerGlowColor, style = outerGlowStroke)
                    drawPath(path = path, color = innerGlowColor, style = innerGlowStroke)
                    // Чёткий основной трек
                    drawPath(path = path, color = accentColor, style = coreStroke)

                    for (sectionStart in breaks) {
                        drawCircle(Warning, radius = 7.dp.toPx(), center = sectionStart, style = startOutlineStroke)
                    }

                    // Маркер старта
                    drawCircle(color = BgSurface, radius = rStartOuter, center = cachedStart)
                    drawCircle(
                        color = TextSecondary,
                        radius = rStartOuter,
                        center = cachedStart,
                        style = startOutlineStroke
                    )
                    drawCircle(color = accentColor, radius = rStartCore, center = cachedStart)

                    // Текущая позиция с ореолом
                    drawCircle(color = endHaloOuterColor, radius = rEndHaloOuter, center = cachedEnd)
                    drawCircle(color = endHaloInnerColor, radius = rEndHaloInner, center = cachedEnd)
                    drawCircle(color = accentColor, radius = rEndBody, center = cachedEnd)
                    drawCircle(color = Color.White, radius = rEndCore, center = cachedEnd)
                }
            }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1020), Color(0xFF0E1629))
                )
            )
            .border(1.dp, BorderColor.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
    ) {
        Spacer(modifier = drawModifier)
        if (remember(points) { points.any { it.breakBefore } }) {
            Text(
                text = "Разрыв трека",
                style = MaterialTheme.typography.labelMedium,
                color = Warning,
                modifier = Modifier.align(Alignment.TopStart).background(BgSurface).padding(5.dp)
            )
        }

        if (prepared == null) {
            Text(
                text = if (points.isEmpty()) "Ожидание GPS" else "Позиция получена",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        } else if (prepared.spanMeters > 0) {
            Text(
                text = "масштаб ~${formatMetersCompact(prepared.spanMeters)}",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
    }
}

/**
 * Компактная мобильная карточка участника с плавной траекторией, погодой,
 * рельефом, калориями, шагомером, статусами и крупным отрывом по расстоянию.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParticipantTrajectoryCard(
    participant: ParticipantTelemetry,
    myDistanceMeters: Double?,
    isCurrentUser: Boolean,
    modifier: Modifier = Modifier,
    localStepsOverride: Int? = null,
    showHeartRate: Boolean = true,
    activityType: ActivityType = ActivityType.RUNNING
) {
    val accentColor = remember(participant.avatarColor) {
        parseHexColor(participant.avatarColor, Accent)
    }
    val cardBorder = when {
        participant.suspiciousActivity -> Danger.copy(alpha = 0.65f)
        isCurrentUser -> Info.copy(alpha = 0.7f)
        else -> BorderColor
    }
    val weatherText = remember(
        participant.weatherTempC,
        participant.weatherWindMps,
        participant.weatherSummary
    ) {
        formatWeatherBadge(participant)
    }
    val hasStatusBadges = weatherText != null ||
        participant.isPaused ||
        participant.personalFinished ||
        participant.suspiciousActivity ||
        participant.rejectedPoints > 0

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Верх: аватар, имя + бейдж «Вы», скорость, темп, пульс
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AvatarCircle(
                    name = participant.effectiveName(),
                    colorHex = participant.avatarColor,
                    size = 36.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = participant.effectiveName(),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isCurrentUser) {
                            StatusPill(
                                text = "Вы",
                                color = Info,
                                backgroundColor = InfoSoft
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    val speedKmh = participant.currentSpeedMps * 3.6f
                    val paceText = formatPace(participant.currentSpeedMps)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f км/ч", speedKmh),
                            style = MaterialTheme.typography.labelMedium,
                            color = accentColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        if (activityType != ActivityType.CYCLING) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = paceText,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                maxLines = 1
                            )
                        }
                        val hr = participant.lastHeartRate
                        if (showHeartRate && hr != null && hr > 0) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = "♥ $hr",
                                style = MaterialTheme.typography.labelMedium,
                                color = Danger,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Погода и статусные бейджи в FlowRow (безопасно на 360dp и в 2 колонках)
            if (hasStatusBadges) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (weatherText != null) {
                        StatusPill(
                            text = weatherText,
                            color = Info,
                            backgroundColor = InfoSoft
                        )
                    }
                    if (participant.isPaused) {
                        StatusPill(
                            text = "На паузе",
                            color = Warning,
                            backgroundColor = WarningSoft
                        )
                    }
                    if (participant.personalFinished) {
                        val finishTime = formatDurationClock(participant.activeDurationSec)
                        val finishText = if (participant.finishReason == "GOAL_REACHED") {
                            "Финиш $finishTime • Цель!"
                        } else {
                            "Финиш $finishTime"
                        }
                        StatusPill(
                            text = finishText,
                            color = Accent,
                            backgroundColor = AccentSoft
                        )
                    }
                    if (participant.suspiciousActivity) {
                        StatusPill(
                            text = "Подозр.",
                            color = Danger,
                            backgroundColor = DangerSoft
                        )
                    }
                    if (participant.rejectedPoints > 0) {
                        StatusPill(
                            text = "Отклонено: ${participant.rejectedPoints}",
                            color = Warning,
                            backgroundColor = WarningSoft
                        )
                    }
                }
            }

            // Центр: форма траектории (плавная кривая Безье)
            TrajectoryCanvas(
                points = participant.track,
                accentColorHex = participant.avatarColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
            )

            // Строка рельефа, калорий и шагомера
            ParticipantMetricsBar(
                participant = participant,
                localStepsOverride = localStepsOverride,
                showSteps = activityType.usesSteps
            )

            // Низ: крупная дистанция слева + крупный отрыв по расстоянию справа
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatDistance(participant.totalDistanceMeters),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                Spacer(modifier = Modifier.width(8.dp))

                DistanceGapBadge(
                    participantDistanceMeters = participant.totalDistanceMeters,
                    myDistanceMeters = myDistanceMeters,
                    isCurrentUser = isCurrentUser
                )
            }
        }
    }
}

@Composable
private fun ParticipantMetricsBar(
    participant: ParticipantTelemetry,
    modifier: Modifier = Modifier,
    localStepsOverride: Int? = null,
    showSteps: Boolean = true
) {
    val gainM = participant.elevationGainMeters.roundToInt().coerceAtLeast(0)
    val lossM = participant.elevationLossMeters.roundToInt().coerceAtLeast(0)
    val kcal = participant.caloriesBurned.roundToInt().coerceAtLeast(0)
    val steps = maxOf(participant.totalSteps, localStepsOverride ?: 0).coerceAtLeast(0)
    val cadence = participant.cadenceSpm.coerceAtLeast(0)

    val metricsText = remember(gainM, lossM, kcal, steps, cadence, showSteps) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = Accent, fontWeight = FontWeight.SemiBold)) {
                append("↗ +${gainM}м")
            }
            append(" ")
            withStyle(SpanStyle(color = Info, fontWeight = FontWeight.SemiBold)) {
                append("↘ -${lossM}м")
            }
            withStyle(SpanStyle(color = TextMuted)) {
                append(" • ")
            }
            withStyle(SpanStyle(color = Warning, fontWeight = FontWeight.SemiBold)) {
                append("$kcal ккал")
            }
            if (showSteps) {
                withStyle(SpanStyle(color = TextMuted)) {
                    append(" • ")
                }
                withStyle(SpanStyle(color = TextPrimary, fontWeight = FontWeight.Medium)) {
                    if (cadence > 0) {
                        append("$steps ш ($cadence/мин)")
                    } else {
                        append("$steps ш")
                    }
                }
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = BgSurfaceAlt.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, BorderColor.copy(alpha = 0.65f))
    ) {
        Text(
            text = metricsText,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun DistanceGapBadge(
    participantDistanceMeters: Double,
    myDistanceMeters: Double?,
    isCurrentUser: Boolean
) {
    val (label, textColor, bgColor) = when {
        isCurrentUser -> Triple("Ваша позиция", Info, InfoSoft)
        myDistanceMeters == null -> Triple("Ожидание", TextSecondary, BgSurfaceAlt)
        else -> {
            val delta = (participantDistanceMeters - myDistanceMeters).roundToInt()
            when {
                delta >= 5 -> Triple("+${formatMetersCompact(delta)} впереди", Warning, WarningSoft)
                delta <= -5 -> Triple("−${formatMetersCompact(abs(delta))} позади", Accent, AccentSoft)
                else -> Triple("Наравне", TextSecondary, BgSurfaceAlt)
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, textColor.copy(alpha = 0.42f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = textColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalTypeChipRow(
    selected: GoalType,
    onSelect: (GoalType) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = remember {
        listOf(
            GoalType.NONE to "Без цели",
            GoalType.DISTANCE_METERS to "Дистанция (м)",
            GoalType.DURATION_SEC to "Время (мин)",
            GoalType.CALORIES to "Калории"
        )
    }

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (type, label) ->
            val isSelected = selected == type
            val chipColor = if (type == GoalType.NONE) TextSecondary else Info
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) chipColor.copy(alpha = 0.20f) else BgApp,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) chipColor.copy(alpha = 0.7f) else BorderColor
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(type) }
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) {
                        if (type == GoalType.NONE) TextPrimary else chipColor
                    } else {
                        TextSecondary
                    },
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
fun AvatarCircle(
    name: String,
    colorHex: String,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier
) {
    val color = remember(colorHex) { parseHexColor(colorHex, Accent) }
    val initials = remember(name) { extractInitials(name) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.20f))
            .border(1.5.dp, color.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.36f).sp,
            maxLines = 1
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    backgroundColor: Color = color.copy(alpha = 0.16f),
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun ToastBanner(
    toast: ToastMessage,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (toast.isError) Danger else Accent
    val containerBg = if (toast.isError) Color(0xFF28141A) else Color(0xFF10251C)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerBg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(accent)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = toast.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (toast.body.isNotBlank()) {
                    Text(
                        text = toast.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Закрыть",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun SyncDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(BorderColor)
    )
}

@Composable
fun SyncMateBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Accent, Color(0xFF16A34A))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.62f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(0f, h * 0.58f)
                lineTo(w * 0.25f, h * 0.58f)
                lineTo(w * 0.42f, h * 0.16f)
                lineTo(w * 0.60f, h * 0.84f)
                lineTo(w * 0.76f, h * 0.44f)
                lineTo(w, h * 0.44f)
            }
            drawPath(
                path = path,
                color = Color(0xFF041C0C),
                style = Stroke(
                    width = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}

@Composable
fun <T> SegmentedPillRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Accent
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = BgApp,
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (isSelected) activeColor.copy(alpha = 0.20f) else Color.Transparent
                        )
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    1.dp,
                                    activeColor.copy(alpha = 0.6f),
                                    RoundedCornerShape(9.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onSelect(value) }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) activeColor else TextSecondary,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun syncTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    disabledTextColor = TextMuted,
    focusedContainerColor = BgApp,
    unfocusedContainerColor = BgApp,
    disabledContainerColor = BgSurfaceAlt,
    cursorColor = Accent,
    focusedBorderColor = Accent,
    unfocusedBorderColor = BorderColor,
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextSecondary,
    focusedPlaceholderColor = TextMuted,
    unfocusedPlaceholderColor = TextMuted
)

fun roomStatusLabel(status: RoomStatus): Pair<String, Color> = when (status) {
    RoomStatus.WAITING -> "Ожидание" to Warning
    RoomStatus.TRAINING -> "Тренировка" to Accent
    RoomStatus.FINISHED -> "Завершена" to TextSecondary
}

fun formatDistance(meters: Double): String {
    if (meters.roundToInt() < 1000) {
        return "${meters.roundToInt()} м"
    }
    return String.format(Locale.US, "%.2f км", meters / 1000.0)
}

fun formatMetersCompact(meters: Int): String {
    return if (meters >= 1000) {
        String.format(Locale.US, "%.2f км", meters / 1000.0)
    } else {
        "$meters м"
    }
}

fun formatPace(speedMps: Float): String {
    if (speedMps < 0.4f) return "— мин/км"
    val secPerKm = (1000.0 / speedMps).roundToInt().coerceAtMost(59 * 60 + 59)
    val mins = secPerKm / 60
    val secs = secPerKm % 60
    return String.format(Locale.US, "%d:%02d мин/км", mins, secs)
}

fun formatPaceValue(speedMps: Float): String {
    if (speedMps < 0.4f) return "—"
    val secPerKm = (1000.0 / speedMps).roundToInt().coerceAtMost(59 * 60 + 59)
    val mins = secPerKm / 60
    val secs = secPerKm % 60
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

fun computePersonalElapsedSec(
    roomStatus: RoomStatus,
    myTelemetry: ParticipantTelemetry?,
    snapshotReceivedAtMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    freezeClock: Boolean = false
): Long {
    if (roomStatus == RoomStatus.WAITING) return 0L
    val baseSec = (myTelemetry?.activeDurationSec ?: 0L).coerceAtLeast(0L)
    if (roomStatus == RoomStatus.FINISHED || myTelemetry?.personalFinished == true || myTelemetry?.isPaused == true || freezeClock) {
        return baseSec
    }
    val hasStartedPersonal = myTelemetry != null && (myTelemetry.acceptedPoints > 0 || baseSec > 0L)
    if (!hasStartedPersonal) return 0L
    val deltaSec = if (snapshotReceivedAtMs > 0L) {
        ((nowMs - snapshotReceivedAtMs) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }
    return baseSec + deltaSec
}

fun formatDurationClock(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

fun formatWeatherBadge(participant: ParticipantTelemetry): String? {
    val tempC = participant.weatherTempC ?: return null
    val parts = ArrayList<String>(3)
    val tempInt = tempC.roundToInt()
    parts.add(if (tempInt > 0) "+${tempInt}°C" else "${tempInt}°C")
    val wind = participant.weatherWindMps
    if (wind != null) {
        parts.add(String.format(Locale.US, "%.1f м/с", wind))
    }
    val summary = participant.weatherSummary.trim()
    if (summary.isNotEmpty()) {
        parts.add(summary)
    }
    return parts.joinToString(" • ")
}

fun formatStructuredGoal(goalType: GoalType, goalValue: Double?): String? {
    return when (goalType) {
        GoalType.NONE -> null
        GoalType.DISTANCE_METERS -> {
            val v = goalValue?.takeIf { it > 0.0 } ?: return null
            "Цель: ${formatDistance(v)}"
        }
        GoalType.DURATION_SEC -> {
            val sec = goalValue?.roundToInt()?.toLong()?.takeIf { it > 0L } ?: return null
            if (sec >= 60L && sec % 60L == 0L) {
                "Цель: ${sec / 60L} мин"
            } else {
                "Цель: ${formatDurationClock(sec)}"
            }
        }
        GoalType.CALORIES -> {
            val kcal = goalValue?.roundToInt()?.takeIf { it > 0 } ?: return null
            "Цель: $kcal ккал"
        }
        GoalType.GEO_POINT -> "Цель: финишная точка"
    }
}

fun formatGoalValueForInput(goalType: GoalType, goalValue: Double?): String {
    val v = goalValue?.takeIf { it > 0.0 } ?: return ""
    val display = when (goalType) {
        GoalType.DURATION_SEC -> v / 60.0
        GoalType.DISTANCE_METERS, GoalType.CALORIES -> v
        else -> return ""
    }
    return if (abs(display - display.roundToInt()) < 0.01) {
        display.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", display)
    }
}

fun extractInitials(name: String): String {
    val clean = name.trim()
    if (clean.isEmpty()) return "?"
    val parts = clean.split(" ", "_", "-", ".").filter { it.isNotBlank() }
    return if (parts.size >= 2) {
        "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
    } else {
        clean.take(2).uppercase(Locale.getDefault())
    }
}

@Preview(showBackground = true, widthDp = 360, backgroundColor = 0xFF0B1120)
@Composable
private fun ParticipantTrajectoryCardPreview() {
    SyncMateTheme {
        Column(
            modifier = Modifier
                .background(BgApp)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ParticipantTrajectoryCard(
                participant = ParticipantTelemetry(
                    userId = 2L,
                    username = "kate_fast",
                    displayName = "Катя Смирнова",
                    avatarColor = "#F59E0B",
                    hasPosition = true,
                    totalDistanceMeters = 3020.0,
                    currentSpeedMps = 3.45f,
                    lastHeartRate = 162,
                    elevationGainMeters = 45.0,
                    elevationLossMeters = 20.0,
                    caloriesBurned = 214.0,
                    totalSteps = 2940,
                    cadenceSpm = 172,
                    personalFinished = true,
                    activeDurationSec = 895L,
                    finishReason = "GOAL_REACHED",
                    weatherTempC = 6.2f,
                    weatherWindMps = 3.2f,
                    weatherSummary = "Ясно",
                    track = listOf(
                        TrackPoint(55.7510, 37.6170, 1L),
                        TrackPoint(55.7516, 37.6176, 2L),
                        TrackPoint(55.7522, 37.6184, 3L),
                        TrackPoint(55.7526, 37.6194, 4L),
                        TrackPoint(55.7521, 37.6202, 5L),
                        TrackPoint(55.7517, 37.6210, 6L)
                    )
                ),
                myDistanceMeters = 1820.0,
                isCurrentUser = false
            )
            ParticipantTrajectoryCard(
                participant = ParticipantTelemetry(
                    userId = 1L,
                    username = "alex_runner",
                    displayName = "Алексей",
                    avatarColor = "#22C55E",
                    hasPosition = true,
                    totalDistanceMeters = 1820.0,
                    currentSpeedMps = 3.10f,
                    lastHeartRate = 154,
                    elevationGainMeters = 24.0,
                    elevationLossMeters = 12.0,
                    caloriesBurned = 142.0,
                    totalSteps = 1850,
                    cadenceSpm = 168,
                    isPaused = true,
                    suspiciousActivity = true,
                    rejectedPoints = 1,
                    weatherTempC = -2.0f,
                    weatherWindMps = 4.5f,
                    weatherSummary = "Пасмурно",
                    track = listOf(
                        TrackPoint(55.7510, 37.6170, 1L),
                        TrackPoint(55.7514, 37.6179, 2L),
                        TrackPoint(55.7519, 37.6185, 3L),
                        TrackPoint(55.7524, 37.6188, 4L)
                    )
                ),
                myDistanceMeters = 1820.0,
                isCurrentUser = true
            )
        }
    }
}
