package com.syncmate.client.view;

import com.syncmate.client.theme.ActionListRow;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import net.miginfocom.swing.MigLayout;

import javax.swing.JLabel;
import javax.swing.JPanel;
import java.util.List;
import java.util.function.Consumer;

/**
 * Clean placeholder view for upcoming roadmap sections.
 */
public class PlaceholderView extends JPanel {

    private Consumer<String> onNotImplemented;

    public PlaceholderView(String title, String description, List<String> plannedActions) {
        super(new MigLayout("fill, insets 24", "[center]", "[center]"));
        setBackground(ThemePalette.BG_APP);

        RoundedPanel card = UiFactory.card(
                new MigLayout("fillx, insets 28, wrap 1, gapy 12", "[grow, fill]", ""));

        JPanel headerRow = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[center]"));
        headerRow.setOpaque(false);
        JLabel titleLbl = UiFactory.titleLabel(title != null ? title : "Раздел");
        StatusBadge badge = UiFactory.badge("В разработке", StatusBadge.Variant.PURPLE);
        headerRow.add(titleLbl, "growx");
        headerRow.add(badge);
        card.add(headerRow, "growx");

        if (description != null && !description.isBlank()) {
            card.add(UiFactory.wrappedLabel(description, ThemeTypography.BODY, ThemePalette.TEXT_SECONDARY), "growx, gapbottom 4");
        }

        if (plannedActions != null && !plannedActions.isEmpty()) {
            card.add(UiFactory.mutedLabel("Запланированные возможности"));
            for (String action : plannedActions) {
                ActionListRow row = new ActionListRow(
                        VectorIcons.Kind.SPARK,
                        ThemePalette.PURPLE,
                        action,
                        "Появится в следующем обновлении SyncMate",
                        "Скоро",
                        StatusBadge.Variant.PURPLE,
                        () -> {
                            if (onNotImplemented != null) {
                                onNotImplemented.accept(action);
                            }
                        });
                card.add(row, "growx");
            }
        }

        add(card, "w 520!, align center center");
    }

    public void setOnNotImplemented(Consumer<String> onNotImplemented) {
        this.onNotImplemented = onNotImplemented;
    }
}
