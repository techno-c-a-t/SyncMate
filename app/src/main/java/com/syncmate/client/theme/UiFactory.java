package com.syncmate.client.theme;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/**
 * Factory methods for consistently styled SyncMate UI components.
 */
public final class UiFactory {

    private static final String NAV_ACTIVE_PROP = "syncmate.nav.active";

    private UiFactory() {}

    public static RoundedPanel card() {
        RoundedPanel panel = new RoundedPanel();
        panel.setBorder(BorderFactory.createEmptyBorder(
                ThemeMetrics.PADDING_CARD,
                ThemeMetrics.PADDING_CARD,
                ThemeMetrics.PADDING_CARD,
                ThemeMetrics.PADDING_CARD));
        return panel;
    }

    public static RoundedPanel card(LayoutManager layout) {
        RoundedPanel panel = card();
        panel.setLayout(layout);
        return panel;
    }

    public static RoundedPanel subtleCard(LayoutManager layout) {
        RoundedPanel panel = new RoundedPanel(
                layout,
                ThemeMetrics.RADIUS_CARD,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);
        panel.setBorder(BorderFactory.createEmptyBorder(
                ThemeMetrics.PADDING_CARD,
                ThemeMetrics.PADDING_CARD,
                ThemeMetrics.PADDING_CARD,
                ThemeMetrics.PADDING_CARD));
        return panel;
    }

    public static JButton primaryButton(String text) {
        return new StyledButton(text, StyledButton.Variant.PRIMARY);
    }

    public static JButton secondaryButton(String text) {
        return new StyledButton(text, StyledButton.Variant.SECONDARY);
    }

    public static JButton dangerButton(String text) {
        return new StyledButton(text, StyledButton.Variant.DANGER);
    }

    public static JButton dangerOutlineButton(String text) {
        return new StyledButton(text, StyledButton.Variant.DANGER_OUTLINE);
    }

    public static JButton iconButton(VectorIcons.Kind kind, String tooltip) {
        StyledButton btn = new StyledButton(VectorIcons.of(kind, 16, ThemePalette.TEXT_SECONDARY), StyledButton.Variant.ICON);
        if (tooltip != null && !tooltip.isBlank()) {
            btn.setToolTipText(tooltip);
        }
        return btn;
    }

    public static JButton ghostButton(String text) {
        return new StyledButton(text, StyledButton.Variant.GHOST);
    }

