package com.syncmate.client.theme;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * Pill-shaped status badge with soft semantic background and bold caption text.
 */
public class StatusBadge extends JLabel {

    public enum Variant {
        NEUTRAL,
        SUCCESS,
        INFO,
        WARNING,
        DANGER,
        PURPLE
    }

    private Color pillBackground = ThemePalette.BG_SURFACE_ALT;

    public StatusBadge(String text, Variant variant) {
        setOpaque(false);
        setFont(ThemeTypography.CAPTION.deriveFont(Font.BOLD));
        setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        setBadge(text, variant);
    }

    public void setBadge(String text, Variant variant) {
        setText(text);
        Variant v = variant != null ? variant : Variant.NEUTRAL;
        switch (v) {
            case SUCCESS -> {
                pillBackground = ThemePalette.ACCENT_SOFT;
                setForeground(ThemePalette.ACCENT);
            }
            case INFO -> {
                pillBackground = ThemePalette.INFO_SOFT;
                setForeground(ThemePalette.INFO);
            }
            case WARNING -> {
                pillBackground = ThemePalette.WARNING_SOFT;
                setForeground(ThemePalette.WARNING);
            }
            case DANGER -> {
                pillBackground = ThemePalette.DANGER_SOFT;
                setForeground(ThemePalette.DANGER);
            }
            case PURPLE -> {
                pillBackground = ThemePalette.PURPLE_SOFT;
                setForeground(ThemePalette.PURPLE);
            }
            case NEUTRAL -> {
                pillBackground = ThemePalette.BG_SURFACE_ALT;
                setForeground(ThemePalette.TEXT_SECONDARY);
            }
        }
        revalidate();
        if (getParent() != null) {
            getParent().revalidate();
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(pillBackground);
            float arc = getHeight();
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
    }
}
