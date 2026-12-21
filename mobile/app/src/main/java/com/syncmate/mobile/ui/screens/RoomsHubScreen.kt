package com.syncmate.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.RoomData
import com.syncmate.mobile.model.RoomInviteData
import com.syncmate.mobile.model.RoomMember
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.ui.components.GoalTypeChipRow
import com.syncmate.mobile.ui.components.PreviewNoOpActions
import com.syncmate.mobile.ui.components.SegmentedPillRow
import com.syncmate.mobile.ui.components.StatusPill
import com.syncmate.mobile.ui.components.SyncDivider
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

@Composable
fun RoomsHubScreen(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Открытые", "Создать", "По коду")

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgApp)
    ) {
        // Баннер входящих приглашений (если есть)
        if (uiState.incomingInvites.isNotEmpty()) {
            IncomingInvitesBanner(
                invites = uiState.incomingInvites,
                onAccept = actions::onAcceptRoomInvite,
                onDecline = actions::onDeclineRoomInvite,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        // Компактные вкладки хаба комнат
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
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }
        SyncDivider()

        when (selectedTab) {
            0 -> PublicRoomsTab(
                uiState = uiState,
                actions = actions,
                modifier = Modifier.weight(1f)
            )
            1 -> CreateRoomTab(
                isLoading = uiState.isLoading,
                onCreate = actions::onCreateRoom,
                modifier = Modifier.weight(1f)
            )
            else -> JoinByCodeTab(
                uiState = uiState,
                actions = actions,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun IncomingInvitesBanner(
    invites: List<RoomInviteData>,
    onAccept: (Long) -> Unit,
    onDecline: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val first = invites.first()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF1A1830),
        border = BorderStroke(1.dp, Purple.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    tint = Purple,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (invites.size == 1) {
                        "Приглашение в комнату"
                    } else {
                        "Входящие приглашения (${invites.size})"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = Purple,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    text = first.inviteCode,
                    color = Info,
                    backgroundColor = InfoSoft
                )
            }

            Text(
                text = "${first.effectiveSenderName()} зовёт в «${first.roomTitle}»",
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onAccept(first.id) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Color(0xFF04210E)
                    ),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Принять", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { onDecline(first.id) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Отклонить")
                }
            }
        }
    }
}