    public static JButton navButton(VectorIcons.Kind iconKind, String label, boolean implemented) {
        JButton btn = new JButton() {
            private boolean hovered;

            {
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

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    boolean active = Boolean.TRUE.equals(getClientProperty(NAV_ACTIVE_PROP));
                    if (active) {
                        g2.setColor(ThemePalette.ACCENT_SOFT);
                        g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
                        g2.setColor(ThemePalette.ACCENT);
                        g2.fill(new RoundRectangle2D.Float(0, 7, 3, getHeight() - 14f, 3, 3));
                    } else if (hovered) {
                        g2.setColor(ThemePalette.BG_SURFACE);
                        g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
                    }
                } finally {
                    g2.dispose();
                }
                super.paintComponent(g);
            }
        };
        btn.setLayout(new BorderLayout(10, 0));
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setFont(ThemeTypography.BODY_BOLD);
        btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        btn.setPreferredSize(new Dimension(ThemeMetrics.SIDEBAR_WIDTH - 28, 40));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 10));
        btn.putClientProperty("syncmate.nav.implemented", implemented);
        btn.putClientProperty("syncmate.nav.iconKind", iconKind);

        Color iconColor = implemented ? ThemePalette.TEXT_SECONDARY : ThemePalette.TEXT_MUTED;
        JLabel iconLabel = new JLabel(VectorIcons.of(iconKind, 16, iconColor));
        JLabel textLabel = new JLabel(label);
        textLabel.setFont(ThemeTypography.BODY_BOLD);
        textLabel.setForeground(iconColor);

        btn.add(iconLabel, BorderLayout.WEST);
        btn.add(textLabel, BorderLayout.CENTER);
        if (!implemented) {
            StatusBadge soon = new StatusBadge("Скоро", StatusBadge.Variant.NEUTRAL);
            btn.add(soon, BorderLayout.EAST);
        }
        btn.putClientProperty("syncmate.nav.iconLabel", iconLabel);
        btn.putClientProperty("syncmate.nav.textLabel", textLabel);

        setNavActive(btn, false);
        return btn;
    }

    public static JButton navButton(String iconText, String label, boolean implemented) {
        String text = (iconText != null && !iconText.isBlank()) ? iconText + "  " + label : label;
        JButton btn = new JButton(text);
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setFont(ThemeTypography.BODY_BOLD);
        btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        btn.setPreferredSize(new Dimension(ThemeMetrics.SIDEBAR_WIDTH - 28, 40));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        btn.putClientProperty("syncmate.nav.implemented", implemented);
        setNavActive(btn, false);
        return btn;
    }

    public static void setNavActive(JButton btn, boolean active) {
        btn.putClientProperty(NAV_ACTIVE_PROP, active);
        boolean implemented = !Boolean.FALSE.equals(btn.getClientProperty("syncmate.nav.implemented"));
        Color fg = active
                ? ThemePalette.ACCENT
                : (implemented ? ThemePalette.TEXT_SECONDARY : ThemePalette.TEXT_MUTED);
        btn.setForeground(fg);

        Object iconLabelObj = btn.getClientProperty("syncmate.nav.iconLabel");
        Object iconKindObj = btn.getClientProperty("syncmate.nav.iconKind");
        if (iconLabelObj instanceof JLabel iconLabel && iconKindObj instanceof VectorIcons.Kind kind) {
            iconLabel.setIcon(VectorIcons.of(kind, 16, fg));
        }
        Object textLabelObj = btn.getClientProperty("syncmate.nav.textLabel");
        if (textLabelObj instanceof JLabel textLabel) {
            textLabel.setForeground(fg);
        }
        btn.repaint();
    }

    public static JTextField textField(String placeholder) {
        JTextField field = new JTextField();
        styleInput(field, placeholder);
        return field;
    }

    public static JPasswordField passwordField(String placeholder) {
        JPasswordField field = new JPasswordField();
        styleInput(field, placeholder);
        return field;
    }

    public static <T> JComboBox<T> comboBox(T[] items) {
        JComboBox<T> combo = new JComboBox<>(items);
        combo.setFont(ThemeTypography.BODY);
        combo.setBackground(ThemePalette.BG_SURFACE_ALT);
        combo.setForeground(ThemePalette.TEXT_PRIMARY);
        combo.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        combo.setPreferredSize(new Dimension(120, ThemeMetrics.INPUT_HEIGHT));
        combo.setMinimumSize(new Dimension(60, ThemeMetrics.INPUT_HEIGHT));
        String bgHex = toHex(ThemePalette.BG_SURFACE_ALT);
        String popupBgHex = toHex(ThemePalette.BG_SURFACE);
        String fgHex = toHex(ThemePalette.TEXT_PRIMARY);
        String borderHex = toHex(ThemePalette.BORDER);
        String focusedBorderHex = toHex(ThemePalette.BORDER_ACCENT);
        String arrowHex = toHex(ThemePalette.TEXT_SECONDARY);
        String accentHex = toHex(ThemePalette.ACCENT);
        combo.putClientProperty(FlatClientProperties.STYLE,
                "arc: 10;"
                        + " background: " + bgHex + ";"
                        + " foreground: " + fgHex + ";"
                        + " borderColor: " + borderHex + ";"
                        + " focusedBorderColor: " + focusedBorderHex + ";"
                        + " buttonStyle: none;"
                        + " buttonBackground: " + bgHex + ";"
                        + " buttonEditableBackground: " + bgHex + ";"
                        + " buttonFocusedBackground: " + bgHex + ";"
                        + " buttonArrowColor: " + arrowHex + ";"
                        + " buttonHoverArrowColor: " + fgHex + ";"
                        + " buttonPressedArrowColor: " + accentHex + ";"
                        + " popupBackground: " + popupBgHex + ";"
                        + " selectionArc: 8;"
                        + " padding: 4,10,4,10;");
        return combo;
    }

    private static String toHex(Color color) {
        return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }

    public static JLabel titleLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(ThemeTypography.H1);
        label.setForeground(ThemePalette.TEXT_PRIMARY);
        return label;
    }

    public static JLabel sectionLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(ThemeTypography.H2);
        label.setForeground(ThemePalette.TEXT_PRIMARY);
        return label;
    }

    public static JLabel bodyLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(ThemeTypography.BODY);
        label.setForeground(ThemePalette.TEXT_PRIMARY);
        return label;
    }

    public static JTextArea wrappedLabel(String text, Font font, Color color) {
        JTextArea area = new JTextArea(text != null ? text : "") {
            @Override
            public Dimension getMinimumSize() {
                Dimension d = super.getMinimumSize();
                return new Dimension(0, d.height);
            }
        };
        area.setColumns(1);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(font != null ? font : ThemeTypography.BODY);
        area.setForeground(color != null ? color : ThemePalette.TEXT_PRIMARY);
        area.setBorder(BorderFactory.createEmptyBorder());
        return area;
    }

    public static JLabel mutedLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(ThemeTypography.BODY);
        label.setForeground(ThemePalette.TEXT_SECONDARY);
        return label;
    }

    public static JLabel monoCodeLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(ThemeTypography.MONO_LARGE);
        label.setForeground(ThemePalette.ACCENT);
        return label;
    }

    public static StatusBadge badge(String text, StatusBadge.Variant variant) {
        return new StatusBadge(text, variant);
    }

    public static JSeparator divider() {
        JSeparator sep = new JSeparator(SwingConstants.HORIZONTAL);
        sep.setForeground(ThemePalette.BORDER);
        sep.setBackground(ThemePalette.BORDER);
        return sep;
    }

    public static JScrollPane scrollPane(Component view) {
        ScrollableViewportPanel wrapper = new ScrollableViewportPanel(view);
        JScrollPane scroll = new JScrollPane(
                wrapper,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private static void styleInput(JTextField field, String placeholder) {
        field.setFont(ThemeTypography.BODY);
        field.setBackground(ThemePalette.BG_SURFACE_ALT);
        field.setForeground(ThemePalette.TEXT_PRIMARY);
        field.setCaretColor(ThemePalette.ACCENT);
        field.setPreferredSize(new Dimension(120, ThemeMetrics.INPUT_HEIGHT));
        field.setMinimumSize(new Dimension(60, ThemeMetrics.INPUT_HEIGHT));
        field.putClientProperty("FlatLaf.style", "arc: 10;");
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemePalette.BORDER, 1),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)));
        if (placeholder != null && !placeholder.isBlank()) {
            field.putClientProperty("JTextField.placeholderText", placeholder);
        }
    }

    /**
     * Tracks the viewport width strictly so wrapped text and MigLayout columns never expand horizontally.
     */
    private static final class ScrollableViewportPanel extends JPanel implements Scrollable {
        ScrollableViewportPanel(Component child) {
            super(new BorderLayout());
            setOpaque(false);
            add(child, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 64;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
