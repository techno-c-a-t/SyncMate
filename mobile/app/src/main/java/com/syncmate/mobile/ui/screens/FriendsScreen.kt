package com.syncmate.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.FriendData
import com.syncmate.mobile.model.FriendRequestData
import com.syncmate.mobile.model.FriendRequestsData
import com.syncmate.mobile.model.RoomInviteData
import com.syncmate.mobile.model.UserSummary
import com.syncmate.mobile.ui.components.AvatarCircle
import com.syncmate.mobile.ui.components.PreviewNoOpActions
import com.syncmate.mobile.ui.components.StatusPill
import com.syncmate.mobile.ui.components.SyncDivider
import com.syncmate.mobile.ui.components.syncTextFieldColors
import com.syncmate.mobile.ui.theme.Accent
import com.syncmate.mobile.ui.theme.AccentSoft
import com.syncmate.mobile.ui.theme.BgApp
import com.syncmate.mobile.ui.theme.BgSurface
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
fun FriendsScreen(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val incomingReqCount = uiState.friendRequests.incoming.size
    val invitesCount = uiState.incomingInvites.size

    val tabs = listOf(
        "Друзья",
        if (incomingReqCount > 0) "Заявки ($incomingReqCount)" else "Заявки",
        if (invitesCount > 0) "Инвайты ($invitesCount)" else "Инвайты",
        "Поиск"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgApp)
    ) {
        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 8.dp,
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
                            style = MaterialTheme.typography.labelSmall,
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
            0 -> FriendsListTab(
                friends = uiState.friends,
                hasActiveRoom = uiState.currentRoom != null,
                onRefresh = actions::onRefreshSocial,
                onInviteToRoom = actions::onInviteFriendToRoom,
                onRemove = actions::onRemoveFriend,
                modifier = Modifier.weight(1f)
            )
            1 -> FriendRequestsTab(
                requests = uiState.friendRequests,
                onRefresh = actions::onRefreshSocial,
                onAccept = actions::onAcceptFriendRequest,
                onDecline = actions::onDeclineFriendRequest,
                modifier = Modifier.weight(1f)
            )
            2 -> RoomInvitesTab(
                invites = uiState.incomingInvites,
                onRefresh = actions::onRefreshSocial,
                onAccept = actions::onAcceptRoomInvite,
                onDecline = actions::onDeclineRoomInvite,
                modifier = Modifier.weight(1f)
            )
            else -> UserSearchTab(
                results = uiState.searchResults,
                isLoading = uiState.isLoading,
                onSearch = actions::onSearchUsers,
                onSendRequest = actions::onSendFriendRequest,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun FriendsListTab(
    friends: List<FriendData>,
    hasActiveRoom: Boolean,
    onRefresh: () -> Unit,
    onInviteToRoom: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "friends_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Ваши друзья (${friends.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Обновить друзей",
                        tint = Accent
                    )
                }
            }
        }

        if (friends.isEmpty()) {
            item(key = "friends_empty") {
                EmptyStateCard(
                    title = "Список друзей пуст",
                    body = "Найдите бегунов во вкладке «Поиск» и отправьте заявку в друзья."
                )
            }
        } else {
            items(friends, key = { it.userId }) { friend ->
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
                            name = friend.effectiveName(),
                            colorHex = friend.avatarColor,
                            size = 40.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = friend.effectiveName(),
                                style = MaterialTheme.typography.titleSmall,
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
                        if (hasActiveRoom) {
                            OutlinedButton(
                                onClick = { onInviteToRoom(friend.userId) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Info.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("В комнату", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        IconButton(
                            onClick = { onRemove(friend.userId) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Удалить из друзей",
                                tint = Danger.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRequestsTab(
    requests: FriendRequestsData,
    onRefresh: () -> Unit,
    onAccept: (Long) -> Unit,
    onDecline: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "incoming_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Входящие заявки (${requests.incoming.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Обновить заявки",
                        tint = Accent
                    )
                }
            }
        }

        if (requests.incoming.isEmpty()) {
            item(key = "incoming_empty") {
                EmptyStateCard(
                    title = "Нет входящих заявок",
                    body = "Новые запросы в друзья появятся здесь."
                )
            }
        } else {
            items(requests.incoming, key = { "in_${it.requestId}" }) { req ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = BgSurface,
                    border = BorderStroke(1.dp, Accent.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarCircle(
                            name = req.effectiveName(),
                            colorHex = req.avatarColor,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = req.effectiveName(),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${req.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        IconButton(
                            onClick = { onAccept(req.requestId) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Принять",
                                tint = Accent
                            )
                        }
                        IconButton(
                            onClick = { onDecline(req.requestId) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Отклонить",
                                tint = Danger
                            )
                        }
                    }
                }
            }
        }

        item(key = "outgoing_header") {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Исходящие заявки (${requests.outgoing.size})",
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary
            )
        }

        if (requests.outgoing.isEmpty()) {
            item(key = "outgoing_empty") {
                EmptyStateCard(
                    title = "Нет исходящих заявок",
                    body = "Отправленные вами заявки отображаются здесь до подтверждения."
                )
            }
        } else {
            items(requests.outgoing, key = { "out_${it.requestId}" }) { req ->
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
                            name = req.effectiveName(),
                            colorHex = req.avatarColor,
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = req.effectiveName(),
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${req.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        StatusPill(
                            text = "Ожидает",
                            color = Warning,
                            backgroundColor = WarningSoft
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomInvitesTab(
    invites: List<RoomInviteData>,
    onRefresh: () -> Unit,
    onAccept: (Long) -> Unit,
    onDecline: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "invites_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Приглашения в комнаты (${invites.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Обновить инвайты",
                        tint = Accent
                    )
                }
            }
        }

        if (invites.isEmpty()) {
            item(key = "invites_empty") {
                EmptyStateCard(
                    title = "Приглашений пока нет",
                    body = "Когда друг пригласит вас на совместный забег, карточка появится здесь."
                )
            }
        } else {
            items(invites, key = { it.id }) { invite ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = BgSurface,
                    border = BorderStroke(1.dp, Purple.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = invite.roomTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                text = if (invite.isPublic) "Открытая" else "Приватная",
                                color = if (invite.isPublic) Accent else Purple,
                                backgroundColor = if (invite.isPublic) AccentSoft else PurpleSoft
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "От: ${invite.effectiveSenderName()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                text = invite.inviteCode,
                                color = Info,
                                backgroundColor = InfoSoft
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onAccept(invite.id) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = Color(0xFF04210E)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Войти", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { onDecline(invite.id) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BorderColor),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Отклонить")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserSearchTab(
    results: List<UserSummary>,
    isLoading: Boolean,
    onSearch: (String) -> Unit,
    onSendRequest: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Логин или имя бегуна...") },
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
                    onSearch = {
                        if (query.isNotBlank()) onSearch(query.trim())
                    }
                ),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { if (query.isNotBlank()) onSearch(query.trim()) },
                enabled = query.isNotBlank() && !isLoading,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = Color(0xFF04210E)
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp)
            ) {
                Text("Найти", fontWeight = FontWeight.Bold)
            }
        }

        if (results.isEmpty()) {
            EmptyStateCard(
                title = "Поиск участников SyncMate",
                body = "Введите часть логина или имени и нажмите «Найти», чтобы добавить бегуна в друзья."
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(results, key = { it.id }) { user ->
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
                                name = user.effectiveName(),
                                colorHex = user.avatarColor,
                                size = 40.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.effectiveName(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${user.username}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            OutlinedButton(
                                onClick = { onSendRequest(user.username) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Accent.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Добавить", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateCard(
    title: String,
    body: String
) {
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
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun FriendsScreenPreview() {
    SyncMateTheme {
        FriendsScreen(
            uiState = SyncMateUiState(
                friends = listOf(
                    FriendData(2L, "kate_fast", "Катя Смирнова", "#F59E0B"),
                    FriendData(3L, "igor_pace", "Игорь Волков", "#38BDF8")
                ),
                friendRequests = FriendRequestsData(
                    incoming = listOf(
                        FriendRequestData(11L, 4L, "elena_trail", "Елена", "#A855F7")
                    ),
                    outgoing = listOf(
                        FriendRequestData(12L, 5L, "max_pace", "Максим", "#22C55E")
                    )
                ),
                incomingInvites = listOf(
                    RoomInviteData(
                        id = 21L,
                        roomId = 10L,
                        roomTitle = "Интервалы на стадионе",
                        inviteCode = "PRV-INT400",
                        isPublic = false,
                        senderId = 2L,
                        senderUsername = "kate_fast",
                        senderDisplayName = "Катя Смирнова"
                    )
                )
            ),
            actions = PreviewNoOpActions
        )
    }
}
