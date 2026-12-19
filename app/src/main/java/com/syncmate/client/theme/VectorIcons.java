package com.syncmate.client.theme;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Crisp HiDPI Java2D Lucide-style vector icons.
 */
public final class VectorIcons {

    public enum Kind {
        PULSE_LOGO,
        RUNNER,
        USER,
        HISTORY,
        FRIENDS,
        SPARK,
        PLAY,
        STOP,
        TARGET,
        COPY,
        REFRESH,
        LOGOUT,
        TERMINAL,
        SHIELD,
        LOCK,
        PLUS,
        KEY,
        CHEVRON_RIGHT,
        CROWN,
        CHAT,
        BAN,
        SETTINGS,
        WATCH,
        BELL,
        EXPORT,
        CHECK
    }

    private VectorIcons() {}

    public static Icon of(Kind kind, int size, Color color) {
        return new VectorIcon(kind, size, color);
    }

    private static final class VectorIcon implements Icon {
        private final Kind kind;
        private final int size;
        private final Color color;

        VectorIcon(Kind kind, int size, Color color) {
            this.kind = kind != null ? kind : Kind.PULSE_LOGO;
            this.size = Math.max(8, size);
            this.color = color != null ? color : ThemePalette.TEXT_PRIMARY;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                double scale = size / 24.0;
                g2.scale(scale, scale);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.75f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                drawKind(g2, kind);
            } finally {
                g2.dispose();
            }
        }

