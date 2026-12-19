package com.syncmate.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.MobileSection
import com.syncmate.mobile.model.PingStatus
import com.syncmate.mobile.ui.components.StatusPill
import com.syncmate.mobile.ui.components.SyncDivider
import com.syncmate.mobile.ui.components.SyncMateBrandMark
import com.syncmate.mobile.ui.components.ToastBanner
import com.syncmate.mobile.ui.screens.ActiveRoomScreen
import com.syncmate.mobile.ui.screens.AuthScreen
import com.syncmate.mobile.ui.screens.FriendsScreen
import com.syncmate.mobile.ui.screens.HistoryScreen
import com.syncmate.mobile.ui.screens.ProfileScreen
import com.syncmate.mobile.ui.screens.RoomsHubScreen
import com.syncmate.mobile.ui.theme.Accent
import com.syncmate.mobile.ui.theme.AccentSoft
import com.syncmate.mobile.ui.theme.BgApp
import com.syncmate.mobile.ui.theme.BgSurface
import com.syncmate.mobile.ui.theme.Danger
import com.syncmate.mobile.ui.theme.DangerSoft
import com.syncmate.mobile.ui.theme.SyncMateTheme
import com.syncmate.mobile.ui.theme.TextPrimary
import com.syncmate.mobile.ui.theme.TextSecondary
import com.syncmate.mobile.ui.theme.Warning
import com.syncmate.mobile.ui.theme.WarningSoft
import com.syncmate.mobile.viewmodel.SyncMateActions
import com.syncmate.mobile.viewmodel.SyncMateUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncMateApp(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    onRequestLocationPermission: () -> Unit
) {
    SyncMateTheme {
        if (uiState.session == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BgApp)
                    .safeDrawingPadding()
            ) {
                AuthScreen(
                    uiState = uiState,
                    actions = actions,
                    modifier = Modifier.fillMaxSize()
                )
                ToastOverlay(
                    uiState = uiState,
                    onDismiss = actions::onDismissToast,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        } else {
            val sectionTitle = when (uiState.activeSection) {
                MobileSection.ROOMS -> if (uiState.currentRoom != null) "Тренировка" else "Комнаты"
                MobileSection.HISTORY -> "История"
                MobileSection.FRIENDS -> "Друзья"
                MobileSection.PROFILE -> "Профиль"
            }

            val socialBadgeCount = uiState.friendRequests.incoming.size + uiState.incomingInvites.size

            Scaffold(
                containerColor = BgApp,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = BgSurface,
                            titleContentColor = TextPrimary
                        ),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SyncMateBrandMark(size = 28.dp)
                                Text(
                                    text = sectionTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        actions = {
                            OnlinePingPill(
                                pingStatus = uiState.pingStatus,
                                onClick = actions::onPing,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                        }
                    )
                },
                bottomBar = {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        SyncDivider(modifier = Modifier.align(Alignment.TopCenter))
                        NavigationBar(
                            containerColor = BgSurface,
                            contentColor = TextPrimary,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = uiState.activeSection == MobileSection.ROOMS,
                                onClick = { actions.onSelectSection(MobileSection.ROOMS) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (uiState.currentRoom != null) {
                                                Badge(containerColor = Accent)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Place,
                                            contentDescription = "Комнаты"
                                        )
                                    }
                                },
                                label = { Text("Комнаты") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Accent,
                                    selectedTextColor = Accent,
                                    indicatorColor = AccentSoft,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )

                            NavigationBarItem(
                                selected = uiState.activeSection == MobileSection.HISTORY,
                                onClick = { actions.onSelectSection(MobileSection.HISTORY) },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.History,
                                        contentDescription = "История"
                                    )
                                },
                                label = { Text("История") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Accent,
                                    selectedTextColor = Accent,
                                    indicatorColor = AccentSoft,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )

                            NavigationBarItem(
                                selected = uiState.activeSection == MobileSection.FRIENDS,
                                onClick = { actions.onSelectSection(MobileSection.FRIENDS) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (socialBadgeCount > 0) {
                                                Badge(
                                                    containerColor = Danger,
                                                    contentColor = Color.White
                                                ) {
                                                    Text(socialBadgeCount.coerceAtMost(99).toString())
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Group,
                                            contentDescription = "Друзья"
                                        )
                                    }
                                },
                                label = { Text("Друзья") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Accent,
                                    selectedTextColor = Accent,
                                    indicatorColor = AccentSoft,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )

                            NavigationBarItem(
                                selected = uiState.activeSection == MobileSection.PROFILE,
                                onClick = { actions.onSelectSection(MobileSection.PROFILE) },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = "Профиль"
                                    )
                                },
                                label = { Text("Профиль") },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Accent,
                                    selectedTextColor = Accent,
                                    indicatorColor = AccentSoft,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (uiState.activeSection) {
                        MobileSection.ROOMS -> {
                            val activeRoom = uiState.currentRoom
                            if (activeRoom != null) {
                                ActiveRoomScreen(
                                    room = activeRoom,
                                    uiState = uiState,
                                    actions = actions,
                                    onRequestLocationPermission = onRequestLocationPermission,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                RoomsHubScreen(
                                    uiState = uiState,
                                    actions = actions,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        MobileSection.HISTORY -> HistoryScreen(
                            uiState = uiState,
                            actions = actions,
                            modifier = Modifier.fillMaxSize()
                        )
                        MobileSection.FRIENDS -> FriendsScreen(
                            uiState = uiState,
                            actions = actions,
                            modifier = Modifier.fillMaxSize()
                        )
                        MobileSection.PROFILE -> ProfileScreen(
                            uiState = uiState,
                            actions = actions,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (uiState.isLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter),
                            color = Accent,
                            trackColor = Color.Transparent
                        )
                    }

                    ToastOverlay(
                        uiState = uiState,
                        onDismiss = actions::onDismissToast,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlinePingPill(
    pingStatus: PingStatus?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (label, color, bg) = when {
        pingStatus == null -> Triple("Пинг", Warning, WarningSoft)
        pingStatus.reachable -> Triple("${pingStatus.latencyMs} мс", Accent, AccentSoft)
        else -> Triple("Оффлайн", Danger, DangerSoft)
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(6.dp))
        StatusPill(text = label, color = color, backgroundColor = bg)
    }
}

@Composable
private fun ToastOverlay(
    uiState: SyncMateUiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(uiState.toast?.id) {
        if (uiState.toast != null) {
            kotlinx.coroutines.delay(3500L)
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = uiState.toast != null,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier
    ) {
        val toast = uiState.toast
        if (toast != null) {
            ToastBanner(toast = toast, onDismiss = onDismiss)
        }
    }
}
