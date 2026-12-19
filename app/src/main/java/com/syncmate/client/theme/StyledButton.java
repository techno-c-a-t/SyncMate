package com.syncmate.client.theme;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/**
 * Custom anti-aliased rounded button with consistent borders, hover, pressed, and disabled states.
 */
public class StyledButton extends JButton {

    public enum Variant {
        PRIMARY,
        SECONDARY,
        DANGER,
        DANGER_OUTLINE,
        GHOST,
        ICON
    }

    private final Variant variant;
    private final int radius;
    private boolean hovered = false;

    public StyledButton(String text, Variant variant) {
        super(text);
        this.variant = variant;
        this.radius = (variant == Variant.ICON) ? 8 : ThemeMetrics.RADIUS_INPUT;

        setOpaque(false);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(ThemeTypography.BODY_BOLD);

        if (variant == Variant.ICON) {
            setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            Dimension d = new Dimension(36, 36);
            setPreferredSize(d);
            setMinimumSize(d);
        } else {
            setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        }

        applyForeground();

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hovered = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hovered = false;
                repaint();
            }
        });
    }

    public StyledButton(Icon icon, Variant variant) {
        this("", variant);
        setIcon(icon);
    }

    @Override
    public void setEnabled(boolean b) {
        super.setEnabled(b);
        applyForeground();
        setCursor(b ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
        repaint();
    }

    private void applyForeground() {
        if (!isEnabled()) {
            setForeground(ThemePalette.TEXT_MUTED);
            return;
        }
        switch (variant) {
            case PRIMARY -> setForeground(ThemePalette.BG_APP);
            case SECONDARY, DANGER -> setForeground(ThemePalette.TEXT_PRIMARY);
            case DANGER_OUTLINE -> setForeground(ThemePalette.DANGER);
            case GHOST, ICON -> setForeground(ThemePalette.TEXT_SECONDARY);
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            float arc = Math.min(radius, Math.min(w, h));

            Color fill = resolveFill();
            Color border = resolveBorder();

            if (fill != null) {
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, 0, w - 1f, h - 1f, arc, arc));
            }
            if (border != null) {
                g2.setColor(border);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc));
            }
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
    }

    private Color resolveFill() {
        boolean pressed = isEnabled() && getModel().isArmed() && getModel().isPressed();
        boolean hover = isEnabled() && hovered;

        if (!isEnabled()) {
            return switch (variant) {
                case PRIMARY, SECONDARY, DANGER -> ThemePalette.BG_SURFACE_ALT;
                case DANGER_OUTLINE, GHOST, ICON -> null;
            };
        }

        return switch (variant) {
            case PRIMARY -> pressed ? new Color(21, 128, 61)
                    : (hover ? ThemePalette.ACCENT_HOVER : ThemePalette.ACCENT);
            case SECONDARY -> pressed ? ThemePalette.BG_SURFACE
                    : (hover ? ThemePalette.BG_SURFACE_HOVER : ThemePalette.BG_SURFACE_ALT);
            case DANGER -> pressed ? new Color(185, 28, 28)
                    : (hover ? ThemePalette.DANGER_HOVER : ThemePalette.DANGER);
            case DANGER_OUTLINE -> pressed ? new Color(239, 68, 68, 60)
                    : (hover ? ThemePalette.DANGER_SOFT : new Color(239, 68, 68, 16));
            case GHOST -> pressed ? ThemePalette.BG_SURFACE_HOVER
                    : (hover ? ThemePalette.BG_SURFACE_ALT : null);
            case ICON -> pressed ? ThemePalette.BG_SURFACE_HOVER
                    : (hover ? ThemePalette.BG_SURFACE_HOVER : ThemePalette.BG_SURFACE_ALT);
        };
    }

    private Color resolveBorder() {
        if (!isEnabled()) {
            return switch (variant) {
                case PRIMARY, SECONDARY, DANGER, DANGER_OUTLINE, ICON -> ThemePalette.BORDER;
                case GHOST -> null;
            };
        }
        return switch (variant) {
            case SECONDARY, ICON -> hovered ? new Color(56, 72, 102) : ThemePalette.BORDER;
            case DANGER_OUTLINE -> hovered ? ThemePalette.DANGER : new Color(239, 68, 68, 145);
            case PRIMARY, DANGER, GHOST -> null;
        };
    }
}
