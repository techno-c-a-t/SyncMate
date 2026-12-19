package com.syncmate.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.ChatMessageData
import com.syncmate.mobile.model.FriendData
import com.syncmate.mobile.model.GeoMode
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.ParticipantTelemetry
import com.syncmate.mobile.model.RoomData
import com.syncmate.mobile.model.RoomMember
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.model.RoomTelemetrySnapshot
import com.syncmate.mobile.model.TrackPoint
import com.syncmate.mobile.model.UserSession
import com.syncmate.mobile.ui.components.AvatarCircle
import com.syncmate.mobile.ui.components.GoalTypeChipRow
import com.syncmate.mobile.ui.components.ParticipantTrajectoryCard
import com.syncmate.mobile.ui.components.PreviewNoOpActions
import com.syncmate.mobile.ui.components.SegmentedPillRow
import com.syncmate.mobile.ui.components.StatusPill
import com.syncmate.mobile.ui.components.SyncDivider
import com.syncmate.mobile.ui.components.formatDurationClock
import com.syncmate.mobile.ui.components.formatGoalValueForInput
import com.syncmate.mobile.ui.components.formatStructuredGoal
import com.syncmate.mobile.ui.components.roomStatusLabel
import com.syncmate.mobile.ui.components.syncTextFieldColors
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
import com.syncmate.mobile.ui.theme.Purple
import com.syncmate.mobile.ui.theme.PurpleSoft
import com.syncmate.mobile.ui.theme.SyncMateTheme
import com.syncmate.mobile.ui.theme.TextMuted
import com.syncmate.mobile.ui.theme.TextPrimary
import com.syncmate.mobile.ui.theme.TextSecondary
import com.syncmate.mobile.ui.theme.Warning
import com.syncmate.mobile.ui.theme.WarningSoft
import com.syncmate.mobile.viewmodel.SyncMateActions
import com.syncmate.mobile.viewmodel.SyncMateUiState
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.delay

