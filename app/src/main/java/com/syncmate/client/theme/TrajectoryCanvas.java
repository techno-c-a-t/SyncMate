package com.syncmate.client.theme;

import com.syncmate.telemetry.proto.TrackCoordProto;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Anti-aliased Java2D canvas rendering a participant's local metric trajectory shape
 * using smooth centripetal Catmull-Rom to cubic Bezier splines with geometry caching.
 */
public class TrajectoryCanvas extends JComponent {

    private static final double METERS_PER_DEG_LAT = 111_320.0;
    private static final double MIN_SPAN_METERS = 24.0;
    private static final double PADDING_PX = 18.0;
    private static final double MIN_SCREEN_STEP_PX = 0.5;
    private static final Color BG_CANVAS = Color.decode("#0B111E");
    private static final Color GRID_COLOR = new Color(148, 163, 184, 22);
    private static final Color SCALE_COLOR = new Color(148, 163, 184, 140);
    private static final double[] NICE_SCALES_METERS = {5, 10, 20, 50, 100, 200, 500, 1000, 2000, 5000};

    private List<TrackCoordProto> track = List.of();
    private Double interpLat;
    private Double interpLon;
    private Color accentColor = ThemePalette.ACCENT;

    // Cached geometry (rebuilt only when track/head or component dimensions change)
    private boolean geometryDirty = true;
    private int cachedWidth = -1;
    private int cachedHeight = -1;
    private Path2D.Double cachedPath;
    private final List<Ellipse2D.Double> gapMarkers = new ArrayList<>();
    private int cachedPointCount = 0;
    private double cachedStartX;
    private double cachedStartY;
    private double cachedHeadX;
    private double cachedHeadY;
    private double cachedScale;

    public TrajectoryCanvas() {
        setOpaque(false);
        setPreferredSize(new Dimension(240, 155));
        setMinimumSize(new Dimension(120, 120));
    }

    public void setTrack(List<TrackCoordProto> track, Double interpLat, Double interpLon, String accentHex) {
        List<TrackCoordProto> safeTrack = track != null ? List.copyOf(track) : List.of();
        Color nextAccent = parseAccentColor(accentHex);

        boolean trackChanged = !this.track.equals(safeTrack)
                || !Objects.equals(this.interpLat, interpLat)
                || !Objects.equals(this.interpLon, interpLon);
        boolean colorChanged = !Objects.equals(this.accentColor, nextAccent);

        if (trackChanged) {
            this.track = safeTrack;
            this.interpLat = interpLat;
            this.interpLon = interpLon;
            this.geometryDirty = true;
        }
        if (colorChanged) {
            this.accentColor = nextAccent;
        }
        if (trackChanged || colorChanged) {
            repaint();
        }
    }

    /**
     * Exposes the currently cached Bezier trajectory path (primarily for diagnostics and tests).
     */
    public Path2D getCachedPath() {
        return cachedPath;
    }

    private static Color parseAccentColor(String hex) {
        if (hex == null || hex.isBlank()) {
            return ThemePalette.ACCENT;
        }
        try {
            return Color.decode(hex.trim());
        } catch (NumberFormatException ignored) {
            return ThemePalette.ACCENT;
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            if (w <= 4 || h <= 4) {
                return;
            }

            float arc = ThemeMetrics.RADIUS_INPUT;
            RoundRectangle2D.Float bgShape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc);

            // Recessed dark canvas background
            g2.setColor(BG_CANVAS);
            g2.fill(bgShape);

            Shape oldClip = g2.getClip();
            g2.clip(bgShape);

            // Subtle coordinate grid
            drawGrid(g2, w, h);

            // Rebuild cached spline only when track or canvas size changed
            ensureGeometryCache(w, h);

            if (cachedPointCount == 0) {
                drawEmptyPlaceholder(g2, w, h);
            } else {
                drawCachedTrajectory(g2, w, h);
            }

            g2.setClip(oldClip);

            // Hairline border
            g2.setColor(ThemePalette.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(bgShape);
        } finally {
            g2.dispose();
        }
    }

