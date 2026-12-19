package com.syncmate.client.view;

import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ToastOverlay;

import javax.swing.JFrame;
import javax.swing.JPanel;
import java.awt.CardLayout;
import java.awt.Dimension;

/**
 * Main application window hosting AuthView, AppShellView, and ToastOverlay.
 */
public class MainFrame extends JFrame {

    private static final String CARD_AUTH = "AUTH";
    private static final String CARD_SHELL = "SHELL";

    private final CardLayout cardLayout;
    private final JPanel rootPanel;
    private final AuthView authView;
    private final AppShellView shellView;
    private final ToastOverlay toastOverlay;

    public MainFrame() {
        super("SyncMate — Distance divides. Training unites.");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1180, 760);
        setMinimumSize(new Dimension(940, 640));
        setLocationRelativeTo(null);

        cardLayout = new CardLayout();
        rootPanel = new JPanel(cardLayout);
        rootPanel.setBackground(ThemePalette.BG_APP);

        authView = new AuthView();
        shellView = new AppShellView();

        rootPanel.add(authView, CARD_AUTH);
        rootPanel.add(shellView, CARD_SHELL);
        setContentPane(rootPanel);

        toastOverlay = new ToastOverlay();
        setGlassPane(toastOverlay);
        toastOverlay.setVisible(true);

        showAuth();
    }

    public void showAuth() {
        cardLayout.show(rootPanel, CARD_AUTH);
    }

    public void showShell() {
        cardLayout.show(rootPanel, CARD_SHELL);
    }

    public AuthView getAuthView() {
        return authView;
    }

    public AppShellView getShellView() {
        return shellView;
    }

    public void showToast(String title, String message, ToastOverlay.Type type) {
        toastOverlay.showToast(title, message, type);
    }
}
