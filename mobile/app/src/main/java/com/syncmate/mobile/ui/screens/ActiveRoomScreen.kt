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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.ChatMessageData
import com.syncmate.mobile.model.FailedChatMessage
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
import com.syncmate.mobile.ui.components.computePersonalElapsedSec
import com.syncmate.mobile.ui.components.formatDistance
import com.syncmate.mobile.ui.components.formatDurationClock
import com.syncmate.mobile.ui.components.formatGoalValueForInput
import com.syncmate.mobile.ui.components.formatPace
import com.syncmate.mobile.ui.components.formatPaceValue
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
    var showFinishAllConfirm by rememberSaveable(room.id) { mutableStateOf(false) }
    var showTechDetails by rememberSaveable(room.id) { mutableStateOf(false) }
    val currentUserId = uiState.session?.userId
    val isOwner = room.isOwner(currentUserId)

    // W5: Always derive participant roster from room.participants and join snapshot telemetry by userId
    val participants = remember(uiState.telemetrySnapshot, room.participants) {
        val snapById = uiState.telemetrySnapshot?.participants.orEmpty().associateBy { it.userId }
        if (room.participants.isNotEmpty()) {
            room.participants.map { member ->
                snapById[member.id]?.copy(
                    username = member.username,
                    displayName = member.displayName ?: snapById[member.id]?.displayName,
                    avatarColor = member.avatarColor
                ) ?: ParticipantTelemetry(
                    userId = member.id,
                    username = member.username,
                    displayName = member.displayName,
                    avatarColor = member.avatarColor,
                    hasPosition = false
                )
            }.sortedWith(compareByDescending<ParticipantTelemetry> { it.totalDistanceMeters }.thenBy { it.userId })
        } else {
            uiState.telemetrySnapshot?.participants.orEmpty()
                .sortedWith(compareByDescending<ParticipantTelemetry> { it.totalDistanceMeters }.thenBy { it.userId })
        }
    }

    val myTelemetry = remember(participants, currentUserId) {
        participants.firstOrNull { it.userId == currentUserId }
    }
    val isMyPaused = myTelemetry?.isPaused == true
    val isMyFinished = myTelemetry?.personalFinished == true
    val isMarathon = room.roomMode == RoomMode.MARATHON ||
        uiState.telemetrySnapshot?.roomMode == RoomMode.MARATHON
    val activeRunnersCount = remember(participants) { participants.count { !it.personalFinished } }

    // M1: Auto-start GPS at ActiveRoomScreen level (independent of selected tab — works even from Chat!)
    LaunchedEffect(
        uiState.betaMode,
        room.id,
        room.status,
        isMyPaused,
        isMyFinished,
        uiState.hasLocationPermission,
        uiState.manualTrackingStopped,
        uiState.leavingRoom
    ) {
        if (!uiState.betaMode &&
            !uiState.leavingRoom &&
            room.status == RoomStatus.TRAINING &&
            !isMyPaused &&
            !isMyFinished &&
            !uiState.trackingActive &&
            !uiState.manualTrackingStopped &&
            uiState.hasLocationPermission
        ) {
            actions.onAutoStartTracking()
        }
    }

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
        // D1/D2: Compact single-row header with recording status, refresh, and owner/room overflow menu
        ActiveRoomHeader(
            room = room,
            uiState = uiState,
            isOwner = isOwner,
            isMyPaused = isMyPaused,
            isMyFinished = isMyFinished,
            activeRunnersCount = activeRunnersCount,
            onRefresh = actions::onRefreshRoom,
            onLeave = actions::onLeaveRoom,
            onRequestFinishAll = { showFinishAllConfirm = true },
            onOpenMembersTab = { selectedTab = 2 },
            onOpenTechDetails = { showTechDetails = true }
        )

        // D1: Pinned personal metrics (Time, Distance, Pace) + separated GPS & connection status above tabs
        PinnedPersonalMetricsBar(
            room = room,
            uiState = uiState,
            myTelemetry = myTelemetry,
            isMyPaused = isMyPaused,
            isMyFinished = isMyFinished,
            onRequestLocationPermission = onRequestLocationPermission,
            onRetryGps = { actions.onToggleTracking(true) }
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
                participants = participants,
                myTelemetry = myTelemetry,
                uiState = uiState,
                isOwner = isOwner,
                currentUserId = currentUserId,
                actions = actions,
                onRequestLocationPermission = onRequestLocationPermission,
                modifier = Modifier.weight(1f)
            )
            1 -> RoomChatTab(
                messages = uiState.chatMessages,
                failedMessages = uiState.failedChatMessages,
                currentUserId = currentUserId,
                onSend = actions::onSendChatMessage,
                onRetry = actions::onRetryChatMessage,
                onDismissFailed = actions::onDismissFailedChatMessage,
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

        // D1/D2: Persistent bottom action bar across ALL tabs (including Chat) above bottom nav
        PersonalBottomActionBar(
            room = room,
            uiState = uiState,
            isOwner = isOwner,
            isMarathon = isMarathon,
            isMyPaused = isMyPaused,
            isMyFinished = isMyFinished,
            myTelemetry = myTelemetry,
            actions = actions
        )
    }

    // D2: Explicit confirmation dialog before finishing workout for everyone
    if (showFinishAllConfirm) {
        AlertDialog(
            onDismissRequest = { showFinishAllConfirm = false },
            containerColor = BgSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Завершить для всех?") },
            text = {
                Text(
                    if (activeRunnersCount > 0) {
                        "Сейчас ещё продолжают тренировку: $activeRunnersCount чел. Запись остановится у всех участников, итоги будут сохранены."
                    } else {
                        "Все участники уже финишировали. Завершить комнату и сохранить итоги?"
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinishAllConfirm = false
                        actions.onFinishWorkout()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Warning,
                        contentColor = Color(0xFF231502)
                    )
                ) {
                    Text("Завершить для всех", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinishAllConfirm = false }) {
                    Text("Отмена", color = TextSecondary)
                }
            }
        )
    }

    // D1: Technical details moved out of running header into details dialog
    if (showTechDetails) {
        val clipboard = LocalClipboardManager.current
        val snapshot = uiState.telemetrySnapshot
        val effectiveGoalType = if (room.goalType != GoalType.NONE) room.goalType else snapshot?.goalType ?: GoalType.NONE
        val effectiveGoalValue = if (room.goalType != GoalType.NONE) room.goalValue else snapshot?.goalValue?.takeIf { it > 0.0 }
        val goalLabel = formatStructuredGoal(effectiveGoalType, effectiveGoalValue)
        AlertDialog(
            onDismissRequest = { showTechDetails = false },
            containerColor = BgSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Подробности тренировки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Код комнаты: ${room.inviteCode}", color = Info, fontWeight = FontWeight.SemiBold)
                    if (!room.goal.isNullOrBlank()) Text("Описание цели: ${room.goal}")
                    if (goalLabel != null) Text(goalLabel, color = Info)
                    Text("Режим: ${if (isMarathon) "Марафон (без пауз)" else "Обычный (с паузами)"}")
                    Text("Активность: ${room.activityType.labelRu}")
                    Text("WebSocket: ${if (uiState.wsConnected) "Онлайн" else "Оффлайн"}")
                    Text("Фоновая служба GPS: ${if (uiState.daemonRunning) "Активна" else "Остановлена"}")
                    Text("Интервал рассылки: ${room.broadcastIntervalSec}с • Протокол v${uiState.telemetrySchemaVersion}")
                    Text("Шагомер: ${uiState.localStepsCount} шагов")
                    if (uiState.offlineGpsPoints > 0) {
                        Text("Точек в очереди на отправку: ${uiState.offlineGpsPoints}", color = Warning)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(room.inviteCode))
                    showTechDetails = false
                }) {
                    Text("Копировать код", color = Accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTechDetails = false }) {
                    Text("Закрыть", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ActiveRoomHeader(
    room: RoomData,
    uiState: SyncMateUiState,
    isOwner: Boolean,
    isMyPaused: Boolean,
    isMyFinished: Boolean,
    activeRunnersCount: Int,
    onRefresh: () -> Unit,
    onLeave: () -> Unit,
    onRequestFinishAll: () -> Unit,
    onOpenMembersTab: () -> Unit,
    onOpenTechDetails: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var menuExpanded by remember { mutableStateOf(false) }

    val (stateLabel, stateColor) = when {
        uiState.leavingRoom -> "Выходим..." to Warning
        room.status == RoomStatus.FINISHED -> "Завершена" to TextSecondary
        isMyFinished -> "Финиш" to Accent
        uiState.finishPendingUpload -> "Ожидает отправки" to Warning
        isMyPaused -> "На паузе" to Warning
        room.status == RoomStatus.TRAINING && uiState.trackingActive -> "Запись" to Accent
        room.status == RoomStatus.TRAINING -> "Тренировка" to Info
        else -> "Ожидание" to Warning
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = BgSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = room.title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            StatusPill(text = stateLabel, color = stateColor)

            IconButton(
                onClick = onRefresh,
                enabled = !uiState.leavingRoom,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Обновить комнату",
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = !uiState.leavingRoom,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Меню комнаты",
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = BgSurfaceAlt
                ) {
                    DropdownMenuItem(
                        text = { Text("Копировать код: ${room.inviteCode}", color = Info) },
                        onClick = {
                            menuExpanded = false
                            clipboard.setText(AnnotatedString(room.inviteCode))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Подробности связи и GPS", color = TextPrimary) },
                        onClick = {
                            menuExpanded = false
                            onOpenTechDetails()
                        }
                    )
                    if (isOwner) {
                        if (room.status == RoomStatus.TRAINING) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Завершить для всех ($activeRunnersCount)",
                                        color = Warning,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRequestFinishAll()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Передать права и участники", color = TextPrimary) },
                            onClick = {
                                menuExpanded = false
                                onOpenMembersTab()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (uiState.leavingRoom) "Выходим..." else "Выйти из комнаты",
                                color = Danger,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        enabled = !uiState.leavingRoom,
                        onClick = {
                            menuExpanded = false
                            onLeave()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PinnedPersonalMetricsBar(
    room: RoomData,
    uiState: SyncMateUiState,
    myTelemetry: ParticipantTelemetry?,
    isMyPaused: Boolean,
    isMyFinished: Boolean,
    onRequestLocationPermission: () -> Unit,
    onRetryGps: () -> Unit
) {
    val snapshot = uiState.telemetrySnapshot
    val snapshotReceivedAtMs = remember(snapshot) { System.currentTimeMillis() }
    var nowMs by remember(room.id) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(room.status, isMyPaused, isMyFinished, snapshotReceivedAtMs) {
        nowMs = System.currentTimeMillis()
        if (room.status == RoomStatus.TRAINING) {
            while (true) {
                delay(1000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val groupElapsedSeconds = remember(room.status, room.startedAt, room.finishedAt, snapshot?.startedAtMs, snapshot?.finishedAtMs, nowMs) {
        val startMs = snapshot?.startedAtMs?.takeIf { it > 0L } ?: parseIsoTimestampMs(room.startedAt)
        when (room.status) {
            RoomStatus.TRAINING -> {
                val baseStartMs = startMs ?: nowMs
                ((nowMs - baseStartMs) / 1000L).coerceAtLeast(0L)
            }
            RoomStatus.FINISHED -> {
                val endMs = snapshot?.finishedAtMs?.takeIf { it > 0L } ?: parseIsoTimestampMs(room.finishedAt)
                if (startMs != null && endMs != null && endMs >= startMs) (endMs - startMs) / 1000L else 0L
            }
            RoomStatus.WAITING -> 0L
        }
    }

    val isFinishFrozen = uiState.finishPendingUpload || uiState.personalFinishFailed
    val frozenNowMs = remember(room.id, isFinishFrozen) {
        if (isFinishFrozen) nowMs else 0L
    }
    val personalElapsedSeconds = computePersonalElapsedSec(
        roomStatus = room.status,
        myTelemetry = myTelemetry,
        snapshotReceivedAtMs = snapshotReceivedAtMs,
        nowMs = if (isFinishFrozen && frozenNowMs > 0L) frozenNowMs else nowMs,
        freezeClock = isFinishFrozen && frozenNowMs == 0L
    )
    val displayTime = formatDurationClock(personalElapsedSeconds)
    val displayDist = formatDistance(myTelemetry?.totalDistanceMeters ?: 0.0)
    val speedMps = myTelemetry?.currentSpeedMps ?: 0f
    val displayPaceOrSpeed = if (room.activityType == ActivityType.CYCLING) {
        String.format(java.util.Locale.US, "%.1f", speedMps * 3.6f)
    } else {
        formatPaceValue(speedMps)
    }
    val speedTileLabel = if (room.activityType == ActivityType.CYCLING) "Скорость, км/ч" else "Темп, мин/км"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = BgSurfaceAlt
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PersonalMetricTile("Моё время", displayTime, Modifier.weight(1f))
                PersonalMetricTile("Дистанция", displayDist, Modifier.weight(1f))
                PersonalMetricTile(speedTileLabel, displayPaceOrSpeed, Modifier.weight(1f))
            }

            // Separate GPS quality from server/queue connection state (D1)
            val gpsLine = when {
                uiState.finishPendingUpload -> "Финиш ожидает отправки · запись остановлена"
                uiState.personalFinishFailed -> "Финиш не подтверждён · запись остановлена"
                isMyFinished -> "Личный финиш зафиксирован"
                isMyPaused -> "Пауза · GPS приостановлен"
                else -> uiState.gpsStatusText
            }
            val groupClockPart = if (room.status != RoomStatus.WAITING) {
                val prefix = if (room.status == RoomStatus.FINISHED) "Итог группы" else "Группа"
                "$prefix ${formatDurationClock(groupElapsedSeconds)}"
            } else {
                null
            }
            val connectionLine = when {
                uiState.offlineGpsPoints > 0 -> "Нет ответа сервера · ${uiState.offlineGpsPoints} в очереди"
                !uiState.wsConnected -> "Нет живого канала · обновление по HTTP"
                else -> null
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (groupClockPart != null) "$groupClockPart · $gpsLine" else gpsLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            uiState.finishPendingUpload || uiState.personalFinishFailed || uiState.autoStartFailed -> Warning
                            isMyFinished -> Accent
                            isMyPaused -> Warning
                            uiState.trackingActive -> Accent
                            else -> TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (connectionLine != null) {
                        Text(
                            text = connectionLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = Warning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!uiState.hasLocationPermission && !uiState.betaMode && room.status != RoomStatus.FINISHED && !isMyFinished && !uiState.finishPendingUpload) {
                    OutlinedButton(
                        onClick = onRequestLocationPermission,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text("Разрешить GPS", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                } else if (room.status == RoomStatus.TRAINING &&
                    !isMyPaused &&
                    !isMyFinished &&
                    !uiState.finishPendingUpload &&
                    !uiState.trackingActive &&
                    (uiState.autoStartFailed || uiState.manualTrackingStopped || uiState.personalFinishFailed)
                ) {
                    Button(
                        onClick = onRetryGps,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF04210E)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text(
                            text = if (uiState.autoStartFailed) "Повторить GPS" else "Старт GPS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
    SyncDivider()
}

@Composable
private fun PersonalMetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PersonalBottomActionBar(
    room: RoomData,
    uiState: SyncMateUiState,
    isOwner: Boolean,
    isMarathon: Boolean,
    isMyPaused: Boolean,
    isMyFinished: Boolean,
    myTelemetry: ParticipantTelemetry?,
    actions: SyncMateActions
) {
    if (room.status == RoomStatus.FINISHED) return
    if (room.status == RoomStatus.WAITING && !isOwner) return

    SyncDivider()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = BgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (room.status == RoomStatus.WAITING && isOwner) {
                Button(
                    onClick = actions::onStartWorkout,
                    enabled = !uiState.isLoading && !uiState.leavingRoom,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Color(0xFF04210E)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Начать тренировку", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            } else if (room.status == RoomStatus.TRAINING) {
                if (isMyFinished) {
                    val finClock = formatDurationClock(myTelemetry?.activeDurationSec ?: 0L)
                    Text(
                        text = "Личный финиш зафиксирован ($finClock)",
                        style = MaterialTheme.typography.bodySmall,
                        color = Accent,
                        fontWeight = FontWeight.SemiBold
                    )
                } else if (uiState.finishPendingUpload) {
                    OutlinedButton(
                        onClick = actions::onFinishPersonal,
                        enabled = !uiState.isLoading && !uiState.leavingRoom,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.75f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.offlineGpsPoints > 0) {
                                "Повторить финиш (${uiState.offlineGpsPoints} в очереди)"
                            } else {
                                "Повторить финиш"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val pauseEnabled = !isMarathon && !isMyFinished && !uiState.finishPendingUpload && !uiState.isLoading && !uiState.leavingRoom
                        if (isMyPaused) {
                            Button(
                                onClick = actions::onResumePersonal,
                                enabled = pauseEnabled,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = Color(0xFF04210E)
                                ),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Продолжить", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        } else {
                            Button(
                                onClick = actions::onPausePersonal,
                                enabled = pauseEnabled,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (pauseEnabled) Warning else BgSurfaceAlt,
                                    contentColor = if (pauseEnabled) Color(0xFF231502) else TextSecondary,
                                    disabledContainerColor = BgSurfaceAlt,
                                    disabledContentColor = TextSecondary
                                ),
                                modifier = Modifier
                                    .weight(1.1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(imageVector = Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Пауза", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }

                        OutlinedButton(
                            onClick = actions::onFinishPersonal,
                            enabled = !isMyFinished && !uiState.isLoading && !uiState.leavingRoom,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Info.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1.1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (uiState.personalFinishFailed) "Повторить финиш" else "Мой финиш",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (isMarathon) {
                        Text(
                            text = "В режиме марафона личная пауза недоступна — идёт непрерывный зачёт.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Purple
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrajectoriesTab(
    room: RoomData,
    participants: List<ParticipantTelemetry>,
    myTelemetry: ParticipantTelemetry?,
    uiState: SyncMateUiState,
    isOwner: Boolean,
    currentUserId: Long?,
    actions: SyncMateActions,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myDistanceMeters = myTelemetry?.totalDistanceMeters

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
            // Beta tools & owner tick settings (personal metrics & pause are pinned above/below!)
            if (uiState.betaMode || isOwner || (uiState.geoMode == GeoMode.REAL_GPS && !uiState.hasActivityPermission)) {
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
                        text = "Тик ${room.broadcastIntervalSec}с",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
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
                            showHeartRate = uiState.betaMode,
                            activityType = room.activityType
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
                                    showHeartRate = uiState.betaMode,
                                    activityType = room.activityType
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
            if (uiState.geoMode == GeoMode.REAL_GPS && !uiState.hasActivityPermission) {
                StatusPill(
                    text = "Шагомер: нужен доступ • Разрешить",
                    color = Warning,
                    backgroundColor = WarningSoft,
                    modifier = Modifier.clickable { onRequestLocationPermission() }
                )
            }

            if (uiState.betaMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Бета-управление GPS",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = uiState.gpsStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.trackingActive) Accent else TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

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
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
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
                }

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
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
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

            // Настройка интервала рассылки владельца (групповой финиш перенесён в меню владельца — D2)
            if (isOwner) {
                if (uiState.betaMode) SyncDivider()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Интервал рассылки тика (владелец)",
                        style = MaterialTheme.typography.labelMedium,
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
    failedMessages: List<FailedChatMessage>,
    currentUserId: Long?,
    onSend: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDismissFailed: (String) -> Unit,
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

        // W3: Preserve failed outgoing messages next to Retry without overwriting the next draft
        if (failedMessages.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgSurface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                failedMessages.forEach { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = DangerSoft,
                        border = BorderStroke(1.dp, Danger.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Не отправлено: ${item.error}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Danger,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { onRetry(item.localId) },
                                enabled = !item.retrying
                            ) {
                                Text(
                                    text = if (item.retrying) "..." else "Повторить",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(
                                onClick = { onDismissFailed(item.localId) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Удалить неотправленное",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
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
                    enabled = draft.isNotBlank(),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Отправить",
                        tint = if (draft.isNotBlank()) Color(0xFF04210E) else TextSecondary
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
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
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
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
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
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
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
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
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
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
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
