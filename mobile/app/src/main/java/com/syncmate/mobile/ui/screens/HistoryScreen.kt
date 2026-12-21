package com.syncmate.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.WorkoutHistoryDetail
import com.syncmate.mobile.model.WorkoutHistoryParticipant
import com.syncmate.mobile.model.WorkoutHistorySummary
import com.syncmate.mobile.ui.components.TrajectoryCanvas
import com.syncmate.mobile.ui.theme.Accent
import com.syncmate.mobile.ui.theme.AccentSoft
import com.syncmate.mobile.ui.theme.BgSurface
import com.syncmate.mobile.ui.theme.BgSurfaceAlt
import com.syncmate.mobile.ui.theme.BorderColor
import com.syncmate.mobile.ui.theme.TextMuted
import com.syncmate.mobile.ui.theme.TextPrimary
import com.syncmate.mobile.ui.theme.TextSecondary
import com.syncmate.mobile.ui.theme.Warning
import com.syncmate.mobile.ui.theme.WarningSoft
import com.syncmate.mobile.viewmodel.SyncMateActions
import com.syncmate.mobile.viewmodel.SyncMateUiState
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    val detail = uiState.historyDetail
    if (detail != null) {
        HistoryDetailContent(
            detail = detail,
            uiState = uiState,
            actions = actions,
            modifier = modifier
        )
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2
            ) {
                HistoryKpiCard("Тренировок", uiState.historyTotals.totalWorkouts.toString(), Modifier.weight(1f))
                HistoryKpiCard("Дистанция", formatHistDist(uiState.historyTotals.totalDistanceMeters), Modifier.weight(1f))
                HistoryKpiCard("Время", formatHistDuration(uiState.historyTotals.totalDurationSec), Modifier.weight(1f))
                HistoryKpiCard("Калории", "${uiState.historyTotals.totalCaloriesBurned.roundToInt()} ккал", Modifier.weight(1f))
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Журнал тренировок",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                OutlinedButton(
                    onClick = { actions.onLoadHistory(uiState.historyPage) },
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Обновить", color = TextPrimary)
                }
            }
        }

        if (uiState.historyItems.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BgSurface,
                    border = BorderStroke(1.dp, BorderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Завершённых тренировок с телеметрией пока нет.",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(uiState.historyItems, key = { it.roomId }) { item ->
                HistoryWorkoutCard(
                    item = item,
                    onClick = { actions.onOpenHistoryDetail(item.roomId) }
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { if (uiState.historyPage > 0) actions.onLoadHistory(uiState.historyPage - 1) },
                    enabled = uiState.historyPage > 0,
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Назад")
                }
                Text(
                    text = "Стр. ${uiState.historyPage + 1} / ${uiState.historyTotalPages.coerceAtLeast(1)}",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { if (uiState.historyHasNext) actions.onLoadHistory(uiState.historyPage + 1) },
                    enabled = uiState.historyHasNext,
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Вперёд")
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun HistoryKpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderColor),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
        }
    }
}

@Composable
private fun HistoryWorkoutCard(item: WorkoutHistorySummary, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.title.ifBlank { "Тренировка #${item.roomId}" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = AccentSoft
                    ) {
                        Text(
                            text = item.activityType.labelRu,
                            color = Accent,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (item.roomMode == RoomMode.MARATHON) WarningSoft else BgSurfaceAlt
                    ) {
                        Text(
                            text = if (item.roomMode == RoomMode.MARATHON) "Марафон" else "Обычный",
                            color = if (item.roomMode == RoomMode.MARATHON) Warning else TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            val speedOrPace = if (item.activityType == ActivityType.CYCLING) {
                formatHistSpeed(item.avgSpeedMps)
            } else {
                formatHistPace(item.avgSpeedMps)
            }
            Text(
                text = "${formatHistDist(item.totalDistanceMeters)} • ${formatHistDuration(item.activeDurationSec)} • $speedOrPace • ${item.caloriesBurned.roundToInt()} ккал",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            if (item.participantCount > 1) {
                Text(
                    text = "Место #${item.myRank} из ${item.participantCount} участников",
                    style = MaterialTheme.typography.labelSmall,
                    color = Accent
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryDetailContent(
    detail: WorkoutHistoryDetail,
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    val s = detail.summary
    val selectedParticipant = detail.participants.firstOrNull { it.userId == uiState.historySelectedUserId }
    val trackColor = selectedParticipant?.avatarColor ?: "#22C55E"

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.title.ifBlank { "Тренировка #${s.roomId}" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${s.activityType.labelRu} • Код: ${s.inviteCode} • Место #${s.myRank} из ${s.participantCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = { actions.onCloseHistoryDetail() },
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("К списку", color = TextPrimary)
                }
            }
        }

        item {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2
            ) {
                HistoryKpiCard("Дистанция", formatHistDist(s.totalDistanceMeters), Modifier.weight(1f))
                HistoryKpiCard("Время", formatHistDuration(s.activeDurationSec), Modifier.weight(1f))
                if (s.activityType == ActivityType.CYCLING) {
                    HistoryKpiCard("Ср. скорость", formatHistSpeed(s.avgSpeedMps), Modifier.weight(1f))
                } else {
                    HistoryKpiCard("Ср. темп", formatHistPace(s.avgSpeedMps), Modifier.weight(1f))
                }
                HistoryKpiCard("Калории", "${s.caloriesBurned.roundToInt()} ккал", Modifier.weight(1f))
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = BgSurface,
                border = BorderStroke(1.dp, BorderColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Траектория: ${selectedParticipant?.effectiveName() ?: "Ваш трек"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    TrajectoryCanvas(
                        points = uiState.historyTrack,
                        accentColorHex = trackColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                    )
                }
            }
        }

        item {
            Text(
                text = "Участники тренировки",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }

        items(detail.participants, key = { it.userId }) { p ->
            HistoryParticipantRow(
                participant = p,
                selected = p.userId == uiState.historySelectedUserId,
                onClick = { actions.onSelectHistoryTrack(s.roomId, p.userId) }
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun HistoryParticipantRow(
    participant: WorkoutHistoryParticipant,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) AccentSoft else BgSurface,
        border = BorderStroke(1.dp, if (selected) Accent else BorderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "#${participant.rank} ${participant.effectiveName()} (@${participant.username})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = "${formatHistDist(participant.totalDistanceMeters)} • ${formatHistDuration(participant.activeDurationSec)} • ${participant.caloriesBurned.roundToInt()} ккал",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (selected) Accent else BgSurfaceAlt,
                    contentColor = if (selected) Color(0xFF04210E) else TextPrimary
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(if (selected) "На карте" else "Трек", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun formatHistDist(meters: Double): String {
    return if (meters >= 1000.0) {
        String.format(Locale.US, "%.2f км", meters / 1000.0)
    } else {
        "${meters.roundToInt()} м"
    }
}

private fun formatHistDuration(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val rem = s % 60L
    return if (h > 0L) String.format(Locale.US, "%02d:%02d:%02d", h, m, rem)
    else String.format(Locale.US, "%02d:%02d", m, rem)
}

private fun formatHistPace(speedMps: Double): String {
    if (speedMps < 0.25) return "—"
    val secPerKm = (1000.0 / speedMps).roundToLong()
    return "${secPerKm / 60L}:${String.format(Locale.US, "%02d мин/км", secPerKm % 60L)}"
}

private fun formatHistSpeed(speedMps: Double): String {
    if (speedMps < 0.1) return "—"
    return String.format(Locale.US, "%.1f км/ч", speedMps * 3.6)
}
