package com.syncmate.mobile.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.PingStatus
import com.syncmate.mobile.ui.components.PreviewNoOpActions
import com.syncmate.mobile.ui.components.SegmentedPillRow
import com.syncmate.mobile.ui.components.StatusPill
import com.syncmate.mobile.ui.components.SyncDivider
import com.syncmate.mobile.ui.components.SyncMateBrandMark
import com.syncmate.mobile.ui.components.syncTextFieldColors
import com.syncmate.mobile.ui.theme.Accent
import com.syncmate.mobile.ui.theme.AccentSoft
import com.syncmate.mobile.ui.theme.BgApp
import com.syncmate.mobile.ui.theme.BgSurface
import com.syncmate.mobile.ui.theme.BorderColor
import com.syncmate.mobile.ui.theme.Danger
import com.syncmate.mobile.ui.theme.DangerSoft
import com.syncmate.mobile.ui.theme.Info
import com.syncmate.mobile.ui.theme.SyncMateTheme
import com.syncmate.mobile.ui.theme.TextMuted
import com.syncmate.mobile.ui.theme.TextPrimary
import com.syncmate.mobile.ui.theme.TextSecondary
import com.syncmate.mobile.ui.theme.Warning
import com.syncmate.mobile.viewmodel.SyncMateActions
import com.syncmate.mobile.viewmodel.SyncMateUiState

@Composable
fun AuthScreen(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    var isRegister by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    var serverExpanded by rememberSaveable { mutableStateOf(false) }
    var serverUrlDraft by rememberSaveable { mutableStateOf(uiState.serverBaseUrl) }

    LaunchedEffect(uiState.serverBaseUrl) {
        serverUrlDraft = uiState.serverBaseUrl
    }

    fun submit() {
        if (uiState.isLoading) return
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            localError = "Введите имя пользователя и пароль"
            return
        }
        localError = null
        if (isRegister) {
            actions.onRegister(cleanUser, password)
        } else {
            actions.onLogin(cleanUser, password)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgApp)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Шапка с логотипом SyncMate и слоганом
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF132238), BgSurface)
                        )
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SyncMateBrandMark(size = 42.dp)
                        Column {
                            Text(
                                text = "SyncMate",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "МОБИЛЬНЫЙ ТРЕКЕР ЗАБЕГОВ",
                                style = MaterialTheme.typography.labelSmall,
                                color = Accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Text(
                        text = "Тренируйся вместе.\nДаже на расстоянии.",
                        style = MaterialTheme.typography.displaySmall,
                        color = TextPrimary
                    )

                    Text(
                        text = "Совместные комнаты, живые траектории GPS и контроль темпа в реальном времени.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Карточка авторизации
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SegmentedPillRow(
                    options = listOf(false to "Вход", true to "Регистрация"),
                    selected = isRegister,
                    onSelect = {
                        isRegister = it
                        localError = null
                    }
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        localError = null
                    },
                    label = { Text("Имя пользователя") },
                    placeholder = { Text("alex_runner") },
                    singleLine = true,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        localError = null
                    },
                    label = { Text("Пароль") },
                    placeholder = { Text("••••••••") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { passwordVisible = !passwordVisible }) {
                            Text(
                                text = if (passwordVisible) "Скрыть" else "Показать",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    },
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )

                if (localError != null) {
                    Text(
                        text = localError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger
                    )
                }

                Button(
                    onClick = { submit() },
                    enabled = !uiState.isLoading,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Color(0xFF04210E)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    if (uiState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color(0xFF04210E)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = if (isRegister) "Создать аккаунт" else "Войти в SyncMate",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (uiState.googleAuthEnabled) {
                    OutlinedButton(
                        onClick = actions::onStartGoogleLogin,
                        enabled = !uiState.isLoading,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderColor),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF111827)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Text(
                            text = "Войти через Google",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF111827),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        username = "alex_runner"
                        password = "password123"
                        isRegister = false
                        localError = null
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                ) {
                    Text(
                        text = "Тестовый аккаунт (alex_runner)",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Складной блок URL сервера с пингом и индикатором
        ServerConnectionCard(
            pingStatus = uiState.pingStatus,
            serverUrl = serverUrlDraft,
            expanded = serverExpanded,
            isLoading = uiState.isLoading,
            onToggleExpand = { serverExpanded = !serverExpanded },
            onUrlChange = { serverUrlDraft = it },
            onSaveAndPing = {
                actions.onUpdateServerUrl(serverUrlDraft.trim())
                actions.onPing()
            },
            onPingOnly = {
                if (serverUrlDraft.trim() != uiState.serverBaseUrl) {
                    actions.onUpdateServerUrl(serverUrlDraft.trim())
                }
                actions.onPing()
            }
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ServerConnectionCard(
    pingStatus: PingStatus?,
    serverUrl: String,
    expanded: Boolean,
    isLoading: Boolean,
    onToggleExpand: () -> Unit,
    onUrlChange: (String) -> Unit,
    onSaveAndPing: () -> Unit,
    onPingOnly: () -> Unit
) {
    val dotColor = when {
        pingStatus == null -> Warning
        pingStatus.reachable -> Accent
        else -> Danger
    }
    val statusText = when {
        pingStatus == null -> "Нет проверки"
        pingStatus.reachable -> "Онлайн • ${pingStatus.latencyMs} мс"
        else -> "Нет связи"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = BgSurface,
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Сервер SyncMate",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = serverUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    text = statusText,
                    color = dotColor,
                    backgroundColor = if (pingStatus?.reachable == true) AccentSoft else DangerSoft.takeIf { pingStatus != null } ?: Warning.copy(alpha = 0.16f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = "Развернуть настройки сервера",
                    tint = TextSecondary
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SyncDivider()
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = onUrlChange,
                        label = { Text("Адрес API сервера") },
                        placeholder = { Text("https://syncmate.technocat.cc") },
                        singleLine = true,
                        colors = syncTextFieldColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pingStatus != null && pingStatus.message.isNotBlank()) {
                        Text(
                            text = pingStatus.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pingStatus.reachable) Accent else Danger
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPingOnly,
                            enabled = !isLoading,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderColor),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Пинг")
                        }
                        Button(
                            onClick = onSaveAndPing,
                            enabled = !isLoading,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Info,
                                contentColor = Color(0xFF042030)
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Применить", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun AuthScreenPreview() {
    SyncMateTheme {
        AuthScreen(
            uiState = SyncMateUiState(
                serverBaseUrl = "https://syncmate.technocat.cc/api/v1",
                pingStatus = PingStatus(
                    reachable = true,
                    authenticated = false,
                    latencyMs = 24L,
                    message = "Сервер доступен"
                )
            ),
            actions = PreviewNoOpActions
        )
    }
}
