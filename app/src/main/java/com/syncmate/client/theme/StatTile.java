package com.syncmate.client.theme;

import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;

/**
 * Compact Bento KPI tile with icon badge, label, value, and optional action button.
 */
public class StatTile extends RoundedPanel {

    private final JLabel valueLabel;
    private final JPanel actionSlot;

    public StatTile(VectorIcons.Kind icon, Color accent, String label, String value) {
        super(new MigLayout("insets 16, gap 10, fillx", "[grow, fill, 0::][]", "[]8[]"),
                ThemeMetrics.RADIUS_CARD,
                ThemePalette.BG_SURFACE,
                ThemePalette.BORDER);

        Color resolvedAccent = accent != null ? accent : ThemePalette.ACCENT;
        Color softBg = new Color(resolvedAccent.getRed(), resolvedAccent.getGreen(), resolvedAccent.getBlue(), 36);

        RoundedPanel iconBox = new RoundedPanel(
                new MigLayout("fill, insets 0", "[center]", "[center]"),
                10,
                softBg,
                null);
        Dimension iconDim = new Dimension(32, 32);
        iconBox.setPreferredSize(iconDim);
        iconBox.setMinimumSize(iconDim);
        iconBox.add(new JLabel(VectorIcons.of(icon, 16, resolvedAccent)));

        JLabel titleLabel = new JLabel(label != null ? label : "");
        titleLabel.setFont(ThemeTypography.CAPTION);
        titleLabel.setForeground(ThemePalette.TEXT_SECONDARY);

        JPanel headerRow = new JPanel(new MigLayout("insets 0, gap 10, fillx", "[][grow, fill, 0::]", "[center]"));
        headerRow.setOpaque(false);
        headerRow.add(iconBox);
        headerRow.add(titleLabel, "growx");

        valueLabel = new JLabel(value != null ? value : "—");
        valueLabel.setFont(ThemeTypography.H2);
        valueLabel.setForeground(ThemePalette.TEXT_PRIMARY);

        actionSlot = new JPanel(new MigLayout("insets 0", "[]", "[]"));
        actionSlot.setOpaque(false);

        add(headerRow, "span 2, growx, wrap");
        add(valueLabel, "growx, aligny center");
        add(actionSlot, "align right, aligny center");
    }

    public void setValue(String value) {
        valueLabel.setText(value != null ? value : "—");
        valueLabel.revalidate();
        revalidate();
        repaint();
    }

    public void setValueFont(java.awt.Font font) {
        valueLabel.setFont(font);
    }

    public void setActionButton(JButton button) {
        actionSlot.removeAll();
        if (button != null) {
            actionSlot.add(button);
        }
        actionSlot.revalidate();
        actionSlot.repaint();
    }
}