        private static void drawKind(Graphics2D g2, Kind kind) {
            switch (kind) {
                case PULSE_LOGO -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(2, 12);
                    p.lineTo(6, 12);
                    p.lineTo(9, 4);
                    p.lineTo(15, 20);
                    p.lineTo(18, 12);
                    p.lineTo(22, 12);
                    g2.draw(p);
                }
                case RUNNER -> {
                    g2.draw(new Ellipse2D.Float(13, 3, 3, 3));
                    Path2D p = new Path2D.Float();
                    p.moveTo(7, 10);
                    p.lineTo(11, 8);
                    p.lineTo(14, 10);
                    p.lineTo(18, 9);
                    p.moveTo(12, 9);
                    p.lineTo(10, 14);
                    p.lineTo(6, 19);
                    p.moveTo(10, 14);
                    p.lineTo(14, 16);
                    p.lineTo(16, 21);
                    g2.draw(p);
                }
                case USER -> {
                    g2.draw(new Ellipse2D.Float(8, 3, 8, 8));
                    Path2D p = new Path2D.Float();
                    p.moveTo(4, 21);
                    p.curveTo(4, 16.5, 7.5, 14, 12, 14);
                    p.curveTo(16.5, 14, 20, 16.5, 20, 21);
                    g2.draw(p);
                }
                case HISTORY -> {
                    g2.draw(new Arc2D.Float(4, 4, 16, 16, 140, 280, Arc2D.OPEN));
                    Path2D arrow = new Path2D.Float();
                    arrow.moveTo(4, 4);
                    arrow.lineTo(4, 9);
                    arrow.lineTo(9, 9);
                    g2.draw(arrow);
                    Path2D hands = new Path2D.Float();
                    hands.moveTo(12, 8);
                    hands.lineTo(12, 12);
                    hands.lineTo(15, 14);
                    g2.draw(hands);
                }
                case FRIENDS -> {
                    g2.draw(new Ellipse2D.Float(5, 5, 6, 6));
                    g2.draw(new Ellipse2D.Float(14, 6, 5, 5));
                    Path2D p1 = new Path2D.Float();
                    p1.moveTo(2, 20);
                    p1.curveTo(2, 16.5, 4.8, 14.5, 8, 14.5);
                    p1.curveTo(11.2, 14.5, 14, 16.5, 14, 20);
                    g2.draw(p1);
                    Path2D p2 = new Path2D.Float();
                    p2.moveTo(15, 14.5);
                    p2.curveTo(18, 14.5, 21, 16.5, 21, 20);
                    g2.draw(p2);
                }
                case SPARK -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(12, 2);
                    p.lineTo(14.5, 9.5);
                    p.lineTo(22, 12);
                    p.lineTo(14.5, 14.5);
                    p.lineTo(12, 22);
                    p.lineTo(9.5, 14.5);
                    p.lineTo(2, 12);
                    p.lineTo(9.5, 9.5);
                    p.closePath();
                    g2.draw(p);
                }
                case PLAY -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(7, 5);
                    p.lineTo(19, 12);
                    p.lineTo(7, 19);
                    p.closePath();
                    g2.draw(p);
                }
                case STOP -> g2.draw(new RoundRectangle2D.Float(6, 6, 12, 12, 2, 2));
                case TARGET -> {
                    g2.draw(new Ellipse2D.Float(3, 3, 18, 18));
                    g2.draw(new Ellipse2D.Float(7, 7, 10, 10));
                    g2.draw(new Ellipse2D.Float(11, 11, 2, 2));
                }
                case COPY -> {
                    g2.draw(new RoundRectangle2D.Float(9, 9, 11, 11, 2, 2));
                    Path2D p = new Path2D.Float();
                    p.moveTo(5, 15);
                    p.lineTo(4, 15);
                    p.curveTo(3.4, 15, 3, 14.6, 3, 14);
                    p.lineTo(3, 4);
                    p.curveTo(3, 3.4, 3.4, 3, 4, 3);
                    p.lineTo(14, 3);
                    p.curveTo(14.6, 3, 15, 3.4, 15, 4);
                    p.lineTo(15, 5);
                    g2.draw(p);
                }
                case REFRESH -> {
                    g2.draw(new Arc2D.Float(4, 4, 16, 16, 40, 270, Arc2D.OPEN));
                    Path2D p = new Path2D.Float();
                    p.moveTo(16, 4);
                    p.lineTo(20, 4);
                    p.lineTo(20, 8);
                    g2.draw(p);
                }
                case LOGOUT -> {
                    Path2D door = new Path2D.Float();
                    door.moveTo(9, 21);
                    door.lineTo(5, 21);
                    door.curveTo(3.9, 21, 3, 20.1, 3, 19);
                    door.lineTo(3, 5);
                    door.curveTo(3, 3.9, 3.9, 3, 5, 3);
                    door.lineTo(9, 3);
                    g2.draw(door);
                    Path2D arrow = new Path2D.Float();
                    arrow.moveTo(16, 17);
                    arrow.lineTo(21, 12);
                    arrow.lineTo(16, 7);
                    arrow.moveTo(21, 12);
                    arrow.lineTo(9, 12);
                    g2.draw(arrow);
                }
                case TERMINAL -> {
                    g2.draw(new RoundRectangle2D.Float(3, 4, 18, 16, 3, 3));
                    Path2D p = new Path2D.Float();
                    p.moveTo(7, 9);
                    p.lineTo(10, 12);
                    p.lineTo(7, 15);
                    p.moveTo(12, 15);
                    p.lineTo(17, 15);
                    g2.draw(p);
                }
                case SHIELD -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(12, 2);
                    p.lineTo(20, 5.5);
                    p.lineTo(20, 11.5);
                    p.curveTo(20, 16.5, 16.5, 20.2, 12, 22);
                    p.curveTo(7.5, 20.2, 4, 16.5, 4, 11.5);
                    p.lineTo(4, 5.5);
                    p.closePath();
                    g2.draw(p);
                }
                case LOCK -> {
                    g2.draw(new RoundRectangle2D.Float(5, 11, 14, 10, 2, 2));
                    g2.draw(new Arc2D.Float(8, 4, 8, 11, 0, 180, Arc2D.OPEN));
                }
                case PLUS -> {
                    g2.draw(new Line2D.Float(12, 5, 12, 19));
                    g2.draw(new Line2D.Float(5, 12, 19, 12));
                }
                case KEY -> {
                    g2.draw(new Ellipse2D.Float(3, 8, 7, 7));
                    Path2D p = new Path2D.Float();
                    p.moveTo(10, 11.5);
                    p.lineTo(21, 11.5);
                    p.moveTo(17, 11.5);
                    p.lineTo(17, 15);
                    p.moveTo(20, 11.5);
                    p.lineTo(20, 14);
                    g2.draw(p);
                }
                case CHEVRON_RIGHT -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(9, 6);
                    p.lineTo(15, 12);
                    p.lineTo(9, 18);
                    g2.draw(p);
                }
                case CROWN -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(3, 18);
                    p.lineTo(5, 7);
                    p.lineTo(9.5, 12);
                    p.lineTo(12, 5);
                    p.lineTo(14.5, 12);
                    p.lineTo(19, 7);
                    p.lineTo(21, 18);
                    p.closePath();
                    g2.draw(p);
                }
                case CHAT -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(21, 11.5);
                    p.curveTo(21, 16, 17, 19, 12, 19);
                    p.curveTo(10.4, 19, 8.9, 18.7, 7.6, 18.1);
                    p.lineTo(3, 20);
                    p.lineTo(4.3, 15.8);
                    p.curveTo(3.5, 14.5, 3, 13.1, 3, 11.5);
                    p.curveTo(3, 7, 7, 4, 12, 4);
                    p.curveTo(17, 4, 21, 7, 21, 11.5);
                    g2.draw(p);
                }
                case BAN -> {
                    g2.draw(new Ellipse2D.Float(3, 3, 18, 18));
                    g2.draw(new Line2D.Float(6, 6, 18, 18));
                }
                case SETTINGS -> {
                    g2.draw(new Ellipse2D.Float(9, 9, 6, 6));
                    g2.draw(new Ellipse2D.Float(4, 4, 16, 16));
                }
                case WATCH -> {
                    g2.draw(new Ellipse2D.Float(6, 6, 12, 12));
                    Path2D p = new Path2D.Float();
                    p.moveTo(9, 6);
                    p.lineTo(9.5, 3);
                    p.lineTo(14.5, 3);
                    p.lineTo(15, 6);
                    p.moveTo(9, 18);
                    p.lineTo(9.5, 21);
                    p.lineTo(14.5, 21);
                    p.lineTo(15, 18);
                    p.moveTo(12, 9);
                    p.lineTo(12, 12);
                    p.lineTo(14, 13.5);
                    g2.draw(p);
                }
                case BELL -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(6, 16);
                    p.lineTo(6, 10);
                    p.curveTo(6, 6.7, 8.7, 4, 12, 4);
                    p.curveTo(15.3, 4, 18, 6.7, 18, 10);
                    p.lineTo(18, 16);
                    p.lineTo(20, 18);
                    p.lineTo(4, 18);
                    p.closePath();
                    g2.draw(p);
                    g2.draw(new Arc2D.Float(10, 18, 4, 3, 180, 180, Arc2D.OPEN));
                }
                case EXPORT -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(12, 15);
                    p.lineTo(12, 4);
                    p.moveTo(8, 8);
                    p.lineTo(12, 4);
                    p.lineTo(16, 8);
                    p.moveTo(4, 15);
                    p.lineTo(4, 19);
                    p.curveTo(4, 19.6, 4.4, 20, 5, 20);
                    p.lineTo(19, 20);
                    p.curveTo(19.6, 20, 20, 19.6, 20, 19);
                    p.lineTo(20, 15);
                    g2.draw(p);
                }
                case CHECK -> {
                    Path2D p = new Path2D.Float();
                    p.moveTo(5, 12.5);
                    p.lineTo(10, 17.5);
                    p.lineTo(19, 7);
                    g2.draw(p);
                }
            }
        }
    }
}