@Composable
private fun PublicRoomsTab(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf(uiState.publicSearchQuery) }

    Column(modifier = modifier.fillMaxSize()) {
        // Строка поиска
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Поиск открытых комнат...") },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = TextSecondary
                    )
                },
                colors = syncTextFieldColors(),
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { actions.onLoadPublicRooms(0, searchQuery.trim()) }
                ),
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = BgSurface,
                border = BorderStroke(1.dp, BorderColor)
            ) {
                IconButton(
                    onClick = { actions.onLoadPublicRooms(0, searchQuery.trim()) }
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Обновить список",
                        tint = Accent
                    )
                }
            }
        }

        // Список открытых комнат
        if (uiState.publicRooms.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Открытые комнаты не найдены",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Попробуйте изменить запрос или создайте свою тренировку во вкладке «Создать».",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(uiState.publicRooms, key = { it.id }) { room ->
                    PublicRoomCard(
                        room = room,
                        onJoin = { actions.onJoinRoom(room.inviteCode) }
                    )
                }
            }
        }

        // Пагинация
        SyncDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgSurface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = {
                    val prev = (uiState.publicRoomsPage - 1).coerceAtLeast(0)
                    actions.onLoadPublicRooms(prev, searchQuery.trim())
                },
                enabled = uiState.publicRoomsPage > 0 && !uiState.isLoading,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderColor),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Назад")
            }

            val totalPages = uiState.publicRoomsTotalPages.coerceAtLeast(1)
            Text(
                text = "Стр. ${uiState.publicRoomsPage + 1} / $totalPages",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            OutlinedButton(
                onClick = {
                    actions.onLoadPublicRooms(uiState.publicRoomsPage + 1, searchQuery.trim())
                },
                enabled = uiState.publicRoomsHasNext && !uiState.isLoading,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderColor),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("Далее")
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PublicRoomCard(
    room: RoomData,
    onJoin: () -> Unit
) {
    val (statusText, statusColor) = roomStatusLabel(room.status)
    val membersCount = room.participants.size.takeIf { it > 0 } ?: room.participantUsernames.size
    val structuredGoal = formatStructuredGoal(room.goalType, room.goalValue)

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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = room.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(text = statusText, color = statusColor)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = room.activityType.labelRu,
                    color = Accent,
                    backgroundColor = AccentSoft
                )
                if (room.roomMode == RoomMode.MARATHON) {
                    StatusPill(
                        text = "Марафон",
                        color = Purple,
                        backgroundColor = PurpleSoft
                    )
                }
                if (structuredGoal != null) {
                    StatusPill(
                        text = structuredGoal,
                        color = Info,
                        backgroundColor = InfoSoft
                    )
                }
            }

            if (!room.goal.isNullOrBlank()) {
                Text(
                    text = "Цель: ${room.goal}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Организатор: ${room.ownerUsername} • Участников: $membersCount",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Код: ${room.inviteCode} • Тик ${room.broadcastIntervalSec}с",
                        style = MaterialTheme.typography.labelMedium,
                        color = Info,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                val canJoin = !room.entryClosed && room.status != RoomStatus.FINISHED
                Button(
                    onClick = onJoin,
                    enabled = canJoin,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Color(0xFF04210E)
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = when {
                            room.status == RoomStatus.FINISHED -> "Завершена"
                            room.entryClosed -> "Закрыто"
                            else -> "Войти"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateRoomTab(
    isLoading: Boolean,
    onCreate: (
        title: String,
        goal: String,
        isPublic: Boolean,
        broadcastIntervalSec: Int,
        roomMode: RoomMode,
        activityType: ActivityType,
        goalType: GoalType,
        goalValue: Double?
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var title by rememberSaveable { mutableStateOf("") }
    var goal by rememberSaveable { mutableStateOf("") }
    var isPublic by rememberSaveable { mutableStateOf(true) }
    var intervalSec by rememberSaveable { mutableIntStateOf(2) }
    var roomMode by rememberSaveable { mutableStateOf(RoomMode.NORMAL) }
    var activityType by rememberSaveable { mutableStateOf(ActivityType.RUNNING) }
    var goalType by rememberSaveable { mutableStateOf(GoalType.NONE) }
    var goalValueText by rememberSaveable { mutableStateOf("") }
    var validationError by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Новая тренировочная комната",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        validationError = null
                    },
                    label = { Text("Название комнаты") },
                    placeholder = { Text("Утренняя десятка в парке") },
                    singleLine = true,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    label = { Text("Описание цели (необязательно)") },
                    placeholder = { Text("5 км в темпе 5:30 мин/км") },
                    singleLine = false,
                    maxLines = 2,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // Выбор типа активности (Бег / Ходьба / Вело)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Тип активности",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    SegmentedPillRow(
                        options = listOf(
                            ActivityType.RUNNING to "Бег",
                            ActivityType.WALKING to "Ходьба",
                            ActivityType.CYCLING to "Вело"
                        ),
                        selected = activityType,
                        onSelect = { activityType = it }
                    )
                    Text(
                        text = when (activityType) {
                            ActivityType.RUNNING -> "Бег — темп в мин/км, шагомер и беговые калории"
                            ActivityType.WALKING -> "Ходьба — мягкий лимит скорости, шагомер и калории ходьбы"
                            ActivityType.CYCLING -> "Вело — скорость в км/ч, высокий лимит скорости без шагомера"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }

                // Выбор режима комнаты (Обычный / Марафон)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Режим комнаты",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    SegmentedPillRow(
                        options = listOf(
                            RoomMode.NORMAL to "Обычный",
                            RoomMode.MARATHON to "Марафон"
                        ),
                        selected = roomMode,
                        onSelect = { roomMode = it },
                        activeColor = if (roomMode == RoomMode.MARATHON) Purple else Accent
                    )
                    Text(
                        text = if (roomMode == RoomMode.MARATHON) {
                            "Марафон — без пауз, строгий непрерывный зачёт"
                        } else {
                            "Обычный — доступны личные паузы (Марафон — без пауз)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (roomMode == RoomMode.MARATHON) Purple else TextMuted
                    )
                }

                // Выбор реальной цели (чипы + числовое значение)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Автоматическая цель тренировки",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    GoalTypeChipRow(
                        selected = goalType,
                        onSelect = { selectedType ->
                            if (goalType != selectedType) {
                                goalType = selectedType
                                validationError = null
                                goalValueText = when (selectedType) {
                                    GoalType.DISTANCE_METERS -> "3000"
                                    GoalType.DURATION_SEC -> "30"
                                    GoalType.CALORIES -> "300"
                                    else -> ""
                                }
                            }
                        }
                    )

                    if (goalType != GoalType.NONE) {
                        val (fieldLabel, fieldPlaceholder, fieldHint) = when (goalType) {
                            GoalType.DISTANCE_METERS -> Triple(
                                "Дистанция (м)",
                                "3000",
                                "Например, 3000 м = 3.00 км"
                            )
                            GoalType.DURATION_SEC -> Triple(
                                "Время (мин)",
                                "30",
                                "Укажите минуты — автоматически переведётся в секунды"
                            )
                            GoalType.CALORIES -> Triple(
                                "Калории (ккал)",
                                "300",
                                "Целевой расход энергии за тренировку"
                            )
                            else -> Triple("Значение цели", "", "")
                        }

                        OutlinedTextField(
                            value = goalValueText,
                            onValueChange = { raw ->
                                val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                                if (filtered.length <= 8) {
                                    goalValueText = filtered
                                    validationError = null
                                }
                            },
                            label = { Text(fieldLabel) },
                            placeholder = { Text(fieldPlaceholder) },
                            supportingText = if (fieldHint.isNotEmpty()) {
                                { Text(fieldHint, color = TextMuted) }
                            } else {
                                null
                            },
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
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Доступ к комнате",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    SegmentedPillRow(
                        options = listOf(false to "Приватная", true to "Открытая"),
                        selected = isPublic,
                        onSelect = { isPublic = it },
                        activeColor = if (isPublic) Accent else Purple
                    )
                    Text(
                        text = if (isPublic) {
                            "Комната видна в общем списке и доступна по коду PUB-..."
                        } else {
                            "Вход только по инвайт-коду PRV-... или приглашению друга"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Частота рассылки траекторий",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    SegmentedPillRow(
                        options = listOf(1 to "1с", 2 to "2с", 5 to "5с", 10 to "10с"),
                        selected = intervalSec,
                        onSelect = { intervalSec = it },
                        activeColor = Info
                    )
                }

                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger
                    )
                }

                Button(
                    onClick = {
                        val cleanTitle = title.trim()
                        if (cleanTitle.length < 2) {
                            validationError = "Укажите название комнаты (минимум 2 символа)"
                            return@Button
                        }

                        val computedGoalValue: Double? = if (goalType == GoalType.NONE) {
                            null
                        } else {
                            val parsed = goalValueText.replace(',', '.').trim().toDoubleOrNull()
                            if (parsed == null || parsed <= 0.0) {
                                validationError = "Укажите корректное положительное значение цели"
                                return@Button
                            }
                            if (goalType == GoalType.DURATION_SEC) parsed * 60.0 else parsed
                        }

                        validationError = null
                        onCreate(
                            cleanTitle,
                            goal.trim(),
                            isPublic,
                            intervalSec,
                            roomMode,
                            activityType,
                            goalType,
                            computedGoalValue
                        )
                    },
                    enabled = !isLoading,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Color(0xFF04210E)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Создать", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JoinByCodeTab(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    var code by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Подключение по инвайт-коду",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                Text(
                    text = "Введите код вида PRV-XXXXXXXX (8 символов) или PUB-XXXXXX (6 символов), чтобы посмотреть информацию или сразу войти.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                OutlinedTextField(
                    value = code,
                    onValueChange = { raw ->
                        val normalized = raw.uppercase()
                        code = normalized
                        if (uiState.previewRoom != null || uiState.previewQueryCode != null) {
                            if (!normalized.trim().equals(uiState.previewQueryCode, ignoreCase = true)) {
                                actions.onClearRoomPreview()
                            }
                        }
                    },
                    label = { Text("Код комнаты") },
                    placeholder = { Text("PRV-7A9B2C4D или PUB-4F12E0") },
                    singleLine = true,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (code.isNotBlank()) actions.onPreviewRoom(code.trim())
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (code.isNotBlank()) actions.onPreviewRoom(code.trim())
                        },
                        enabled = code.isNotBlank() && !uiState.isLoading,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Info.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Найти")
                    }

                    Button(
                        onClick = {
                            if (code.isNotBlank()) actions.onJoinRoom(code.trim())
                        },
                        enabled = code.isNotBlank() && !uiState.isLoading,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = Color(0xFF04210E)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Войти", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Карточка превью найденной комнаты (показываем только если совпадает с текущим вводом — M3)
        val normalizedInput = code.trim()
        val preview = uiState.previewRoom?.takeIf { found ->
            normalizedInput.isNotEmpty() &&
                uiState.previewQueryCode.equals(normalizedInput, ignoreCase = true) &&
                found.inviteCode.equals(normalizedInput, ignoreCase = true)
        }
        if (preview != null) {
            val (statusText, statusColor) = roomStatusLabel(preview.status)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = BgSurfaceAlt,
                border = BorderStroke(1.dp, Info.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = preview.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusPill(text = statusText, color = statusColor)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            text = if (preview.isPublic) "Открытая" else "Приватная",
                            color = if (preview.isPublic) Accent else Purple,
                            backgroundColor = if (preview.isPublic) AccentSoft else PurpleSoft
                        )
                        StatusPill(
                            text = preview.inviteCode,
                            color = Info,
                            backgroundColor = InfoSoft
                        )
                        StatusPill(
                            text = preview.activityType.labelRu,
                            color = Accent,
                            backgroundColor = AccentSoft
                        )
                        if (preview.roomMode == RoomMode.MARATHON) {
                            StatusPill(
                                text = "Марафон",
                                color = Purple,
                                backgroundColor = PurpleSoft
                            )
                        }
                        val previewGoal = formatStructuredGoal(preview.goalType, preview.goalValue)
                        if (previewGoal != null) {
                            StatusPill(
                                text = previewGoal,
                                color = Info,
                                backgroundColor = InfoSoft
                            )
                        }
                        if (preview.entryClosed) {
                            StatusPill(
                                text = "Вход закрыт",
                                color = Warning,
                                backgroundColor = WarningSoft
                            )
                        }
                    }

                    if (!preview.goal.isNullOrBlank()) {
                        Text(
                            text = "Цель: ${preview.goal}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                    }

                    val count = preview.participants.size.takeIf { it > 0 }
                        ?: preview.participantUsernames.size
                    Text(
                        text = "Владелец: ${preview.ownerUsername} • Участников: $count • Тик ${preview.broadcastIntervalSec}с",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    val canJoinPreview = !preview.entryClosed &&
                        preview.status != RoomStatus.FINISHED &&
                        !uiState.isLoading &&
                        preview.inviteCode.equals(normalizedInput, ignoreCase = true)
                    Button(
                        onClick = {
                            if (preview.inviteCode.equals(code.trim(), ignoreCase = true)) {
                                actions.onJoinRoom(preview.inviteCode)
                            }
                        },
                        enabled = canJoinPreview,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = Color(0xFF04210E)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = when {
                                preview.status == RoomStatus.FINISHED -> "Тренировка уже завершена"
                                preview.entryClosed -> "Вход закрыт владельцем"
                                else -> "Войти в комнату"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun RoomsHubScreenPreview() {
    SyncMateTheme {
        RoomsHubScreen(
            uiState = SyncMateUiState(
                incomingInvites = listOf(
                    RoomInviteData(
                        id = 1L,
                        roomId = 10L,
                        roomTitle = "Вечерний темповый забег",
                        inviteCode = "PRV-84K2M1",
                        isPublic = false,
                        senderId = 2L,
                        senderUsername = "kate_fast",
                        senderDisplayName = "Катя"
                    )
                ),
                publicRooms = listOf(
                    RoomData(
                        id = 101L,
                        title = "Утренняя десятка в Парке Горького",
                        inviteCode = "PUB-10KRUN",
                        status = RoomStatus.TRAINING,
                        goal = "10 км ровным темпом 5:15",
                        isPublic = true,
                        broadcastIntervalSec = 2,
                        ownerId = 5L,
                        ownerUsername = "max_pace",
                        participants = listOf(
                            RoomMember(5L, "max_pace", "Максим"),
                            RoomMember(6L, "olga_run", "Ольга")
                        )
                    ),
                    RoomData(
                        id = 102L,
                        title = "Лёгкая трусца 5 км",
                        inviteCode = "PUB-EASY5K",
                        status = RoomStatus.WAITING,
                        goal = "Разминка и восстановление",
                        isPublic = true,
                        broadcastIntervalSec = 5,
                        ownerId = 7L,
                        ownerUsername = "dima_jog",
                        participants = listOf(RoomMember(7L, "dima_jog", "Дима"))
                    )
                ),
                publicRoomsPage = 0,
                publicRoomsTotalPages = 3,
                publicRoomsHasNext = true
            ),
            actions = PreviewNoOpActions
        )
    }
}
