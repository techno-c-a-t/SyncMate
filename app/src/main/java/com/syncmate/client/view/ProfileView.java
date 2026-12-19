package com.syncmate.client.view;

import com.syncmate.client.model.UserProfile;
import com.syncmate.client.model.UserSession;
import com.syncmate.client.theme.ActionListRow;
import com.syncmate.client.theme.AvatarBadge;
import com.syncmate.client.theme.HeroBannerPanel;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * User profile, editable profile settings, session security, and future integrations view.
 */
public class ProfileView extends JPanel {

    public record ProfileFormData(
            String displayName,
            String bio,
            String avatarColor,
            String favoriteActivity,
            Double weightKg
    ) {}

    private static final List<String> AVATAR_COLORS = List.of(
            "#22C55E", "#38BDF8", "#A855F7", "#F59E0B", "#EF4444", "#EC4899"
    );

    private final HeroBannerPanel heroCard;
    private final AvatarBadge heroAvatar;
    private final JLabel usernameLabel;
    private final JLabel userMetaLabel;
    private final JLabel bioPreviewLabel;
    private final StatusBadge activityBadge;

    private final JTextField displayNameField;
    private final JTextField bioField;
    private final JTextField activityField;
    private final JTextField weightField;
    private final JButton saveProfileBtn;
    private String selectedColor = "#22C55E";
    private final java.util.List<JButton> colorButtons = new java.util.ArrayList<>();

    private final JTextField serverUrlField;
    private final JCheckBox betaModeCheckBox;
    private boolean suppressBetaCallback = false;

    private Runnable onAuthPing;
    private Runnable onPing;
    private Runnable onRefresh;
    private Runnable onLogout;
    private Runnable onLogoutAll;
    private Consumer<String> onUpdateServerUrl;
    private Consumer<Boolean> onToggleBetaMode;
    private Consumer<ProfileFormData> onSaveProfile;
    private Consumer<String> onNotImplemented;