    private void ensureGeometryCache(int w, int h) {
        if (!geometryDirty && cachedWidth == w && cachedHeight == h) {
            return;
        }
        cachedWidth = w;
        cachedHeight = h;
        geometryDirty = false;

        gapMarkers.clear();
        double[][] pts = projectPoints();
        if (pts.length == 0) {
            cachedPointCount = 0;
            cachedPath = null;
            return;
        }

        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (double[] p : pts) {
            if (p[0] < minX) minX = p[0];
            if (p[0] > maxX) maxX = p[0];
            if (p[1] < minY) minY = p[1];
            if (p[1] > maxY) maxY = p[1];
        }

        double effSpanX = Math.max(maxX - minX, MIN_SPAN_METERS);
        double effSpanY = Math.max(maxY - minY, MIN_SPAN_METERS);
        double availW = Math.max(12.0, w - 2.0 * PADDING_PX);
        double availH = Math.max(12.0, h - 2.0 * PADDING_PX);
        double scale = Math.min(availW / effSpanX, availH / effSpanY);

        double midX = (minX + maxX) * 0.5;
        double midY = (minY + maxY) * 0.5;
        double cx = w * 0.5;
        double cy = h * 0.5;

        double[] rawSx = new double[pts.length];
        double[] rawSy = new double[pts.length];
        for (int i = 0; i < pts.length; i++) {
            rawSx[i] = cx + (pts[i][0] - midX) * scale;
            rawSy[i] = cy - (pts[i][1] - midY) * scale;
        }

        // Filter out near-duplicate consecutive screen points while always preserving first and last
        double[] sx = new double[pts.length];
        double[] sy = new double[pts.length];
        boolean[] breaks = new boolean[pts.length];
        breaks[0] = pts[0][2] != 0;
        int count = 0;
        sx[count] = rawSx[0];
        sy[count] = rawSy[0];
        count++;

        for (int i = 1; i < pts.length; i++) {
            boolean isLast = (i == pts.length - 1);
            double distPx = Math.hypot(rawSx[i] - sx[count - 1], rawSy[i] - sy[count - 1]);
            if (pts[i][2] != 0 || distPx >= MIN_SCREEN_STEP_PX) {
                breaks[count] = pts[i][2] != 0;
                sx[count] = rawSx[i];
                sy[count] = rawSy[i];
                count++;
            } else if (isLast && count >= 1) {
                sx[count - 1] = rawSx[i];
                sy[count - 1] = rawSy[i];
            }
        }

        cachedPointCount = count;
        cachedStartX = sx[0];
        cachedStartY = sy[0];
        cachedHeadX = sx[count - 1];
        cachedHeadY = sy[count - 1];
        cachedScale = scale;
        for (int i = 0; i < count; i++) {
            if (breaks[i]) gapMarkers.add(new Ellipse2D.Double(sx[i] - 7, sy[i] - 7, 14, 14));
        }
        cachedPath = count >= 2 ? buildCatmullRomPath(sx, sy, breaks, count) : null;
    }

