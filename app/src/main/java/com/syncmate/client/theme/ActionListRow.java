package com.syncmate.client.theme;

import net.miginfocom.swing.MigLayout;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Full-width clickable row with icon, title, wrapped subtitle, optional badge, and trailing chevron.
 */
public class ActionListRow extends RoundedPanel {

    public ActionListRow(
            VectorIcons.Kind icon,
            Color iconColor,
            String title,
            String subtitle,
            String badgeText,
            StatusBadge.Variant badgeVariant,
            Runnable onClick) {
        super(new MigLayout("insets 12 14 12 14, gap 12, fillx",
                        (badgeText != null && !badgeText.isBlank())
                                ? "[][grow, fill, 0::][][]"
                                : "[][grow, fill, 0::][]",
                        "[center]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);

        Color resolvedColor = iconColor != null ? iconColor : ThemePalette.ACCENT;
        Color softBg = new Color(resolvedColor.getRed(), resolvedColor.getGreen(), resolvedColor.getBlue(), 36);

        RoundedPanel iconBox = new RoundedPanel(
                new MigLayout("fill, insets 0", "[center]", "[center]"),
                8,
                softBg,
                null);
        Dimension iconDim = new Dimension(34, 34);
        iconBox.setPreferredSize(iconDim);
        iconBox.setMinimumSize(iconDim);
        iconBox.add(new JLabel(VectorIcons.of(icon, 16, resolvedColor)));

        JPanel textCol = new JPanel(new MigLayout("insets 0, gap 2, fillx, wrap 1", "[grow, fill, 0::]", ""));
        textCol.setOpaque(false);

        JLabel titleLabel = new JLabel(title != null ? title : "");
        titleLabel.setFont(ThemeTypography.BODY_BOLD);
        titleLabel.setForeground(ThemePalette.TEXT_PRIMARY);
        textCol.add(titleLabel, "growx");

        if (subtitle != null && !subtitle.isBlank()) {
            JTextArea subArea = UiFactory.wrappedLabel(subtitle, ThemeTypography.CAPTION, ThemePalette.TEXT_SECONDARY);
            textCol.add(subArea, "growx, wmin 0");
        }

        add(iconBox, "aligny center");
        add(textCol, "growx, aligny center");

        if (badgeText != null && !badgeText.isBlank()) {
            StatusBadge badge = new StatusBadge(badgeText, badgeVariant != null ? badgeVariant : StatusBadge.Variant.NEUTRAL);
            add(badge, "aligny center");
        }

        JLabel chevron = new JLabel(VectorIcons.of(VectorIcons.Kind.CHEVRON_RIGHT, 16, ThemePalette.TEXT_MUTED));
        add(chevron, "aligny center");

        if (onClick != null) {
            MouseAdapter interaction = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setFillColor(ThemePalette.BG_SURFACE_HOVER);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (!contains(javax.swing.SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), ActionListRow.this))) {
                        setFillColor(ThemePalette.BG_SURFACE_ALT);
                    }
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    onClick.run();
                }
            };
            installMouseRecursive(this, interaction, Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
    }

    private static void installMouseRecursive(Component comp, MouseAdapter adapter, Cursor cursor) {
        comp.setCursor(cursor);
        comp.addMouseListener(adapter);
        if (comp instanceof Container container) {
            for (Component child : container.getComponents()) {
                installMouseRecursive(child, adapter, cursor);
            }
        }
    }
}
