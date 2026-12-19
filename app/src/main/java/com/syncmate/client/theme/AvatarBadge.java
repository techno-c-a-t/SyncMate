package com.syncmate.client.theme;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.util.Locale;

/**
 * Circular anti-aliased gradient avatar displaying 1-2 uppercase initials and a subtle accent ring.
 */
public class AvatarBadge extends JComponent {

    private final int size;
    private String initials = "SM";
    private Color customAccent;

    public AvatarBadge(int size) {
        this.size = Math.max(24, size);
        setOpaque(false);
        Dimension d = new Dimension(this.size, this.size);
        setPreferredSize(d);
        setMinimumSize(d);
        setMaximumSize(d);
    }

    public void setUsername(String username) {
        this.initials = extractInitials(username);
        repaint();
    }

    public void setAccentColor(String hexColor) {
        if (hexColor == null || hexColor.isBlank()) {
            this.customAccent = null;
        } else {
            try {
                this.customAccent = Color.decode(hexColor.trim());
            } catch (NumberFormatException ignored) {
                this.customAccent = null;
            }
        }
        repaint();
    }

    private static String extractInitials(String username) {
        if (username == null || username.isBlank()) {
            return "SM";
        }
        String clean = username.trim();
        String[] parts = clean.split("[\\s_.-]+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return (parts[0].substring(0, 1) + parts[1].substring(0, 1)).toUpperCase(Locale.ROOT);
        }
        if (clean.length() >= 2) {
            return clean.substring(0, 2).toUpperCase(Locale.ROOT);
        }
        return clean.toUpperCase(Locale.ROOT);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            int d = Math.min(w, h) - 2;
            int x = (w - d) / 2;
            int y = (h - d) / 2;

            Color base = customAccent != null ? customAccent : new Color(22, 163, 74);
            GradientPaint gp = new GradientPaint(
                    x, y, new Color(base.getRed(), base.getGreen(), base.getBlue(), 95),
                    x + d, y + d, new Color(14, 116, 144, 90));
            g2.setPaint(gp);
            g2.fill(new Ellipse2D.Float(x, y, d, d));

            g2.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), 175));
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new Ellipse2D.Float(x + 0.5f, y + 0.5f, d - 1f, d - 1f));

            int fontSize = Math.max(10, Math.round(d * 0.36f));
            g2.setFont(new Font(ThemeTypography.SANS_FAMILY, Font.BOLD, fontSize));
            g2.setColor(ThemePalette.TEXT_PRIMARY);
            FontMetrics fm = g2.getFontMetrics();
            int tx = x + (d - fm.stringWidth(initials)) / 2;
            int ty = y + (d - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(initials, tx, ty);
        } finally {
            g2.dispose();
        }
    }
}