    /**
     * Converts filtered screen points into a smooth centripetal Catmull-Rom spline
     * represented as cubic Bezier segments passing strictly through every point.
     */
    private static Path2D.Double buildCatmullRomPath(double[] sx, double[] sy, boolean[] breaks, int n) {
        Path2D.Double path = new Path2D.Double();
        path.moveTo(sx[0], sy[0]);

        for (int i = 0; i < n - 1; i++) {
            if (breaks[i + 1]) {
                path.moveTo(sx[i + 1], sy[i + 1]);
                continue;
            }
            double p1x = sx[i];
            double p1y = sy[i];
            double p2x = sx[i + 1];
            double p2y = sy[i + 1];

            double p0x = (i > 0 && !breaks[i]) ? sx[i - 1] : (2.0 * p1x - p2x);
            double p0y = (i > 0 && !breaks[i]) ? sy[i - 1] : (2.0 * p1y - p2y);
            double p3x = (i + 2 < n && !breaks[i + 2]) ? sx[i + 2] : (2.0 * p2x - p1x);
            double p3y = (i + 2 < n && !breaks[i + 2]) ? sy[i + 2] : (2.0 * p2y - p1y);

            double d1 = Math.sqrt(Math.hypot(p1x - p0x, p1y - p0y));
            double d2 = Math.sqrt(Math.hypot(p2x - p1x, p2y - p1y));
            double d3 = Math.sqrt(Math.hypot(p3x - p2x, p3y - p2y));

            double b1x;
            double b1y;
            double b2x;
            double b2y;

            if (d1 < 1e-4 || d2 < 1e-4 || d3 < 1e-4) {
                b1x = p1x + (p2x - p0x) / 6.0;
                b1y = p1y + (p2y - p0y) / 6.0;
                b2x = p2x - (p3x - p1x) / 6.0;
                b2y = p2y - (p3y - p1y) / 6.0;
            } else {
                double d1Sq = d1 * d1;
                double d2Sq = d2 * d2;
                double d3Sq = d3 * d3;

                double denom1 = 3.0 * d1 * (d1 + d2);
                b1x = (d1Sq * p2x - d2Sq * p0x + (2.0 * d1Sq + 3.0 * d1 * d2 + d2Sq) * p1x) / denom1;
                b1y = (d1Sq * p2y - d2Sq * p0y + (2.0 * d1Sq + 3.0 * d1 * d2 + d2Sq) * p1y) / denom1;

                double denom2 = 3.0 * d3 * (d3 + d2);
                b2x = (d3Sq * p1x - d2Sq * p3x + (2.0 * d3Sq + 3.0 * d3 * d2 + d2Sq) * p2x) / denom2;
                b2y = (d3Sq * p1y - d2Sq * p3y + (2.0 * d3Sq + 3.0 * d3 * d2 + d2Sq) * p2y) / denom2;
            }

            path.curveTo(b1x, b1y, b2x, b2y, p2x, p2y);
        }
        return path;
    }

    private void drawGrid(Graphics2D g2, int w, int h) {
        g2.setColor(GRID_COLOR);
        g2.setStroke(new BasicStroke(1f));
        int step = 28;
        for (int x = step; x < w; x += step) {
            g2.draw(new Line2D.Float(x, 0, x, h));
        }
        for (int y = step; y < h; y += step) {
            g2.draw(new Line2D.Float(0, y, w, y));
        }
    }

    private void drawEmptyPlaceholder(Graphics2D g2, int w, int h) {
        String msg = "Ожидание GPS-данных...";
        g2.setFont(ThemeTypography.CAPTION);
        g2.setColor(ThemePalette.TEXT_MUTED);
        FontMetrics fm = g2.getFontMetrics();
        int tx = (w - fm.stringWidth(msg)) / 2;
        int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
        g2.drawString(msg, tx, ty);
    }

    private double[][] projectPoints() {
        List<TrackCoordProto> validTrack = new ArrayList<>(track.size());
        for (TrackCoordProto pt : track) {
            if (pt != null && Double.isFinite(pt.getLat()) && Double.isFinite(pt.getLon())) {
                validTrack.add(pt);
            }
        }

        if (validTrack.size() > 1 && validTrack.get(1).getBreakBefore()) validTrack.remove(0);
        int baseCount = validTrack.size();
        boolean hasHead = interpLat != null && interpLon != null
                && Double.isFinite(interpLat) && Double.isFinite(interpLon);

        if (baseCount == 0 && !hasHead) {
            return new double[0][0];
        }

        double lat0 = baseCount > 0 ? validTrack.get(0).getLat() : interpLat;
        double lon0 = baseCount > 0 ? validTrack.get(0).getLon() : interpLon;
        double cosLat0 = Math.cos(Math.toRadians(lat0));

        boolean appendHead = false;
        double headDx = 0.0;
        double headDy = 0.0;
        if (hasHead) {
            headDx = (interpLon - lon0) * cosLat0 * METERS_PER_DEG_LAT;
            headDy = (interpLat - lat0) * METERS_PER_DEG_LAT;
            if (baseCount == 0) {
                appendHead = true;
            } else {
                TrackCoordProto last = validTrack.get(baseCount - 1);
                double lastDx = (last.getLon() - lon0) * cosLat0 * METERS_PER_DEG_LAT;
                double lastDy = (last.getLat() - lat0) * METERS_PER_DEG_LAT;
                if (Math.hypot(headDx - lastDx, headDy - lastDy) > 0.05) {
                    appendHead = true;
                }
            }
        }

        int total = baseCount + (appendHead ? 1 : 0);
        double[][] projected = new double[total][3];
        for (int i = 0; i < baseCount; i++) {
            TrackCoordProto pt = validTrack.get(i);
            projected[i][2] = pt.getBreakBefore() ? 1 : 0;
            projected[i][0] = (pt.getLon() - lon0) * cosLat0 * METERS_PER_DEG_LAT;
            projected[i][1] = (pt.getLat() - lat0) * METERS_PER_DEG_LAT;
        }
        if (appendHead) {
            projected[baseCount][0] = headDx;
            projected[baseCount][1] = headDy;
        }
        return projected;
    }

