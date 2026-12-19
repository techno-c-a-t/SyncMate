package com.syncmate.client.theme;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * A JPanel with anti-aliased rounded corners and an optional 1px hairline border.
 */
public class RoundedPanel extends JPanel {

    private int radius;
    private Color fillColor;
    private Color borderColor;

    public RoundedPanel() {
        this(ThemeMetrics.RADIUS_CARD, ThemePalette.BG_SURFACE, ThemePalette.BORDER);
    }

    public RoundedPanel(int radius, Color fill, Color borderColor) {
        this.radius = radius;
        this.fillColor = fill;
        this.borderColor = borderColor;
        setOpaque(false);
    }

    public RoundedPanel(LayoutManager layout, int radius, Color fill, Color borderColor) {
        super(layout);
        this.radius = radius;
        this.fillColor = fill;
        this.borderColor = borderColor;
        setOpaque(false);
    }

    public void setFillColor(Color fillColor) {
        this.fillColor = fillColor;
        repaint();
    }

    public void setBorderColor(Color borderColor) {
        this.borderColor = borderColor;
        repaint();
    }

    public void setRadius(int radius) {
        this.radius = radius;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            float arc = Math.min(radius, Math.min(w, h));
            if (fillColor != null) {
                g2.setColor(fillColor);
                g2.fill(new RoundRectangle2D.Float(0, 0, w - 1f, h - 1f, arc, arc));
            }
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc));
            }
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
    }
}