@Composable
fun ActiveRoomScreen(
    room: RoomData,
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable(room.id) { mutableIntStateOf(0) }
    val currentUserId = uiState.session?.userId
    val isOwner = room.isOwner(currentUserId)

    val membersCount = room.participants.size.takeIf { it > 0 } ?: room.participantUsernames.size
    val tabs = listOf(
        "Траектории",
        if (uiState.chatMessages.isNotEmpty()) "Чат (${uiState.chatMessages.size})" else "Чат",
        "Участники ($membersCount)"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgApp)
    ) {
        // Компактная шапка активной комнаты
        ActiveRoomHeader(
            room = room,
            uiState = uiState,
            onRefresh = actions::onRefreshRoom,
            onLeave = actions::onLeaveRoom
        )

        // Внутренние вкладки комнаты
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = BgSurface,
            contentColor = Accent
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    selectedContentColor = Accent,
                    unselectedContentColor = TextSecondary,
                    text = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
        SyncDivider()

        when (selectedTab) {
            0 -> TrajectoriesTab(
                room = room,
                uiState = uiState,
                isOwner = isOwner,
                currentUserId = currentUserId,
                actions = actions,
                onRequestLocationPermission = onRequestLocationPermission,
                modifier = Modifier.weight(1f)
            )
            1 -> RoomChatTab(
                messages = uiState.chatMessages,
                currentUserId = currentUserId,
                onSend = actions::onSendChatMessage,
                modifier = Modifier.weight(1f)
            )
            else -> RoomParticipantsTab(
                room = room,
                friends = uiState.friends,
                currentUserId = currentUserId,
                isOwner = isOwner,
                actions = actions,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveRoomHeader(
    room: RoomData,
    uiState: SyncMateUiState,
    onRefresh: () -> Unit,
    onLeave: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val (statusText, statusColor) = roomStatusLabel(room.status)
    val snapshot = uiState.telemetrySnapshot
    val effectiveMode = if (room.roomMode == RoomMode.MARATHON || snapshot?.roomMode == RoomMode.MARATHON) {
        RoomMode.MARATHON
    } else {
        RoomMode.NORMAL
    }
    val effectiveGoalType = if (room.goalType != GoalType.NONE) {
        room.goalType
    } else {
        snapshot?.goalType ?: GoalType.NONE
    }
    val effectiveGoalValue = if (room.goalType != GoalType.NONE) {
        room.goalValue
    } else {
        snapshot?.goalValue?.takeIf { it > 0.0 }
    }
    val structuredGoalText = remember(effectiveGoalType, effectiveGoalValue) {
        formatStructuredGoal(effectiveGoalType, effectiveGoalValue)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = BgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = room.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!room.goal.isNullOrBlank()) {
                        Text(
                            text = "Цель: ${room.goal}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Обновить комнату",
                        tint = TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                OutlinedButton(
                    onClick = onLeave,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Danger.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Выйти",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            // Живой секундомер + статусы, режим, цель, демон, WS и инвайт-код в FlowRow (360dp-safe)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(text = statusText, color = statusColor)

                WorkoutStopwatchPill(
                    status = room.status,
                    startedAtIso = room.startedAt,
                    finishedAtIso = room.finishedAt,
                    snapshotStartedAtMs = snapshot?.startedAtMs,
                    snapshotFinishedAtMs = snapshot?.finishedAtMs
                )

                if (effectiveMode == RoomMode.MARATHON) {
                    StatusPill(
                        text = "Марафон",
                        color = Purple,
                        backgroundColor = PurpleSoft
                    )
                }

                if (structuredGoalText != null) {
                    StatusPill(
                        text = structuredGoalText,
                        color = Info,
                        backgroundColor = InfoSoft
                    )
                }

                if (uiState.daemonRunning) {
                    StatusPill(
                        text = "Демон активен",
                        color = Accent,
                        backgroundColor = AccentSoft
                    )
                }

                StatusPill(
                    text = if (uiState.wsConnected) "WS онлайн" else "WS оффлайн",
                    color = if (uiState.wsConnected) Accent else Warning
                )

                StatusPill(
                    text = if (copied) "Скопировано!" else "Код: ${room.inviteCode}",
                    color = if (copied) Accent else Info,
                    backgroundColor = if (copied) AccentSoft else InfoSoft,
                    modifier = Modifier.clickable {
                        clipboard.setText(AnnotatedString(room.inviteCode))
                        copied = true
                    }
                )
            }
        }
    }
}

@Composable
private fun WorkoutStopwatchPill(
    status: RoomStatus,
    startedAtIso: String?,
    finishedAtIso: String?,
    snapshotStartedAtMs: Long?,
    snapshotFinishedAtMs: Long?
) {
    if (status == RoomStatus.WAITING) return

    var elapsedSeconds by remember(status, startedAtIso, finishedAtIso, snapshotStartedAtMs, snapshotFinishedAtMs) {
        mutableLongStateOf(0L)
    }

    LaunchedEffect(status, startedAtIso, snapshotStartedAtMs, finishedAtIso, snapshotFinishedAtMs) {
        val startMs = snapshotStartedAtMs?.takeIf { it > 0L } ?: parseIsoTimestampMs(startedAtIso)
        when (status) {
            RoomStatus.TRAINING -> {
                val baseStartMs = startMs ?: System.currentTimeMillis()
                while (true) {
                    elapsedSeconds = ((System.currentTimeMillis() - baseStartMs) / 1000L).coerceAtLeast(0L)
                    delay(1000L)
                }
            }
            RoomStatus.FINISHED -> {
                val endMs = snapshotFinishedAtMs?.takeIf { it > 0L } ?: parseIsoTimestampMs(finishedAtIso)
                elapsedSeconds = if (startMs != null && endMs != null && endMs >= startMs) {
                    (endMs - startMs) / 1000L
                } else {
                    0L
                }
            }
            RoomStatus.WAITING -> {
                elapsedSeconds = 0L
            }
        }
    }

    val clockText = formatDurationClock(elapsedSeconds)
    val isFinished = status == RoomStatus.FINISHED
    val pillColor = if (isFinished) Info else Accent
    val pillBg = if (isFinished) InfoSoft else AccentSoft
    val labelText = if (isFinished) "Итог $clockText" else "⏱ $clockText"

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = pillBg,
        border = BorderStroke(1.dp, pillColor.copy(alpha = 0.45f))
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = pillColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun TrajectoriesTab(
    room: RoomData,
    uiState: SyncMateUiState,
    isOwner: Boolean,
    currentUserId: Long?,
    actions: SyncMateActions,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val participants = remember(uiState.telemetrySnapshot, room.participants) {
        val fromSnapshot = uiState.telemetrySnapshot?.participants.orEmpty()
        if (fromSnapshot.isNotEmpty()) {
            fromSnapshot.sortedByDescending { it.totalDistanceMeters }
        } else {
            room.participants.map { member ->
                ParticipantTelemetry(
                    userId = member.id,
                    username = member.username,
                    displayName = member.displayName,
                    avatarColor = member.avatarColor,
                    hasPosition = false
                )
            }
        }
    }

    val myTelemetry = remember(participants, currentUserId) {
        participants.firstOrNull { it.userId == currentUserId }
    }
    val myDistanceMeters = myTelemetry?.totalDistanceMeters
    val isMyPaused = myTelemetry?.isPaused == true
    val isMyFinished = myTelemetry?.personalFinished == true

    // В не-бета режиме трекинг реального GPS + шагомера запускается автоматически на время тренировки
    LaunchedEffect(
        uiState.betaMode,
        room.id,
        room.status,
        isMyPaused,
        isMyFinished,
        uiState.trackingActive,
        uiState.hasLocationPermission
    ) {
        if (!uiState.betaMode &&
            room.status == RoomStatus.TRAINING &&
            !isMyPaused &&
            !isMyFinished &&
            !uiState.trackingActive &&
            uiState.hasLocationPermission
        ) {
            if (uiState.geoMode != GeoMode.REAL_GPS) {
                actions.onSelectGeoMode(GeoMode.REAL_GPS)
            }
            actions.onToggleTracking(true)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val twoColumns = maxWidth >= 560.dp
        val rows = remember(participants, twoColumns) {
            if (twoColumns) participants.chunked(2) else participants.map { listOf(it) }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Компактная панель геолокации и управления тренировкой
            item(key = "geo_controls") {
                GeoControlPanel(
                    room = room,
                    uiState = uiState,
                    isOwner = isOwner,
                    myTelemetry = myTelemetry,
                    actions = actions,
                    onRequestLocationPermission = onRequestLocationPermission
                )
            }

            // Заголовок ленты траекторий
            item(key = "tracks_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Траектории участников (${participants.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Тик ${room.broadcastIntervalSec}с • v${uiState.telemetrySchemaVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            if (participants.isEmpty()) {
                item(key = "empty_tracks") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = BgSurface,
                        border = BorderStroke(1.dp, BorderColor)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Нет данных телеметрии",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Нажмите «Старт GPS», чтобы передавать свою траекторию.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                items(
                    items = rows,
                    key = { row -> row.joinToString("_") { it.userId.toString() } }
                ) { rowItems ->
                    if (!twoColumns) {
                        val item = rowItems.first()
                        ParticipantTrajectoryCard(
                            participant = item,
                            myDistanceMeters = myDistanceMeters,
                            isCurrentUser = item.userId == currentUserId,
                            localStepsOverride = if (item.userId == currentUserId) uiState.localStepsCount else null,
                            showHeartRate = uiState.betaMode
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { item ->
                                ParticipantTrajectoryCard(
                                    participant = item,
                                    myDistanceMeters = myDistanceMeters,
                                    isCurrentUser = item.userId == currentUserId,
                                    modifier = Modifier.weight(1f),
                                    localStepsOverride = if (item.userId == currentUserId) uiState.localStepsCount else null,
                                    showHeartRate = uiState.betaMode
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GeoControlPanel(
    room: RoomData,
    uiState: SyncMateUiState,
    isOwner: Boolean,
    myTelemetry: ParticipantTelemetry?,
    actions: SyncMateActions,
    onRequestLocationPermission: () -> Unit
) {
    val isMarathon = room.roomMode == RoomMode.MARATHON ||
        uiState.telemetrySnapshot?.roomMode == RoomMode.MARATHON
    val isMyPaused = myTelemetry?.isPaused == true
    val isMyFinished = myTelemetry?.personalFinished == true
    var askedOptionalPerms by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Строка статуса GPS + кнопка Старт/Стоп GPS (только в бета) или Пинг (в не-бета)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Геолокация",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = uiState.gpsStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.trackingActive) Accent else TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (uiState.betaMode) {
                    Button(
                        onClick = {
                            if (!uiState.trackingActive &&
                                uiState.geoMode == GeoMode.REAL_GPS &&
                                !uiState.hasLocationPermission
                            ) {
                                actions.onToggleTracking(true)
                                if (!isMyPaused && !isMyFinished && room.status == RoomStatus.TRAINING) {
                                    onRequestLocationPermission()
                                }
                            } else {
                                val starting = !uiState.trackingActive
                                actions.onToggleTracking(starting)
                                val needOptionalPerm = (uiState.geoMode == GeoMode.REAL_GPS && !uiState.hasActivityPermission) ||
                                    !uiState.hasNotificationPermission
                                if (starting && !askedOptionalPerms && needOptionalPerm &&
                                    !isMyPaused && !isMyFinished && room.status == RoomStatus.TRAINING
                                ) {
                                    askedOptionalPerms = true
                                    onRequestLocationPermission()
                                }
                            }
                        },
                        enabled = uiState.trackingActive || (room.status == RoomStatus.TRAINING && !isMyFinished),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (uiState.trackingActive) Danger else Accent,
                            contentColor = if (uiState.trackingActive) Color.White else Color(0xFF04210E)
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.trackingActive) Icons.Default.Close else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.trackingActive) "Стоп GPS" else "Старт GPS",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                } else {
                    if (!uiState.hasLocationPermission) {
                        Button(
                            onClick = onRequestLocationPermission,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Warning,
                                contentColor = Color(0xFF231502)
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Разрешить GPS",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = actions::onPing,
                        enabled = !uiState.isLoading,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Info.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Пинг",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            if ((uiState.geoMode == GeoMode.REAL_GPS && !uiState.hasActivityPermission) ||
                uiState.trackingActive ||
                uiState.localStepsCount > 0
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (uiState.geoMode == GeoMode.REAL_GPS && !uiState.hasActivityPermission) {
                        StatusPill(
                            text = "Шагомер: нужен доступ • Разрешить",
                            color = Warning,
                            backgroundColor = WarningSoft,
                            modifier = Modifier.clickable { onRequestLocationPermission() }
                        )
                    } else {
                        StatusPill(
                            text = "Шагомер: ${uiState.localStepsCount} ш",
                            color = Accent,
                            backgroundColor = AccentSoft
                        )
                    }
                }
            }

            // Личное управление участника во время тренировки: Пауза/Продолжить и Личный финиш
            if (room.status == RoomStatus.TRAINING) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val pauseEnabled = !isMarathon && !isMyFinished && !uiState.isLoading
                        if (isMyPaused) {
                            Button(
                                onClick = actions::onResumePersonal,
                                enabled = pauseEnabled,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = Color(0xFF04210E)
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Продолжить",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = actions::onPausePersonal,
                                enabled = pauseEnabled,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (pauseEnabled) Warning.copy(alpha = 0.65f) else BorderColor
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Warning,
                                    disabledContentColor = TextMuted
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Пауза",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        val finishEnabled = !isMyFinished && !uiState.isLoading
                        OutlinedButton(
                            onClick = actions::onFinishPersonal,
                            enabled = finishEnabled,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (finishEnabled) Info.copy(alpha = 0.65f) else Accent.copy(alpha = 0.4f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Info,
                                disabledContentColor = if (isMyFinished) Accent else TextMuted
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Flag,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isMyFinished) "Финишировали" else "Личный финиш",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isMyFinished) {
                        val finClock = formatDurationClock(myTelemetry.activeDurationSec)
                        Text(
                            text = "Личный финиш зафиксирован ($finClock)",
                            style = MaterialTheme.typography.labelSmall,
                            color = Accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (isMarathon) {
                        Text(
                            text = "В марафоне паузы нет",
                            style = MaterialTheme.typography.labelSmall,
                            color = Purple,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (isMyPaused) {
                        Text(
                            text = "Вы на паузе — нажмите «Продолжить», чтобы возобновить зачёт",
                            style = MaterialTheme.typography.labelSmall,
                            color = Warning,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (uiState.betaMode) {
                // Переключатель Реальный GPS / Мок-GPS
                SegmentedPillRow(
                    options = listOf(
                        GeoMode.REAL_GPS to "Реальный GPS",
                        GeoMode.MOCK_SIMULATOR to "Мок-GPS"
                    ),
                    selected = uiState.geoMode,
                    onSelect = { mode ->
                        actions.onSelectGeoMode(mode)
                        if (mode == GeoMode.REAL_GPS &&
                            (!uiState.hasLocationPermission || !uiState.hasActivityPermission || !uiState.hasNotificationPermission)
                        ) {
                            onRequestLocationPermission()
                        }
                    },
                    activeColor = Info
                )

                // Переключатель протокола v1/v2 + Вброс флеша (тест анти-чита)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SegmentedPillRow(
                        options = listOf(1 to "v1", 2 to "v2"),
                        selected = uiState.telemetrySchemaVersion,
                        onSelect = actions::onSelectSchemaVersion,
                        activeColor = Purple,
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedButton(
                        onClick = actions::onSendFlashCheatTest,
                        enabled = room.status == RoomStatus.TRAINING,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Вброс флеша",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Блок управления владельца: Старт/Финиш тренировки и интервал тика
            if (isOwner) {
                SyncDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (room.status) {
                        RoomStatus.WAITING -> {
                            Button(
                                onClick = actions::onStartWorkout,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = Color(0xFF04210E)
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Старт тренировки", fontWeight = FontWeight.Bold)
                            }
                        }
                        RoomStatus.TRAINING -> {
                            Button(
                                onClick = actions::onFinishWorkout,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Warning,
                                    contentColor = Color(0xFF231502)
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Финиш тренировки", fontWeight = FontWeight.Bold)
                            }
                        }
                        RoomStatus.FINISHED -> {
                            Text(
                                text = "Тренировка завершена",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Интервал рассылки тика",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    SegmentedPillRow(
                        options = listOf(1 to "1с", 2 to "2с", 5 to "5с", 10 to "10с"),
                        selected = room.broadcastIntervalSec,
                        onSelect = actions::onUpdateBroadcastInterval,
                        activeColor = Accent
                    )
                }
            }
        }
    }
}

@Composable
private fun RoomChatTab(
    messages: List<ChatMessageData>,
    currentUserId: Long?,
    onSend: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun sendNow() {
        val clean = draft.trim()
        if (clean.isNotEmpty()) {
            onSend(clean)
            draft = ""
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Сообщений пока нет. Подбодрите команду перед стартом!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val isMine = msg.senderId == currentUserId
                    ChatMessageBubble(message = msg, isMine = isMine)
                }
            }
        }

        SyncDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgSurface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Написать сообщение...") },
                singleLine = true,
                colors = syncTextFieldColors(),
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendNow() }),
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (draft.isNotBlank()) Accent else BgSurfaceAlt
            ) {
                IconButton(
                    onClick = { sendNow() },
                    enabled = draft.isNotBlank()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Отправить",
                        tint = if (draft.isNotBlank()) Color(0xFF04210E) else TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChatMessageData,
    isMine: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isMine) {
            AvatarCircle(
                name = message.effectiveSenderName(),
                colorHex = message.senderAvatarColor,
                size = 32.dp
            )
            Spacer(modifier = Modifier.width(8.dp))
        }

        Surface(
            shape = RoundedCornerShape(
                topStart = if (isMine) 14.dp else 4.dp,
                topEnd = if (isMine) 4.dp else 14.dp,
                bottomStart = 14.dp,
                bottomEnd = 14.dp
            ),
            color = if (isMine) Color(0xFF143225) else BgSurface,
            border = BorderStroke(
                1.dp,
                if (isMine) Accent.copy(alpha = 0.45f) else BorderColor
            ),
            modifier = Modifier.fillMaxWidth(0.84f)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isMine) "Вы" else message.effectiveSenderName(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMine) Accent else Info,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!message.createdAt.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatShortTime(message.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun RoomParticipantsTab(
    room: RoomData,
    friends: List<FriendData>,
    currentUserId: Long?,
    isOwner: Boolean,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    var goalDraft by rememberSaveable(room.id) { mutableStateOf(room.goal.orEmpty()) }
    var goalTypeDraft by rememberSaveable(room.id) { mutableStateOf(room.goalType) }
    var goalValueDraft by rememberSaveable(room.id) {
        mutableStateOf(formatGoalValueForInput(room.goalType, room.goalValue))
    }
    var goalError by rememberSaveable(room.id) { mutableStateOf<String?>(null) }
    var showInviteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(room.goal, room.goalType, room.goalValue) {
        goalDraft = room.goal.orEmpty()
        goalTypeDraft = room.goalType
        goalValueDraft = formatGoalValueForInput(room.goalType, room.goalValue)
        goalError = null
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Панель настроек владельца (цель + закрытие входа)
        if (isOwner) {
            item(key = "owner_settings") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = BgSurface,
                    border = BorderStroke(1.dp, BorderColor)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Управление комнатой",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )

                        OutlinedTextField(
                            value = goalDraft,
                            onValueChange = { goalDraft = it },
                            label = { Text("Описание цели") },
                            placeholder = { Text("Например, 5 км ровным темпом") },
                            singleLine = true,
                            colors = syncTextFieldColors(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        GoalTypeChipRow(
                            selected = goalTypeDraft,
                            onSelect = { selectedType ->
                                if (goalTypeDraft != selectedType) {
                                    goalTypeDraft = selectedType
                                    goalError = null
                                    goalValueDraft = when (selectedType) {
                                        GoalType.DISTANCE_METERS -> "3000"
                                        GoalType.DURATION_SEC -> "30"
                                        GoalType.CALORIES -> "300"
                                        else -> ""
                                    }
                                }
                            }
                        )

                        if (goalTypeDraft != GoalType.NONE && goalTypeDraft != GoalType.GEO_POINT) {
                            val (valLabel, valPlaceholder) = when (goalTypeDraft) {
                                GoalType.DISTANCE_METERS -> "Дистанция (м)" to "3000"
                                GoalType.DURATION_SEC -> "Время (мин)" to "30"
                                GoalType.CALORIES -> "Калории (ккал)" to "300"
                                else -> "Значение цели" to ""
                            }

                            OutlinedTextField(
                                value = goalValueDraft,
                                onValueChange = { raw ->
                                    val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                                    if (filtered.length <= 8) {
                                        goalValueDraft = filtered
                                        goalError = null
                                    }
                                },
                                label = { Text(valLabel) },
                                placeholder = { Text(valPlaceholder) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Done
                                ),
                                colors = syncTextFieldColors(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (goalError != null) {
                            Text(
                                text = goalError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = Danger
                            )
                        }

                        Button(
                            onClick = {
                                val computedValue: Double? = when (goalTypeDraft) {
                                    GoalType.NONE, GoalType.GEO_POINT -> null
                                    else -> {
                                        val parsed = goalValueDraft
                                            .replace(',', '.')
                                            .trim()
                                            .toDoubleOrNull()
                                        if (parsed == null || parsed <= 0.0) {
                                            goalError = "Укажите положительное значение цели"
                                            return@Button
                                        }
                                        if (goalTypeDraft == GoalType.DURATION_SEC) {
                                            parsed * 60.0
                                        } else {
                                            parsed
                                        }
                                    }
                                }
                                goalError = null
                                actions.onUpdateGoal(
                                    goal = goalDraft.trim(),
                                    goalType = goalTypeDraft,
                                    goalValue = computedValue
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = Color(0xFF04210E)
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Сохранить цель", fontWeight = FontWeight.Bold)
                        }

                        SyncDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Закрыть вход в комнату",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Новые участники не смогут войти по коду",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Switch(
                                checked = room.entryClosed,
                                onCheckedChange = actions::onToggleEntryClosed,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Warning,
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = BgSurfaceAlt
                                )
                            )
                        }
                    }
                }
            }
        }

        // Кнопка приглашения друга
        item(key = "invite_friend_btn") {
            OutlinedButton(
                onClick = { showInviteDialog = true },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Info.copy(alpha = 0.6f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Пригласить друга в комнату", fontWeight = FontWeight.SemiBold)
            }
        }

        // Список участников
        item(key = "participants_title") {
            Text(
                text = "Участники (${room.participants.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondary
            )
        }

        items(room.participants, key = { "member_${it.id}" }) { member ->
            val isMemberOwner = member.id == room.ownerId
            val isMe = member.id == currentUserId

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = BgSurface,
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarCircle(
                            name = member.effectiveName(),
                            colorHex = member.avatarColor,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = member.effectiveName(),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${member.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        if (isMemberOwner) {
                            StatusPill(
                                text = "Владелец",
                                color = Purple,
                                backgroundColor = PurpleSoft
                            )
                        }
                        if (isMe) {
                            StatusPill(
                                text = "Вы",
                                color = Info,
                                backgroundColor = InfoSoft
                            )
                        }
                    }

                    // Кнопки модерации для владельца
                    if (isOwner && !isMe) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { actions.onTransferOwner(member.id) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Purple.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Purple),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Права", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { actions.onKickUser(member.id) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Warning.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Кик", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { actions.onBanUser(member.id) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Danger.copy(alpha = 0.55f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Бан", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // Недавно вышли
        if (room.recentlyLeftUsers.isNotEmpty()) {
            item(key = "recently_left_title") {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Недавно вышли (${room.recentlyLeftUsers.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = Warning
                )
            }
            items(room.recentlyLeftUsers, key = { "left_${it.id}" }) { member ->
                ModerationMemberRow(
                    member = member,
                    actionLabel = if (isOwner) "Забанить" else null,
                    actionColor = Danger,
                    onAction = { actions.onBanUser(member.id) }
                )
            }
        }

        // Заблокированные
        if (room.bannedUsers.isNotEmpty()) {
            item(key = "banned_title") {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Заблокированные (${room.bannedUsers.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = Danger
                )
            }
            items(room.bannedUsers, key = { "banned_${it.id}" }) { member ->
                ModerationMemberRow(
                    member = member,
                    actionLabel = if (isOwner) "Разбанить" else null,
                    actionColor = Accent,
                    onAction = { actions.onUnbanUser(member.id) }
                )
            }
        }
    }

    if (showInviteDialog) {
        InviteFriendDialog(
            friends = friends.filter { friend -> room.participants.none { it.id == friend.userId } },
            onInvite = { friendId ->
                actions.onInviteFriendToRoom(friendId)
                showInviteDialog = false
            },
            onDismiss = { showInviteDialog = false }
        )
    }
}

@Composable
private fun ModerationMemberRow(
    member: RoomMember,
    actionLabel: String?,
    actionColor: Color,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AvatarCircle(
                name = member.effectiveName(),
                colorHex = member.avatarColor,
                size = 34.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = member.effectiveName(),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "@${member.username}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
            if (actionLabel != null) {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, actionColor.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = actionColor),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun InviteFriendDialog(
    friends: List<FriendData>,
    onInvite: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Пригласить друга") },
        text = {
            if (friends.isEmpty()) {
                Text("Все ваши друзья уже в комнате или список друзей пока пуст.")
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    friends.forEach { friend ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = BgSurfaceAlt,
                            border = BorderStroke(1.dp, BorderColor)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AvatarCircle(
                                    name = friend.effectiveName(),
                                    colorHex = friend.avatarColor,
                                    size = 32.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = friend.effectiveName(),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "@${friend.username}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                                TextButton(onClick = { onInvite(friend.userId) }) {
                                    Text("Позвать", color = Accent, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть", color = TextSecondary)
            }
        }
    )
}

private fun parseIsoTimestampMs(raw: String?): Long? {
    val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { Instant.parse(clean).toEpochMilli() }
        .recoverCatching { OffsetDateTime.parse(clean).toInstant().toEpochMilli() }
        .recoverCatching { LocalDateTime.parse(clean).toInstant(ZoneOffset.UTC).toEpochMilli() }
        .getOrNull()
}

private fun formatShortTime(raw: String): String {
    val tIdx = raw.indexOf('T')
    return if (tIdx >= 0 && raw.length >= tIdx + 6) {
        raw.substring(tIdx + 1, tIdx + 6)
    } else {
        raw.takeLast(5)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 844)
@Composable
private fun ActiveRoomScreenPreview() {
    val sampleRoom = RoomData(
        id = 10L,
        title = "Вечерний темповый забег",
        inviteCode = "PUB-5KFAST",
        status = RoomStatus.TRAINING,
        goal = "5 км • держать темп 5:10",
        roomMode = RoomMode.MARATHON,
        goalType = GoalType.DISTANCE_METERS,
        goalValue = 3000.0,
        isPublic = true,
        broadcastIntervalSec = 2,
        startedAt = "2026-12-17T22:30:00Z",
        ownerId = 1L,
        ownerUsername = "alex_runner",
        participants = listOf(
            RoomMember(1L, "alex_runner", "Алексей", "#22C55E"),
            RoomMember(2L, "kate_fast", "Катя Смирнова", "#F59E0B"),
            RoomMember(3L, "igor_pace", "Игорь", "#38BDF8")
        )
    )

    val sampleSnapshot = RoomTelemetrySnapshot(
        roomId = 10L,
        serverTimeMs = 1_700_000_000_000L,
        broadcastIntervalSec = 2,
        roomStatus = "TRAINING",
        roomMode = RoomMode.MARATHON,
        goalType = GoalType.DISTANCE_METERS,
        goalValue = 3000.0,
        startedAtMs = System.currentTimeMillis() - 745_000L,
        participants = listOf(
            ParticipantTelemetry(
                userId = 2L,
                username = "kate_fast",
                displayName = "Катя Смирнова",
                avatarColor = "#F59E0B",
                hasPosition = true,
                totalDistanceMeters = 3010.0,
                currentSpeedMps = 3.5f,
                lastHeartRate = 164,
                elevationGainMeters = 45.0,
                elevationLossMeters = 20.0,
                caloriesBurned = 212.0,
                totalSteps = 2910,
                cadenceSpm = 174,
                personalFinished = true,
                activeDurationSec = 740L,
                finishReason = "GOAL_REACHED",
                weatherTempC = 6.0f,
                weatherWindMps = 3.2f,
                weatherSummary = "Ясно",
                track = listOf(
                    TrackPoint(55.7510, 37.6170, 1L),
                    TrackPoint(55.7518, 37.6179, 2L),
                    TrackPoint(55.7524, 37.6192, 3L),
                    TrackPoint(55.7519, 37.6203, 4L)
                )
            ),
            ParticipantTelemetry(
                userId = 1L,
                username = "alex_runner",
                displayName = "Алексей",
                avatarColor = "#22C55E",
                hasPosition = true,
                totalDistanceMeters = 1820.0,
                currentSpeedMps = 3.1f,
                lastHeartRate = 152,
                elevationGainMeters = 28.0,
                elevationLossMeters = 15.0,
                caloriesBurned = 142.0,
                totalSteps = 1850,
                cadenceSpm = 172,
                weatherTempC = 5.8f,
                weatherWindMps = 3.0f,
                weatherSummary = "Ясно",
                track = listOf(
                    TrackPoint(55.7510, 37.6170, 1L),
                    TrackPoint(55.7516, 37.6177, 2L),
                    TrackPoint(55.7521, 37.6184, 3L),
                    TrackPoint(55.7525, 37.6190, 4L)
                )
            ),
            ParticipantTelemetry(
                userId = 3L,
                username = "igor_pace",
                displayName = "Игорь",
                avatarColor = "#38BDF8",
                hasPosition = true,
                totalDistanceMeters = 1240.0,
                currentSpeedMps = 2.85f,
                lastHeartRate = 148,
                elevationGainMeters = 12.0,
                elevationLossMeters = 8.0,
                caloriesBurned = 98.0,
                totalSteps = 1290,
                cadenceSpm = 160,
                suspiciousActivity = true,
                rejectedPoints = 2,
                track = listOf(
                    TrackPoint(55.7510, 37.6170, 1L),
                    TrackPoint(55.7513, 37.6176, 2L),
                    TrackPoint(55.7517, 37.6181, 3L)
                )
            )
        )
    )

    SyncMateTheme {
        ActiveRoomScreen(
            room = sampleRoom,
            uiState = SyncMateUiState(
                session = UserSession("a", "r", userId = 1L, username = "alex_runner"),
                currentRoom = sampleRoom,
                wsConnected = true,
                daemonRunning = true,
                telemetrySnapshot = sampleSnapshot,
                geoMode = GeoMode.MOCK_SIMULATOR,
                trackingActive = true,
                telemetrySchemaVersion = 2,
                gpsStatusText = "Мок-GPS активен • 2с"
            ),
            actions = PreviewNoOpActions,
            onRequestLocationPermission = {}
        )
    }
}
