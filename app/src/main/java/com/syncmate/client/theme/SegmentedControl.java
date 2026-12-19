package com.syncmate.client.theme;

import net.miginfocom.swing.MigLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Rounded segmented tab control with equal-width segments and smooth hover/active states.
 */
public class SegmentedControl extends RoundedPanel {

    private final List<SegmentButton> buttons = new ArrayList<>();
    private final Set<Integer> soonIndices = new HashSet<>();
    private int selectedIndex = 0;
    private Consumer<Integer> onSelected;

    public SegmentedControl(List<String> items) {
        super(new MigLayout("fillx, insets 4, gap 4", "", "[]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);

        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                final int idx = i;
                SegmentButton btn = new SegmentButton(items.get(i));
                btn.addActionListener(e -> {
                    setSelectedIndex(idx);
                    if (onSelected != null) {
                        onSelected.accept(idx);
                    }
                });
                buttons.add(btn);
                add(btn, "sg seg, growx, h 32!");
            }
        }
        updateStyles();
    }

    public void setSelectedIndex(int index) {
        if (index < 0 || index >= buttons.size()) {
            return;
        }
        this.selectedIndex = index;
        updateStyles();
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void setOnSelected(Consumer<Integer> onSelected) {
        this.onSelected = onSelected;
    }

    public void setSoonIndex(int index, boolean soon) {
        if (soon) {
            soonIndices.add(index);
        } else {
            soonIndices.remove(index);
        }
        updateStyles();
    }

    private void updateStyles() {
        for (int i = 0; i < buttons.size(); i++) {
            SegmentButton btn = buttons.get(i);
            boolean active = (i == selectedIndex);
            boolean soon = soonIndices.contains(i);
            btn.setSegmentState(active, soon);
        }
    }

    private static final class SegmentButton extends JButton {
        private boolean active;
        private boolean hovered;

        SegmentButton(String text) {
            super(text);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(ThemeTypography.BODY_BOLD);
            setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));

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

        void setSegmentState(boolean active, boolean soon) {
            this.active = active;
            if (active) {
                setForeground(ThemePalette.BG_APP);
            } else {
                setForeground(soon ? ThemePalette.TEXT_MUTED : ThemePalette.TEXT_SECONDARY);
            }
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (active || hovered) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    Color bg = active ? ThemePalette.ACCENT : ThemePalette.BG_SURFACE_HOVER;
                    g2.setColor(bg);
                    g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 8, 8));
                } finally {
                    g2.dispose();
                }
            }
            super.paintComponent(g);
        }
    }
}
