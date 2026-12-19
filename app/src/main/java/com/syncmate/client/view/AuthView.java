package com.syncmate.client.view;

import com.syncmate.client.model.PingStatus;
import com.syncmate.client.theme.BrandLogo;
import com.syncmate.client.theme.HeroBannerPanel;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.SegmentedControl;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemeMetrics;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Split authentication and server connectivity view.
 */
public class AuthView extends JPanel {

    private final RoundedPanel serverBar;
    private final StatusBadge serverBadge;
    private final JTextField serverUrlField;
    private final JButton pingButton;

    private final SegmentedControl modeControl;
    private final JTextField usernameField;
    private final JPasswordField passwordField;
    private final JButton devFillBtn;
    private final JButton submitBtn;
    private final JButton googleBtn;
    private final JTextArea errorLabel;

    private boolean registerMode = false;
    private BiConsumer<String, String> onLogin;
    private BiConsumer<String, String> onRegister;
    private Consumer<String> onPing;
    private Runnable onGoogleLogin;

    public AuthView() {
        super(new MigLayout("fill, insets 28", "[grow 52, fill, 0::]24[grow 48, fill, 0::]", "[grow, fill]"));
        setBackground(ThemePalette.BG_APP);

        // Left: Hero Banner
        HeroBannerPanel hero = new HeroBannerPanel(
                new MigLayout("fill, insets 26, wrap 1", "[grow, fill, 0::]", "[]18[]18[]push[]"));

        hero.add(new BrandLogo(), "align left");

        JLabel headline = new JLabel("<html>Тренируйся вместе.<br>Даже на расстоянии.</html>");
        headline.setFont(ThemeTypography.DISPLAY);
        headline.setForeground(ThemePalette.TEXT_PRIMARY);
        hero.add(headline, "growx");

        JPanel featuresPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        featuresPanel.setOpaque(false);
        featuresPanel.add(createFeatureRow(
                VectorIcons.Kind.RUNNER,
                "Совместные забеги",
                "Создавайте комнаты по инвайт-коду и синхронизируйте старт с командой."));
        featuresPanel.add(createFeatureRow(
                VectorIcons.Kind.TARGET,
                "Общая цель",
                "Задавайте дистанцию или темп и отслеживайте статус тренировки в реальном времени."));
        featuresPanel.add(createFeatureRow(
                VectorIcons.Kind.SHIELD,
                "Надежная сессия",
                "JWT-авторизация с автоматическим обновлением токена и контролем устройств."));
        hero.add(featuresPanel, "growx");

        // Server connection bar at bottom of hero
        serverBar = new RoundedPanel(
                new MigLayout("insets 12 14 12 14, gap 10, fillx", "[][grow, fill, 0::][]", "[center]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE,
                ThemePalette.BORDER);
        serverBadge = UiFactory.badge("Проверка...", StatusBadge.Variant.NEUTRAL);
        serverUrlField = UiFactory.textField("https://syncmate.technocat.cc");
        serverUrlField.setText("https://syncmate.technocat.cc");
        pingButton = UiFactory.iconButton(VectorIcons.Kind.REFRESH, "Проверить связь");
        pingButton.addActionListener(e -> {
            if (onPing != null) {
                onPing.accept(getServerUrl());
            }
        });
        serverBar.add(serverBadge);
        serverBar.add(serverUrlField, "growx");
        serverBar.add(pingButton);
        hero.add(serverBar, "growx");

        add(hero, "grow");

        // Right: Centered Auth Card
        JPanel rightCol = new JPanel(new MigLayout("fill, insets 0", "[center]", "[center]"));
        rightCol.setOpaque(false);

        RoundedPanel authCard = UiFactory.card(
                new MigLayout("fillx, insets 28, wrap 1, gapy 12", "[grow, fill]", ""));
        authCard.setOpaque(false);

        modeControl = new SegmentedControl(List.of("Вход", "Регистрация"));
        modeControl.setOnSelected(idx -> setMode(idx == 1));
        authCard.add(modeControl, "growx, gapbottom 4");

        JLabel userLbl = UiFactory.mutedLabel("Имя пользователя");
        usernameField = UiFactory.textField("alex_runner");
        authCard.add(userLbl);
        authCard.add(usernameField, "growx");

        JLabel passLbl = UiFactory.mutedLabel("Пароль");
        passwordField = UiFactory.passwordField("••••••••");
        passwordField.addActionListener(e -> submit());
        authCard.add(passLbl);
        authCard.add(passwordField, "growx");

        errorLabel = UiFactory.wrappedLabel("", ThemeTypography.CAPTION, ThemePalette.DANGER);
        errorLabel.setVisible(false);
        authCard.add(errorLabel, "growx, hidemode 3");

        submitBtn = UiFactory.primaryButton("Войти в SyncMate");
        submitBtn.addActionListener(e -> submit());
        authCard.add(submitBtn, "growx, h 42!, gaptop 4");

        googleBtn = UiFactory.secondaryButton("Войти через Google");
        googleBtn.setVisible(false);
        googleBtn.addActionListener(e -> {
            if (onGoogleLogin != null) onGoogleLogin.run();
        });
        authCard.add(googleBtn, "growx, h 40!, hidemode 3");

        devFillBtn = UiFactory.ghostButton("Подставить тестовый аккаунт (alex_runner)");
        devFillBtn.addActionListener(e -> {
            usernameField.setText("alex_runner");
            passwordField.setText("password123");
            setError(null);
        });
        authCard.add(devFillBtn, "align center, gaptop 2");

        rightCol.add(authCard, "w 400!, align center center");
        add(rightCol, "grow");
    }

    private JPanel createFeatureRow(VectorIcons.Kind icon, String title, String description) {
        JPanel row = new JPanel(new MigLayout("insets 0, gap 12, fillx", "[][grow]", "[]"));
        row.setOpaque(false);

        RoundedPanel iconBox = new RoundedPanel(
                new MigLayout("fill, insets 0", "[center]", "[center]"),
                10,
                ThemePalette.ACCENT_SOFT,
                null);
        iconBox.setPreferredSize(new java.awt.Dimension(36, 36));
        iconBox.setMinimumSize(new java.awt.Dimension(36, 36));
        iconBox.add(new JLabel(VectorIcons.of(icon, 18, ThemePalette.ACCENT)));

        JPanel textCol = new JPanel(new MigLayout("insets 0, gap 2, wrap 1, fillx", "[grow, fill, 0::]", ""));
        textCol.setOpaque(false);
        JLabel titleLbl = new JLabel(title);
        titleLbl.setFont(ThemeTypography.BODY_BOLD);
        titleLbl.setForeground(ThemePalette.TEXT_PRIMARY);
        JLabel descLbl = new JLabel("<html><body style='width: 340px'>" + description + "</body></html>");
        descLbl.setFont(ThemeTypography.CAPTION);
        descLbl.setForeground(ThemePalette.TEXT_SECONDARY);
        textCol.add(titleLbl, "growx");
        textCol.add(descLbl, "growx");

        row.add(iconBox, "aligny top");
        row.add(textCol, "growx, aligny center");
        return row;
    }

    private void setMode(boolean register) {
        this.registerMode = register;
        submitBtn.setText(register ? "Создать аккаунт" : "Войти в SyncMate");
        setError(null);
    }

    private void submit() {
        String username = usernameField.getText() != null ? usernameField.getText().trim() : "";
        String password = new String(passwordField.getPassword());
        if (registerMode) {
            if (onRegister != null) {
                onRegister.accept(username, password);
            }
        } else {
            if (onLogin != null) {
                onLogin.accept(username, password);
            }
        }
    }

    public String getServerUrl() {
        return serverUrlField.getText() != null ? serverUrlField.getText().trim() : "";
    }

    public void setServerUrl(String serverUrl) {
        if (serverUrl != null && !serverUrl.isBlank()) {
            serverUrlField.setText(serverUrl.trim());
        }
    }

    public void renderPing(PingStatus status) {
        if (status != null && status.reachable()) {
            serverBadge.setBadge("Онлайн • " + status.latencyMs() + " мс", StatusBadge.Variant.SUCCESS);
        } else {
            serverBadge.setBadge("Нет связи", StatusBadge.Variant.DANGER);
        }
        serverBar.revalidate();
        serverBar.repaint();
    }

    public void setError(String message) {
        if (message == null || message.isBlank()) {
            errorLabel.setText("");
            errorLabel.setVisible(false);
        } else {
            errorLabel.setText(message);
            errorLabel.setVisible(true);
        }
        revalidate();
        repaint();
    }

    public void setLoading(boolean loading) {
        submitBtn.setEnabled(!loading);
        googleBtn.setEnabled(!loading);
        usernameField.setEnabled(!loading);
        passwordField.setEnabled(!loading);
        pingButton.setEnabled(!loading);
        devFillBtn.setEnabled(!loading);
        submitBtn.setText(loading
                ? "Подождите..."
                : (registerMode ? "Создать аккаунт" : "Войти в SyncMate"));
    }

    public void setGoogleAuthAvailable(boolean available) {
        googleBtn.setVisible(available);
        revalidate();
        repaint();
    }

    public void setOnGoogleLogin(Runnable onGoogleLogin) {
        this.onGoogleLogin = onGoogleLogin;
    }

    public void setOnLogin(BiConsumer<String, String> onLogin) {
        this.onLogin = onLogin;
    }

    public void setOnRegister(BiConsumer<String, String> onRegister) {
        this.onRegister = onRegister;
    }

    public void setOnPing(Consumer<String> onPing) {
        this.onPing = onPing;
    }
}
