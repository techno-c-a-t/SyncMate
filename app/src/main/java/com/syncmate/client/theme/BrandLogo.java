package com.syncmate.client.theme;

import net.miginfocom.swing.MigLayout;

import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;

/**
 * Brand header with emerald vector pulse emblem, "SyncMate" wordmark, and subtle "MVP" pill.
 */
public class BrandLogo extends JPanel {

    public BrandLogo() {
        super(new MigLayout("insets 0, gap 10", "[][][]", "[]"));
        setOpaque(false);

        RoundedPanel emblem = new RoundedPanel(
                new MigLayout("fill, insets 0", "[center]", "[center]"),
                10,
                ThemePalette.ACCENT_SOFT,
                new Color(34, 197, 94, 90));
        Dimension emblemDim = new Dimension(34, 34);
        emblem.setPreferredSize(emblemDim);
        emblem.setMinimumSize(emblemDim);
        emblem.add(new JLabel(VectorIcons.of(VectorIcons.Kind.PULSE_LOGO, 18, ThemePalette.ACCENT)));

        JLabel wordmark = new JLabel("SyncMate");
        wordmark.setFont(ThemeTypography.H2);
        wordmark.setForeground(ThemePalette.TEXT_PRIMARY);

        StatusBadge mvpPill = new StatusBadge("MVP", StatusBadge.Variant.SUCCESS);

        add(emblem);
        add(wordmark);
        add(mvpPill);
    }
}