    private void drawCachedTrajectory(Graphics2D g2, int w, int h) {
        int r = accentColor.getRed();
        int gr = accentColor.getGreen();
        int b = accentColor.getBlue();

        if (cachedPath != null) {
            // Outer soft glow
            g2.setColor(new Color(r, gr, b, 34));
            g2.setStroke(new BasicStroke(9.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(cachedPath);

            // Inner glow
            g2.setColor(new Color(r, gr, b, 78));
            g2.setStroke(new BasicStroke(5.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(cachedPath);

            // Crisp trajectory stroke
            g2.setColor(accentColor);
            g2.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(cachedPath);

            // Start marker
            g2.setColor(BG_CANVAS);
            g2.fill(new Ellipse2D.Double(cachedStartX - 4.0, cachedStartY - 4.0, 8.0, 8.0));
            g2.setColor(ThemePalette.TEXT_SECONDARY);
            g2.setStroke(new BasicStroke(1.6f));
            g2.draw(new Ellipse2D.Double(cachedStartX - 4.0, cachedStartY - 4.0, 8.0, 8.0));
        }

        g2.setColor(Color.decode("#F59E0B"));
        g2.setStroke(new BasicStroke(2f));
        for (Ellipse2D marker : gapMarkers) g2.draw(marker);

        // Current head point with glowing halo
        g2.setColor(new Color(r, gr, b, 36));
        g2.fill(new Ellipse2D.Double(cachedHeadX - 11.0, cachedHeadY - 11.0, 22.0, 22.0));
        g2.setColor(new Color(r, gr, b, 92));
        g2.fill(new Ellipse2D.Double(cachedHeadX - 6.8, cachedHeadY - 6.8, 13.6, 13.6));
        g2.setColor(accentColor);
        g2.fill(new Ellipse2D.Double(cachedHeadX - 4.0, cachedHeadY - 4.0, 8.0, 8.0));
        g2.setColor(ThemePalette.TEXT_PRIMARY);
        g2.fill(new Ellipse2D.Double(cachedHeadX - 1.6, cachedHeadY - 1.6, 3.2, 3.2));

        // Subtle metric scale bar in bottom-right
        drawScaleBar(g2, w, h, cachedScale);
    }

    private void drawScaleBar(Graphics2D g2, int w, int h, double pxPerMeter) {
        double chosenMeters = -1;
        double barPx = 0;
        for (double candidate : NICE_SCALES_METERS) {
            double px = candidate * pxPerMeter;
            if (px >= 28 && px <= 78) {
                chosenMeters = candidate;
                barPx = px;
                break;
            }
        }
        if (chosenMeters <= 0) {
            return;
        }
        String label = chosenMeters >= 1000
                ? String.format("%.0f км", chosenMeters / 1000.0)
                : String.format("%.0f м", chosenMeters);

        g2.setFont(ThemeTypography.CAPTION.deriveFont(10f));
        FontMetrics fm = g2.getFontMetrics();
        float x2 = w - 10f;
        float x1 = (float) (x2 - barPx);
        float y = h - 9f;

        g2.setColor(SCALE_COLOR);
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(new Line2D.Float(x1, y, x2, y));
        g2.draw(new Line2D.Float(x1, y - 2.5f, x1, y + 0.5f));
        g2.draw(new Line2D.Float(x2, y - 2.5f, x2, y + 0.5f));

        int textW = fm.stringWidth(label);
        g2.drawString(label, x1 + (float) ((barPx - textW) / 2.0), y - 3.5f);
    }
}