    public ProfileView() {
        super(new MigLayout("fillx, wrap 1, insets 24", "[grow, fill, 0::]", "[]20[]"));
        setBackground(ThemePalette.BG_APP);

        // 1. Profile Hero Card
        heroCard = new HeroBannerPanel(
                new MigLayout("fillx, insets 24", "[][grow, fill, 0::]16[]", "[center]"));

        heroAvatar = new AvatarBadge(60);

        JPanel heroInfo = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4, fillx", "[grow, fill, 0::]", ""));
        heroInfo.setOpaque(false);
        usernameLabel = new JLabel("Бегун");
        usernameLabel.setFont(ThemeTypography.DISPLAY);
        usernameLabel.setForeground(ThemePalette.TEXT_PRIMARY);

        userMetaLabel = UiFactory.mutedLabel("Участник SyncMate • ID #—");
        bioPreviewLabel = UiFactory.mutedLabel("Расскажите о своих целях в форме справа");
        bioPreviewLabel.setFont(ThemeTypography.CAPTION);

        JPanel badgesRow = new JPanel(new MigLayout("insets 0, gap 8", "[][]", "[]"));
        badgesRow.setOpaque(false);
        badgesRow.add(UiFactory.badge("Сессия активна", StatusBadge.Variant.SUCCESS));
        activityBadge = UiFactory.badge("Бег", StatusBadge.Variant.INFO);
        badgesRow.add(activityBadge);

        heroInfo.add(usernameLabel, "growx");
        heroInfo.add(userMetaLabel, "growx");
        heroInfo.add(bioPreviewLabel, "growx");
        heroInfo.add(badgesRow, "gaptop 4, align left");

        JButton logoutBtn = UiFactory.dangerOutlineButton("Выйти");
        logoutBtn.setIcon(VectorIcons.of(VectorIcons.Kind.LOGOUT, 15, ThemePalette.DANGER));
        logoutBtn.setIconTextGap(8);
        logoutBtn.addActionListener(e -> {
            if (onLogout != null) {
                onLogout.run();
            }
        });

        heroCard.add(heroAvatar);
        heroCard.add(heroInfo, "growx, gapleft 16");
        heroCard.add(logoutBtn, "align right, h 38!");
        add(heroCard, "growx");

        // 2. 2-Column Bento
        JPanel columns = new JPanel(new MigLayout("insets 0, fillx", "[grow, sg col, fill, 0::]20[grow, sg col, fill, 0::]", "[]"));
        columns.setOpaque(false);

        // Left: Session & Security
        RoundedPanel securityCard = UiFactory.card(
                new MigLayout("fillx, insets 22, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        securityCard.add(UiFactory.sectionLabel("Сессия и безопасность"));

        JPanel kvPanel = new JPanel(new MigLayout("insets 4 0 6 0, gapy 6, fillx", "[][grow]", ""));
        kvPanel.setOpaque(false);
        kvPanel.add(UiFactory.mutedLabel("Авторизация:"));
        JLabel authVal = UiFactory.bodyLabel("JWT Access + Refresh");
        authVal.setFont(ThemeTypography.BODY_BOLD);
        kvPanel.add(authVal, "align right, wrap");

        kvPanel.add(UiFactory.mutedLabel("Статус сессии:"));
        JLabel statusVal = UiFactory.bodyLabel("Активна");
        statusVal.setFont(ThemeTypography.BODY_BOLD);
        statusVal.setForeground(ThemePalette.ACCENT);
        kvPanel.add(statusVal, "align right");
        securityCard.add(kvPanel, "growx");

        securityCard.add(new ActionListRow(
                VectorIcons.Kind.SHIELD, ThemePalette.ACCENT,
                "Проверить подключение к серверу",
                "Выполнить авторизованный ping и измерить задержку",
                null, null,
                () -> {
                    if (onAuthPing != null) {
                        onAuthPing.run();
                    }
                }), "growx");

        securityCard.add(new ActionListRow(
                VectorIcons.Kind.REFRESH, ThemePalette.INFO,
                "Обновить сессию",
                "Принудительно перевыпустить пару JWT-токенов",
                null, null,
                () -> {
                    if (onRefresh != null) {
                        onRefresh.run();
                    }
                }), "growx");

        JButton logoutAllBtn = UiFactory.dangerOutlineButton("Выйти со всех устройств");
        logoutAllBtn.addActionListener(e -> {
            if (onLogoutAll != null) {
                onLogoutAll.run();
            }
        });
        securityCard.add(logoutAllBtn, "growx, h 40!, gaptop 6");

        // Left Column: Session & Security + App Settings (on-the-fly Server URL + Beta Switch)
        JPanel leftCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        leftCol.setOpaque(false);
        leftCol.add(securityCard, "growx");

        RoundedPanel appSettingsCard = UiFactory.card(
                new MigLayout("fillx, insets 22, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        appSettingsCard.add(UiFactory.sectionLabel("Настройки приложения"));
        appSettingsCard.add(UiFactory.mutedLabel("Адрес сервера (на лету)"));

        serverUrlField = UiFactory.textField("https://syncmate.technocat.cc");
        appSettingsCard.add(serverUrlField, "growx");

        JPanel serverBtnRow = new JPanel(new MigLayout("insets 0, fillx", "[grow, fill, 0::]10[]", "[]"));
        serverBtnRow.setOpaque(false);
        JButton applyServerBtn = UiFactory.primaryButton("Применить адрес");
        applyServerBtn.addActionListener(e -> {
            if (onUpdateServerUrl != null) {
                onUpdateServerUrl.accept(serverUrlField.getText() != null ? serverUrlField.getText().trim() : "");
            }
        });
        JButton pingServerBtn = UiFactory.secondaryButton("Пинг");
        pingServerBtn.addActionListener(e -> {
            if (onPing != null) {
                onPing.run();
            }
        });
        serverBtnRow.add(applyServerBtn, "h 38!");
        serverBtnRow.add(pingServerBtn, "h 38!");
        appSettingsCard.add(serverBtnRow, "growx");

        appSettingsCard.add(UiFactory.divider(), "growx, gaptop 4, gapbottom 2");

        betaModeCheckBox = new JCheckBox("Бета-режим (симулятор GPS, пульс и «Вброс флеша»)");
        betaModeCheckBox.setOpaque(false);
        betaModeCheckBox.setForeground(ThemePalette.TEXT_PRIMARY);
        betaModeCheckBox.setFont(ThemeTypography.BODY_BOLD);
        betaModeCheckBox.setFocusPainted(false);
        betaModeCheckBox.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        betaModeCheckBox.addActionListener(e -> {
            if (!suppressBetaCallback && onToggleBetaMode != null) {
                onToggleBetaMode.accept(betaModeCheckBox.isSelected());
            }
        });
        appSettingsCard.add(betaModeCheckBox, "growx");

        JLabel betaHintLabel = UiFactory.mutedLabel(
                "Когда выключен: ПК работает как наблюдатель и администратор комнаты (без симуляции локации, шагов и пульса).");
        betaHintLabel.setFont(ThemeTypography.CAPTION);
        appSettingsCard.add(betaHintLabel, "growx");

        leftCol.add(appSettingsCard, "growx");

        // Right Column: Edit Profile + Future Integrations
        JPanel rightCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        rightCol.setOpaque(false);

        RoundedPanel editCard = UiFactory.card(
                new MigLayout("fillx, insets 22, wrap 1, gapy 8", "[grow, fill, 0::]", ""));
        editCard.add(UiFactory.sectionLabel("Редактировать профиль"));

        editCard.add(UiFactory.mutedLabel("Отображаемое имя"));
        displayNameField = UiFactory.textField("Например: Алексей Бегун");
        editCard.add(displayNameField, "growx");

        editCard.add(UiFactory.mutedLabel("О себе"));
        bioField = UiFactory.textField("Цели, темп, любимые маршруты...");
        editCard.add(bioField, "growx");

        editCard.add(UiFactory.mutedLabel("Любимая активность"));
        activityField = UiFactory.textField("Бег");
        editCard.add(activityField, "growx");

        editCard.add(UiFactory.mutedLabel("Вес (кг) — для расчёта калорий"));
        weightField = UiFactory.textField("70.0");
        editCard.add(weightField, "growx");

        editCard.add(UiFactory.mutedLabel("Цвет аватара"));
        JPanel swatchesRow = new JPanel(new MigLayout("insets 2 0 4 0, gap 8", "[]", "[]"));
        swatchesRow.setOpaque(false);
        for (String hex : AVATAR_COLORS) {
            JButton swatch = new JButton();
            swatch.setPreferredSize(new Dimension(28, 28));
            swatch.setMinimumSize(new Dimension(28, 28));
            swatch.setBackground(Color.decode(hex));
            swatch.setOpaque(true);
            swatch.setFocusPainted(false);
            swatch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            swatch.putClientProperty("colorHex", hex);
            swatch.addActionListener(e -> selectColor(hex));
            colorButtons.add(swatch);
            swatchesRow.add(swatch);
        }
        selectColor("#22C55E");
        editCard.add(swatchesRow, "growx");

        saveProfileBtn = UiFactory.primaryButton("Сохранить изменения");
        saveProfileBtn.addActionListener(e -> {
            if (onSaveProfile != null) {
                onSaveProfile.accept(new ProfileFormData(
                        displayNameField.getText() != null ? displayNameField.getText().trim() : "",
                        bioField.getText() != null ? bioField.getText().trim() : "",
                        selectedColor,
                        activityField.getText() != null ? activityField.getText().trim() : "Бег",
                        parseWeightKg()
                ));
            }
        });
        editCard.add(saveProfileBtn, "growx, h 40!, gaptop 4");
        rightCol.add(editCard, "growx");

        RoundedPanel settingsCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 8", "[grow, fill, 0::]", ""));
        settingsCard.add(UiFactory.sectionLabel("Интеграции (скоро)"));
        settingsCard.add(new ActionListRow(
                VectorIcons.Kind.EXPORT, ThemePalette.INFO,
                "Экспорт тренировок (GPX)", "Выгрузка треков для Strava и Garmin Connect",
                "Скоро", StatusBadge.Variant.NEUTRAL, () -> notifyNotImplemented("Экспорт GPX")), "growx");
        settingsCard.add(new ActionListRow(
                VectorIcons.Kind.WATCH, ThemePalette.PURPLE,
                "Подключить GPS-часы", "Garmin, Apple Watch, Coros и Polar",
                "Скоро", StatusBadge.Variant.PURPLE, () -> notifyNotImplemented("Подключение GPS-часов")), "growx");
        rightCol.add(settingsCard, "growx");

        columns.add(leftCol, "aligny top");
        columns.add(rightCol, "aligny top");
        add(columns, "growx");
    }

    private void selectColor(String hex) {
        this.selectedColor = hex;
        for (JButton b : colorButtons) {
            boolean active = hex.equals(b.getClientProperty("colorHex"));
            b.setBorder(BorderFactory.createLineBorder(active ? ThemePalette.TEXT_PRIMARY : ThemePalette.BORDER, active ? 2 : 1));
        }
    }

    private void notifyNotImplemented(String feature) {
        if (onNotImplemented != null) {
            onNotImplemented.accept(feature);
        }
    }

    public void renderSession(UserSession session) {
        if (session == null) {
            return;
        }
        String name = session.username() != null && !session.username().isBlank() ? session.username() : "Бегун";
        heroAvatar.setUsername(name);
        usernameLabel.setText(name);
        userMetaLabel.setText("@" + name + " • ID #" + (session.userId() != null ? session.userId() : "—"));
        heroCard.revalidate();
        heroCard.repaint();
    }

    private Double parseWeightKg() {
        String raw = weightField.getText() != null ? weightField.getText().trim().replace(',', '.') : "";
        if (raw.isEmpty()) {
            return null;
        }
        try {
            double val = Double.parseDouble(raw);
            return Double.isFinite(val) ? val : Double.NaN;
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static String formatWeight(double weightKg) {
        if (Math.abs(weightKg - Math.rint(weightKg)) < 1e-6) {
            return String.format(Locale.US, "%.0f", weightKg);
        }
        return String.format(Locale.US, "%.1f", weightKg);
    }

    public void renderProfile(UserProfile profile) {
        if (profile == null) {
            return;
        }
        String title = profile.effectiveName();
        heroAvatar.setUsername(title);
        heroAvatar.setAccentColor(profile.avatarColor());
        usernameLabel.setText(title);
        String weightStr = formatWeight(profile.effectiveWeightKg());
        userMetaLabel.setText("@" + profile.username() + " • ID #" + profile.id() + " • " + weightStr + " кг");
        bioPreviewLabel.setText(profile.bio() != null && !profile.bio().isBlank()
                ? profile.bio()
                : "Расскажите о своих целях в форме справа");
        activityBadge.setBadge(
                profile.favoriteActivity() != null && !profile.favoriteActivity().isBlank() ? profile.favoriteActivity() : "Бег",
                StatusBadge.Variant.INFO);

        displayNameField.setText(profile.displayName() != null ? profile.displayName() : "");
        bioField.setText(profile.bio() != null ? profile.bio() : "");
        activityField.setText(profile.favoriteActivity() != null ? profile.favoriteActivity() : "Бег");
        weightField.setText(weightStr);
        if (profile.avatarColor() != null && !profile.avatarColor().isBlank()) {
            selectColor(profile.avatarColor().toUpperCase());
        }
        heroCard.revalidate();
        heroCard.repaint();
        revalidate();
        repaint();
    }

    public void renderServerBaseUrl(String baseUrl) {
        if (baseUrl != null && !baseUrl.isBlank()) {
            serverUrlField.setText(baseUrl.trim());
        }
    }

    public void renderBetaMode(boolean betaMode) {
        suppressBetaCallback = true;
        try {
            betaModeCheckBox.setSelected(betaMode);
        } finally {
            suppressBetaCallback = false;
        }
    }

    public void setOnAuthPing(Runnable onAuthPing) { this.onAuthPing = onAuthPing; }
    public void setOnPing(Runnable onPing) { this.onPing = onPing; }
    public void setOnRefresh(Runnable onRefresh) { this.onRefresh = onRefresh; }
    public void setOnLogout(Runnable onLogout) { this.onLogout = onLogout; }
    public void setOnLogoutAll(Runnable onLogoutAll) { this.onLogoutAll = onLogoutAll; }
    public void setOnUpdateServerUrl(Consumer<String> onUpdateServerUrl) { this.onUpdateServerUrl = onUpdateServerUrl; }
    public void setOnToggleBetaMode(Consumer<Boolean> onToggleBetaMode) { this.onToggleBetaMode = onToggleBetaMode; }
    public void setOnSaveProfile(Consumer<ProfileFormData> onSaveProfile) { this.onSaveProfile = onSaveProfile; }
    public void setOnNotImplemented(Consumer<String> onNotImplemented) { this.onNotImplemented = onNotImplemented; }
}
