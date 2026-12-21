package com.syncmate.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.syncmate.mobile.model.PingStatus
import com.syncmate.mobile.model.UserProfile
import com.syncmate.mobile.model.UserSession
import com.syncmate.mobile.ui.components.AvatarCircle
import com.syncmate.mobile.ui.components.PreviewNoOpActions
import com.syncmate.mobile.ui.components.StatusPill
import com.syncmate.mobile.ui.components.SyncDivider
import com.syncmate.mobile.ui.components.syncTextFieldColors
import com.syncmate.mobile.ui.theme.Accent
import com.syncmate.mobile.ui.theme.AccentSoft
import com.syncmate.mobile.ui.theme.AvatarPaletteHex
import com.syncmate.mobile.ui.theme.BgApp
import com.syncmate.mobile.ui.theme.BgSurface
import com.syncmate.mobile.ui.theme.BorderColor
import com.syncmate.mobile.ui.theme.Danger
import com.syncmate.mobile.ui.theme.Info
import com.syncmate.mobile.ui.theme.InfoSoft
import com.syncmate.mobile.ui.theme.SyncMateTheme
import com.syncmate.mobile.ui.theme.TextMuted
import com.syncmate.mobile.ui.theme.TextPrimary
import com.syncmate.mobile.ui.theme.TextSecondary
import com.syncmate.mobile.ui.theme.Warning
import com.syncmate.mobile.ui.theme.WarningSoft
import com.syncmate.mobile.ui.theme.parseHexColor
import com.syncmate.mobile.viewmodel.SyncMateActions
import com.syncmate.mobile.viewmodel.SyncMateUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    uiState: SyncMateUiState,
    actions: SyncMateActions,
    modifier: Modifier = Modifier
) {
    val profile = uiState.profile
    val session = uiState.session

    val initialName = profile?.displayName.orEmpty()
    val initialBio = profile?.bio.orEmpty()
    val initialActivity = profile?.favoriteActivity ?: "Бег"
    val initialColor = profile?.avatarColor ?: AvatarPaletteHex.first()
    val initialWeight = formatWeightInput(profile?.weightKg ?: 70.0)

    var displayName by rememberSaveable { mutableStateOf(initialName) }
    var bio by rememberSaveable { mutableStateOf(initialBio) }
    var favoriteActivity by rememberSaveable { mutableStateOf(initialActivity) }
    var selectedColor by rememberSaveable { mutableStateOf(initialColor) }
    var weightText by rememberSaveable { mutableStateOf(initialWeight) }
    var displayNameError by rememberSaveable { mutableStateOf<String?>(null) }
    var bioError by rememberSaveable { mutableStateOf<String?>(null) }
    var activityError by rememberSaveable { mutableStateOf<String?>(null) }
    var weightError by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(
        profile?.id,
        profile?.displayName,
        profile?.bio,
        profile?.favoriteActivity,
        profile?.avatarColor,
        profile?.weightKg
    ) {
        if (profile != null) {
            displayName = profile.displayName.orEmpty()
            bio = profile.bio.orEmpty()
            favoriteActivity = profile.favoriteActivity
            selectedColor = profile.avatarColor
            weightText = formatWeightInput(profile.weightKg)
            displayNameError = null
            bioError = null
            activityError = null
            weightError = null
        }
    }

    val previewName = displayName.takeIf { it.isNotBlank() }
        ?: profile?.effectiveName()
        ?: session?.username
        ?: "Бегун"
    val username = profile?.username ?: session?.username ?: "—"
    val userIdText = (profile?.id ?: session?.userId)?.toString() ?: "—"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BgApp)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Карточка профиля
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = BgSurface,
            border = BorderStroke(1.dp, BorderColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF142137), BgSurface)
                        )
                    )
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AvatarCircle(
                            name = previewName,
                            colorHex = selectedColor,
                            size = 58.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = previewName,
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@$username • ID #$userIdText",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            if (bio.isNotBlank()) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = bio,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusPill(
                                text = "Сессия активна",
                                color = Accent,
                                backgroundColor = AccentSoft
                            )
                            if (favoriteActivity.isNotBlank()) {
                                StatusPill(
                                    text = favoriteActivity,
                                    color = Info,
                                    backgroundColor = InfoSoft
                                )
                            }
                            val displayWeight = weightText
                                .replace(',', '.')
                                .trim()
                                .toDoubleOrNull()
                                ?.takeIf { it > 0.0 }
                                ?: (profile?.weightKg ?: 70.0)
                            StatusPill(
                                text = "${formatWeightInput(displayWeight)} кг",
                                color = Warning,
                                backgroundColor = WarningSoft
                            )
                        }

                        OutlinedButton(
                            onClick = actions::onLogout,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Danger.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Выйти", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Редактирование профиля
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
                    text = "Редактирование профиля",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = {
                        displayName = it
                        displayNameError = null
                    },
                    label = { Text("Отображаемое имя (до 60 симв.)") },
                    placeholder = { Text("Алексей Бегун") },
                    supportingText = displayNameError?.let { err -> { Text(err, color = Danger) } },
                    isError = displayNameError != null,
                    singleLine = true,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = bio,
                    onValueChange = {
                        bio = it
                        bioError = null
                    },
                    label = { Text("О себе / спортивная цель (до 500 симв.)") },
                    placeholder = { Text("Готовлюсь к полумарафону из 1:40") },
                    supportingText = bioError?.let { err -> { Text(err, color = Danger) } },
                    isError = bioError != null,
                    singleLine = false,
                    maxLines = 3,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = favoriteActivity,
                    onValueChange = {
                        favoriteActivity = it
                        activityError = null
                    },
                    label = { Text("Любимая активность (до 40 симв.)") },
                    placeholder = { Text("Бег") },
                    supportingText = activityError?.let { err -> { Text(err, color = Danger) } },
                    isError = activityError != null,
                    singleLine = true,
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = weightText,
                    onValueChange = { raw ->
                        val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                        if (filtered.length <= 6) {
                            weightText = filtered
                            weightError = null
                        }
                    },
                    label = { Text("Вес (25–250 кг)") },
                    placeholder = { Text("70") },
                    supportingText = {
                        Text(
                            text = weightError ?: "Используется для расчёта калорий (ACSM + рельеф + погода)",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (weightError != null) Danger else TextSecondary
                        )
                    },
                    isError = weightError != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    colors = syncTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // 6 цветных кружков выбора цвета аватара (D4: TalkBack RadioButton + FlowRow для 320dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Цвет аватара и трека",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AvatarPaletteHex.forEach { hex ->
                            val swatch = parseHexColor(hex, Accent)
                            val isSelected = selectedColor.equals(hex, ignoreCase = true)
                            val colorName = avatarColorLabel(hex)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .selectable(
                                        selected = isSelected,
                                        onClick = { selectedColor = hex },
                                        role = Role.RadioButton
                                    )
                                    .semantics {
                                        contentDescription = "Цвет трека: $colorName"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(2.5.dp, Color.White, CircleShape)
                                            } else {
                                                Modifier.border(1.dp, BorderColor, CircleShape)
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = Color(0xFF06131F),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val cleanName = displayName.trim()
                        val cleanBio = bio.trim()
                        val cleanActivity = favoriteActivity.trim()
                        val trimmedWeight = weightText.replace(',', '.').trim()
                        val resolvedWeight = trimmedWeight.toDoubleOrNull()

                        var hasError = false
                        if (cleanName.length > 60) {
                            displayNameError = "Отображаемое имя не должно превышать 60 символов"
                            hasError = true
                        }
                        if (cleanBio.length > 500) {
                            bioError = "Описание не должно превышать 500 символов"
                            hasError = true
                        }
                        if (cleanActivity.length > 40) {
                            activityError = "Любимая активность не должна превышать 40 символов"
                            hasError = true
                        }
                        if (resolvedWeight == null || resolvedWeight !in 25.0..250.0) {
                            weightError = "Укажите вес от 25 до 250 кг"
                            hasError = true
                        }
                        if (hasError) return@Button

                        displayNameError = null
                        bioError = null
                        activityError = null
                        weightError = null
                        actions.onSaveProfile(
                            displayName = cleanName,
                            bio = cleanBio,
                            avatarColor = selectedColor,
                            favoriteActivity = cleanActivity.ifBlank { "Бег" },
                            weightKg = resolvedWeight!!
                        )
                    },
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
                    Text("Сохранить", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Настройки приложения (адрес сервера на лету + Бета / Не бета)
        var serverUrlDraft by rememberSaveable { mutableStateOf(uiState.serverBaseUrl) }
        LaunchedEffect(uiState.serverBaseUrl) {
            serverUrlDraft = uiState.serverBaseUrl
        }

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
                    text = "Настройки приложения",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )

                OutlinedTextField(
                    value = serverUrlDraft,
                    onValueChange = { serverUrlDraft = it },
                    label = { Text("Адрес сервера") },
                    placeholder = { Text("http://192.168.1.50:8080") },
                    singleLine = true,
                    colors = syncTextFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { actions.onUpdateServerUrl(serverUrlDraft) },
                        enabled = !uiState.isLoading && serverUrlDraft.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Info,
                            contentColor = Color(0xFF041725)
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Применить адрес",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = actions::onPing,
                        enabled = !uiState.isLoading,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Пинг",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                SyncDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Бета-режим",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = if (uiState.betaMode) {
                                "Включён: доступны Мок-GPS, Старт/Стоп, v1/v2, пульс и «Вброс флеша»"
                            } else {
                                "Выключен: автотрекинг реального GPS, только боевые функции"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = uiState.betaMode,
                        onCheckedChange = actions::onToggleBetaMode,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF04210E),
                            checkedTrackColor = Accent
                        )
                    )
                }
            }
        }

        // Блок безопасности и сессии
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Info,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Сессия и безопасность",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Авторизация", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Text(
                        text = "JWT Access + Refresh",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Сервер", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Text(
                        text = uiState.serverBaseUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }

                SyncDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = actions::onAuthPing,
                        enabled = !uiState.isLoading,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Info.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Info),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Проверить связь",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = actions::onRefreshSession,
                        enabled = !uiState.isLoading,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Обновить",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = actions::onLogoutAll,
                    enabled = !uiState.isLoading,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Danger.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        text = "Выйти со всех устройств",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun avatarColorLabel(hex: String): String = when (hex.trim().uppercase(Locale.US)) {
    "#22C55E" -> "Изумрудный"
    "#38BDF8" -> "Небесный"
    "#A855F7" -> "Фиолетовый"
    "#F59E0B" -> "Янтарный"
    "#EF4444" -> "Алый"
    "#EC4899" -> "Розовый"
    else -> hex
}

private fun formatWeightInput(weightKg: Double): String {
    val safe = weightKg.takeIf { it > 0.0 } ?: 70.0
    return if (abs(safe - safe.roundToInt()) < 0.05) {
        safe.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", safe)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 844)
@Composable
private fun ProfileScreenPreview() {
    SyncMateTheme {
        ProfileScreen(
            uiState = SyncMateUiState(
                session = UserSession("a", "r", userId = 1L, username = "alex_runner"),
                profile = UserProfile(
                    id = 1L,
                    username = "alex_runner",
                    displayName = "Алексей",
                    bio = "Бегаю по утрам 5–10 км, готовлюсь к полумарафону",
                    avatarColor = "#22C55E",
                    favoriteActivity = "Бег",
                    weightKg = 72.5
                ),
                pingStatus = PingStatus(true, true, 19L, "OK")
            ),
            actions = PreviewNoOpActions
        )
    }
}
