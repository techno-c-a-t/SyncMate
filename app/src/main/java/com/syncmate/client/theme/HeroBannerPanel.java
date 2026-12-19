package com.syncmate.client.theme;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * RoundedPanel with a subtle diagonal dark-emerald-to-slate gradient and hairline border.
 */
public class HeroBannerPanel extends RoundedPanel {

    private static final Color GRADIENT_START = new Color(16, 42, 34);
    private static final Color GRADIENT_END = ThemePalette.BG_SURFACE;
    private static final Color HERO_BORDER = new Color(34, 197, 94, 70);

    public HeroBannerPanel() {
        super(ThemeMetrics.RADIUS_CARD, GRADIENT_END, HERO_BORDER);
    }

    public HeroBannerPanel(LayoutManager layout) {
        super(layout, ThemeMetrics.RADIUS_CARD, GRADIENT_END, HERO_BORDER);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            GradientPaint gp = new GradientPaint(0, 0, GRADIENT_START, w, h, GRADIENT_END);
            g2.setPaint(gp);
            g2.fill(new RoundRectangle2D.Float(0, 0, w - 1f, h - 1f, ThemeMetrics.RADIUS_CARD, ThemeMetrics.RADIUS_CARD));

            g2.setColor(HERO_BORDER);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, ThemeMetrics.RADIUS_CARD, ThemeMetrics.RADIUS_CARD));
        } finally {
            g2.dispose();
        }
    }
}
