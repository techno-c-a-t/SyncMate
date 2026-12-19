package com.syncmate.client.theme;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * Floating bottom-right toast notification overlay.
 */
public class ToastOverlay extends JComponent {

    public enum Type {
        INFO,
        SUCCESS,
        WARNING,
        ERROR,
        NOT_IMPLEMENTED
    }

    private static final int DISMISS_DELAY_MS = 3500;
    private static final int TOAST_WIDTH = 340;
    private static final int MARGIN = 20;

    private final JPanel toastCard;
    private final JPanel accentBar;
    private final JLabel titleLabel;
    private final JLabel messageLabel;
    private Timer dismissTimer;

    public ToastOverlay() {
        setLayout(null);
        setOpaque(false);

        toastCard = new RoundedPanel(ThemeMetrics.RADIUS_CARD, ThemePalette.BG_SURFACE_ALT, ThemePalette.BORDER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(new Color(0, 0, 0, 75));
                    g2.fill(new RoundRectangle2D.Float(2, 3, getWidth() - 2f, getHeight() - 2f,
                            ThemeMetrics.RADIUS_CARD, ThemeMetrics.RADIUS_CARD));
                } finally {
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        toastCard.setLayout(new BorderLayout(12, 0));
        toastCard.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        toastCard.setVisible(false);

        accentBar = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(getBackground());
                    g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 4, 4));
                } finally {
                    g2.dispose();
                }
            }
        };
        accentBar.setOpaque(false);
        accentBar.setPreferredSize(new Dimension(4, 32));

        JPanel textCol = new JPanel();
        textCol.setOpaque(false);
        textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));

        titleLabel = new JLabel();
        titleLabel.setFont(ThemeTypography.BODY_BOLD);
        titleLabel.setForeground(ThemePalette.TEXT_PRIMARY);

        messageLabel = new JLabel();
        messageLabel.setFont(ThemeTypography.CAPTION);
        messageLabel.setForeground(ThemePalette.TEXT_SECONDARY);

        textCol.add(titleLabel);
        textCol.add(Box.createVerticalStrut(3));
        textCol.add(messageLabel);

        toastCard.add(accentBar, BorderLayout.WEST);
        toastCard.add(textCol, BorderLayout.CENTER);
        add(toastCard);
    }

    public void showToast(String title, String message, Type type) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showToast(title, message, type));
            return;
        }

        Type t = type != null ? type : Type.INFO;
        Color barColor = switch (t) {
            case SUCCESS -> ThemePalette.ACCENT;
            case WARNING -> ThemePalette.WARNING;
            case ERROR -> ThemePalette.DANGER;
            case NOT_IMPLEMENTED -> ThemePalette.PURPLE;
            case INFO -> ThemePalette.INFO;
        };

        accentBar.setBackground(barColor);
        titleLabel.setText(title != null ? title : "");
        messageLabel.setText(message != null ? "<html><body style='width:250px'>" + escapeHtml(message) + "</body></html>" : "");

        toastCard.setVisible(true);
        layoutToast();
        revalidate();
        repaint();

        if (dismissTimer != null && dismissTimer.isRunning()) {
            dismissTimer.stop();
        }
        dismissTimer = new Timer(DISMISS_DELAY_MS, e -> {
            toastCard.setVisible(false);
            repaint();
        });
        dismissTimer.setRepeats(false);
        dismissTimer.start();
    }

    @Override
    public void doLayout() {
        super.doLayout();
        layoutToast();
    }

    private void layoutToast() {
        if (!toastCard.isVisible()) {
            return;
        }
        Dimension pref = toastCard.getPreferredSize();
        int w = Math.max(TOAST_WIDTH, pref.width);
        int h = Math.max(60, pref.height);
        int x = Math.max(MARGIN, getWidth() - w - MARGIN);
        int y = Math.max(MARGIN, getHeight() - h - MARGIN);
        toastCard.setBounds(x, y, w, h);
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
