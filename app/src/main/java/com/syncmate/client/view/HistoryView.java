package com.syncmate.client.view;

import com.syncmate.client.network.ApiContracts.HistoryPageResponse;
import com.syncmate.client.network.ApiContracts.HistoryTotalsDto;
import com.syncmate.client.network.ApiContracts.TrackCoordDto;
import com.syncmate.client.network.ApiContracts.WorkoutHistoryDetailDto;
import com.syncmate.client.network.ApiContracts.WorkoutHistoryParticipantDto;
import com.syncmate.client.network.ApiContracts.WorkoutHistorySummaryDto;
import com.syncmate.client.theme.AvatarBadge;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.StatTile;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.TrajectoryCanvas;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import com.syncmate.telemetry.proto.TrackCoordProto;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.CardLayout;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class HistoryView extends JPanel {

    private static final String CARD_LIST = "LIST";
    private static final String CARD_DETAIL = "DETAIL";
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final CardLayout cardLayout;
    private final JPanel cardsPanel;

    private final StatTile totalCountTile;
    private final StatTile totalDistanceTile;
    private final StatTile totalDurationTile;
    private final StatTile totalCaloriesTile;
    private final JButton refreshButton;
    private final JButton prevButton;
    private final JButton nextButton;
    private final JLabel pageLabel;
    private final JPanel listContainer;

    private final JButton backButton;
    private final JLabel detailTitleLabel;
    private final JLabel detailMetaLabel;
    private final StatTile detailDistTile;
    private final StatTile detailTimeTile;
    private final StatTile detailPaceTile;
    private final StatTile detailCaloriesTile;
    private final TrajectoryCanvas trajectoryCanvas;
    private final JLabel trackOwnerLabel;
    private final JPanel participantsContainer;

    private int currentPage = 0;
    private boolean hasNext = false;
    private WorkoutHistoryDetailDto currentDetail;
    private Long selectedUserId;

    private Consumer<Integer> onLoadPage;
    private Consumer<Long> onOpenDetail;
    private BiConsumer<Long, Long> onLoadTrack;

    public HistoryView() {
        super(new MigLayout("fill, insets 24", "[grow, fill]", "[grow, fill]"));
        setBackground(ThemePalette.BG_APP);

        cardLayout = new CardLayout();
        cardsPanel = new JPanel(cardLayout);
        cardsPanel.setOpaque(false);

        // --- LIST VIEW ---
        JPanel listView = new JPanel(new MigLayout("fillx, insets 0, wrap 1, gapy 16", "[grow, fill]", ""));
        listView.setOpaque(false);

        JPanel totalsGrid = new JPanel(new MigLayout("insets 0, gap 12, fillx", "[grow, fill][grow, fill][grow, fill][grow, fill]", ""));
        totalsGrid.setOpaque(false);
        totalCountTile = new StatTile(VectorIcons.Kind.HISTORY, ThemePalette.ACCENT, "Тренировок", "0");
        totalDistanceTile = new StatTile(VectorIcons.Kind.RUNNER, ThemePalette.INFO, "Дистанция", "0 м");
        totalDurationTile = new StatTile(VectorIcons.Kind.WATCH, ThemePalette.WARNING, "Время", "00:00");
        totalCaloriesTile = new StatTile(VectorIcons.Kind.SPARK, ThemePalette.DANGER, "Калории", "0 ккал");
        totalsGrid.add(totalCountTile);
        totalsGrid.add(totalDistanceTile);
        totalsGrid.add(totalDurationTile);
        totalsGrid.add(totalCaloriesTile);
        listView.add(totalsGrid, "growx");

        RoundedPanel listCard = UiFactory.card(new MigLayout("fillx, insets 18, wrap 1, gapy 12", "[grow, fill]", ""));
        JPanel listHead = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[center]"));
        listHead.setOpaque(false);
        JLabel listTitle = new JLabel("Журнал тренировок");
        listTitle.setFont(ThemeTypography.H2);
        listTitle.setForeground(ThemePalette.TEXT_PRIMARY);
        refreshButton = UiFactory.secondaryButton("Обновить");
        refreshButton.addActionListener(e -> {
            if (onLoadPage != null) onLoadPage.accept(currentPage);
        });
        listHead.add(listTitle, "growx");
        listHead.add(refreshButton);
        listCard.add(listHead, "growx");

        listContainer = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill]", ""));
        listContainer.setOpaque(false);
        listCard.add(listContainer, "growx");

        JPanel pager = new JPanel(new MigLayout("insets 4 0 0 0, fillx", "[][grow, center][]", "[center]"));
        pager.setOpaque(false);
        prevButton = UiFactory.secondaryButton("Назад");
        prevButton.addActionListener(e -> {
            if (currentPage > 0 && onLoadPage != null) onLoadPage.accept(currentPage - 1);
        });
        pageLabel = UiFactory.mutedLabel("Стр. 1 / 1");
        nextButton = UiFactory.secondaryButton("Вперёд");
        nextButton.addActionListener(e -> {
            if (hasNext && onLoadPage != null) onLoadPage.accept(currentPage + 1);
        });
        pager.add(prevButton);
        pager.add(pageLabel);
        pager.add(nextButton);
        listCard.add(pager, "growx");
        listView.add(listCard, "growx");

        // --- DETAIL VIEW ---
        JPanel detailView = new JPanel(new MigLayout("fillx, insets 0, wrap 1, gapy 16", "[grow, fill]", ""));
        detailView.setOpaque(false);

        RoundedPanel summaryCard = UiFactory.card(new MigLayout("fillx, insets 18, wrap 1, gapy 12", "[grow, fill]", ""));
        JPanel dHead = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[center]"));
        dHead.setOpaque(false);
        JPanel dTitles = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4", "[grow, fill]", ""));
        dTitles.setOpaque(false);
        detailTitleLabel = new JLabel("Тренировка");
        detailTitleLabel.setFont(ThemeTypography.H2);
        detailTitleLabel.setForeground(ThemePalette.TEXT_PRIMARY);
        detailMetaLabel = UiFactory.mutedLabel("");
        dTitles.add(detailTitleLabel);
        dTitles.add(detailMetaLabel);
        backButton = UiFactory.secondaryButton("← К списку");
        backButton.addActionListener(e -> showList());
        dHead.add(dTitles, "growx");
        dHead.add(backButton);
        summaryCard.add(dHead, "growx");

        JPanel dStats = new JPanel(new MigLayout("insets 0, gap 10, fillx", "[grow, fill][grow, fill][grow, fill][grow, fill]", ""));
        dStats.setOpaque(false);
        detailDistTile = new StatTile(VectorIcons.Kind.RUNNER, ThemePalette.INFO, "Дистанция", "0 м");
        detailTimeTile = new StatTile(VectorIcons.Kind.WATCH, ThemePalette.WARNING, "Время", "00:00");
        detailPaceTile = new StatTile(VectorIcons.Kind.TARGET, ThemePalette.ACCENT, "Темп", "—");
        detailCaloriesTile = new StatTile(VectorIcons.Kind.SPARK, ThemePalette.DANGER, "Калории", "0 ккал");
        dStats.add(detailDistTile);
        dStats.add(detailTimeTile);
        dStats.add(detailPaceTile);
        dStats.add(detailCaloriesTile);
        summaryCard.add(dStats, "growx");
        detailView.add(summaryCard, "growx");

        JPanel splitDetail = new JPanel(new MigLayout("insets 0, gap 16, fillx", "[grow 55, fill, 0::][grow 45, fill, 0::]", "[top]"));
        splitDetail.setOpaque(false);

        RoundedPanel trackCard = UiFactory.card(new MigLayout("fillx, insets 16, wrap 1, gapy 10", "[grow, fill]", ""));
        JPanel trackHead = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[center]"));
        trackHead.setOpaque(false);
        JLabel trackTitle = new JLabel("Траектория маршрута");
        trackTitle.setFont(ThemeTypography.H2);
        trackTitle.setForeground(ThemePalette.TEXT_PRIMARY);
        trackOwnerLabel = UiFactory.mutedLabel("Ваш трек");
        trackHead.add(trackTitle, "growx");
        trackHead.add(trackOwnerLabel);
        trackCard.add(trackHead, "growx");
        trajectoryCanvas = new TrajectoryCanvas();
        trackCard.add(trajectoryCanvas, "growx, h 240!");

        RoundedPanel participantsCard = UiFactory.card(new MigLayout("fillx, insets 16, wrap 1, gapy 10", "[grow, fill]", ""));
        JLabel pTitle = new JLabel("Участники");
        pTitle.setFont(ThemeTypography.H2);
        pTitle.setForeground(ThemePalette.TEXT_PRIMARY);
        participantsCard.add(pTitle);
        participantsContainer = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill]", ""));
        participantsContainer.setOpaque(false);
        participantsCard.add(participantsContainer, "growx");

        splitDetail.add(trackCard, "growx");
        splitDetail.add(participantsCard, "growx");
        detailView.add(splitDetail, "growx");

        cardsPanel.add(listView, CARD_LIST);
        cardsPanel.add(detailView, CARD_DETAIL);
        add(cardsPanel, "grow");
        showList();
    }

    public void showList() {
        cardLayout.show(cardsPanel, CARD_LIST);
    }

    public void renderPage(HistoryPageResponse page) {
        if (page == null) return;
        this.currentPage = page.page();
        this.hasNext = page.hasNext();
        HistoryTotalsDto totals = page.totals();
        if (totals != null) {
            totalCountTile.setValue(String.valueOf(totals.totalWorkouts()));
            totalDistanceTile.setValue(formatDistance(totals.totalDistanceMeters()));
            totalDurationTile.setValue(formatDuration(totals.totalDurationSec()));
            totalCaloriesTile.setValue(Math.round(totals.totalCaloriesBurned()) + " ккал");
        }
        pageLabel.setText("Стр. " + (page.page() + 1) + " / " + Math.max(1, page.totalPages()));
        prevButton.setEnabled(page.page() > 0);
        nextButton.setEnabled(page.hasNext());

        listContainer.removeAll();
        List<WorkoutHistorySummaryDto> items = page.content();
        if (items == null || items.isEmpty()) {
            listContainer.add(UiFactory.mutedLabel("Завершённых тренировок с телеметрией пока нет."));
        } else {
            for (WorkoutHistorySummaryDto item : items) {
                listContainer.add(buildHistoryRow(item), "growx");
            }
        }
        listContainer.revalidate();
        listContainer.repaint();
    }

    private RoundedPanel buildHistoryRow(WorkoutHistorySummaryDto item) {
        RoundedPanel row = new RoundedPanel(
                new MigLayout("insets 12 14 12 14, gap 10, fillx", "[grow][]", "[center]"),
                12,
                ThemePalette.BG_SURFACE,
                ThemePalette.BORDER);

        JPanel meta = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4", "[grow, fill]", ""));
        meta.setOpaque(false);

        JPanel top = new JPanel(new MigLayout("insets 0, gap 8", "[][][]", "[center]"));
        top.setOpaque(false);
        JLabel title = new JLabel(item.title() != null ? item.title() : ("Тренировка #" + item.roomId()));
        title.setFont(ThemeTypography.BODY_BOLD);
        title.setForeground(ThemePalette.TEXT_PRIMARY);
        top.add(title);
        boolean marathon = "MARATHON".equalsIgnoreCase(item.roomMode());
        String actLabel = switch ((item.activityType() != null ? item.activityType() : "RUNNING").toUpperCase()) {
            case "WALKING" -> "Ходьба";
            case "CYCLING" -> "Вело";
            default -> "Бег";
        };
        top.add(UiFactory.badge(actLabel, StatusBadge.Variant.SUCCESS));
        top.add(UiFactory.badge(marathon ? "Марафон" : "Обычный",
                marathon ? StatusBadge.Variant.WARNING : StatusBadge.Variant.NEUTRAL));
        if (item.participantCount() > 1) {
            top.add(UiFactory.badge("#" + item.myRank() + " из " + item.participantCount(), StatusBadge.Variant.SUCCESS));
        }
        meta.add(top);

        String line = formatDate(item.recordedAt())
                + " • " + formatDistance(item.totalDistanceMeters())
                + " • " + formatDuration(item.activeDurationSec())
                + " • " + formatPace(item.avgSpeedMps())
                + " • " + Math.round(item.caloriesBurned()) + " ккал";
        meta.add(UiFactory.mutedLabel(line));

        JButton openBtn = UiFactory.secondaryButton("Подробнее");
        openBtn.addActionListener(e -> {
            if (onOpenDetail != null) onOpenDetail.accept(item.roomId());
        });

        row.add(meta, "growx");
        row.add(openBtn);
        return row;
    }

    public void renderDetail(WorkoutHistoryDetailDto detail, Long viewerUserId) {
        if (detail == null) return;
        this.currentDetail = detail;
        this.selectedUserId = viewerUserId;
        WorkoutHistorySummaryDto s = detail.summary();
        detailTitleLabel.setText(s.title() != null ? s.title() : ("Тренировка #" + s.roomId()));
        String weather = (s.weatherSummary() != null && !s.weatherSummary().isBlank())
                ? " • " + s.weatherSummary() + (s.weatherTempC() != null ? " (" + Math.round(s.weatherTempC()) + "°C)" : "")
                : "";
        detailMetaLabel.setText(formatDate(s.recordedAt()) + " • Код: " + s.inviteCode()
                + " • Место #" + s.myRank() + " из " + s.participantCount() + weather);

        detailDistTile.setValue(formatDistance(s.totalDistanceMeters()));
        detailTimeTile.setValue(formatDuration(s.activeDurationSec()));
        detailPaceTile.setValue(formatPace(s.avgSpeedMps()));
        detailCaloriesTile.setValue(Math.round(s.caloriesBurned()) + " ккал");

        renderParticipants(detail.participants(), s.roomId());
        renderTrack(detail.myTrack(), viewerUserId);
        cardLayout.show(cardsPanel, CARD_DETAIL);
    }

    public void renderTrack(List<TrackCoordDto> coords, Long trackOwnerUserId) {
        this.selectedUserId = trackOwnerUserId;
        String accent = ThemePalette.ACCENT.toString();
        String colorHex = "#22C55E";
        String ownerName = "Ваш трек";
        if (currentDetail != null && currentDetail.participants() != null) {
            for (WorkoutHistoryParticipantDto p : currentDetail.participants()) {
                if (Objects.equals(p.userId(), trackOwnerUserId)) {
                    colorHex = p.avatarColor() != null ? p.avatarColor() : "#22C55E";
                    ownerName = p.displayName() != null ? p.displayName() : p.username();
                    break;
                }
            }
            renderParticipants(currentDetail.participants(), currentDetail.summary().roomId());
        }
        trackOwnerLabel.setText(ownerName);
        List<TrackCoordProto> protos = coords == null ? List.of() : coords.stream()
                .map(c -> TrackCoordProto.newBuilder()
                        .setLat(c.lat())
                        .setLon(c.lon())
                        .setTimestampMs(c.timestampMs())
                        .setBreakBefore(c.breakBefore())
                        .setAltitudeM(c.altitudeM() != null ? c.altitudeM() : 0f)
                        .build())
                .toList();
        trajectoryCanvas.setTrack(protos, null, null, colorHex);
    }

    private void renderParticipants(List<WorkoutHistoryParticipantDto> participants, Long roomId) {
        participantsContainer.removeAll();
        if (participants == null || participants.isEmpty()) {
            participantsContainer.add(UiFactory.mutedLabel("Участники не найдены"));
        } else {
            for (WorkoutHistoryParticipantDto p : participants) {
                boolean selected = Objects.equals(p.userId(), selectedUserId);
                RoundedPanel row = new RoundedPanel(
                        new MigLayout("insets 10 12 10 12, gap 10, fillx", "[][grow][]", "[center]"),
                        10,
                        ThemePalette.BG_SURFACE,
                        selected ? ThemePalette.ACCENT : ThemePalette.BORDER);
                AvatarBadge av = new AvatarBadge(28);
                av.setUsername(p.displayName() != null ? p.displayName() : p.username());
                av.setAccentColor(p.avatarColor());

                JPanel info = new JPanel(new MigLayout("insets 0, wrap 1, gapy 2", "[grow, fill]", ""));
                info.setOpaque(false);
                JLabel nameLbl = new JLabel((p.displayName() != null ? p.displayName() : p.username()) + " (@" + p.username() + ")");
                nameLbl.setFont(ThemeTypography.BODY_BOLD);
                nameLbl.setForeground(ThemePalette.TEXT_PRIMARY);
                info.add(nameLbl);
                info.add(UiFactory.mutedLabel(formatDistance(p.totalDistanceMeters()) + " • "
                        + formatDuration(p.activeDurationSec()) + " • " + Math.round(p.caloriesBurned()) + " ккал"));

                JButton trackBtn = selected ? UiFactory.primaryButton("На карте") : UiFactory.secondaryButton("Трек");
                trackBtn.addActionListener(e -> {
                    if (onLoadTrack != null) onLoadTrack.accept(roomId, p.userId());
                });

                row.add(av);
                row.add(info, "growx");
                row.add(trackBtn);
                participantsContainer.add(row, "growx");
            }
        }
        participantsContainer.revalidate();
        participantsContainer.repaint();
    }

    public void setOnLoadPage(Consumer<Integer> onLoadPage) {
        this.onLoadPage = onLoadPage;
    }

    public void setOnOpenDetail(Consumer<Long> onOpenDetail) {
        this.onOpenDetail = onOpenDetail;
    }

    public void setOnLoadTrack(BiConsumer<Long, Long> onLoadTrack) {
        this.onLoadTrack = onLoadTrack;
    }

    private static String formatDate(Instant instant) {
        return instant != null ? DATE_FMT.format(instant) : "—";
    }

    private static String formatDistance(double meters) {
        if (meters >= 1000.0) {
            return String.format(Locale.US, "%.2f км", meters / 1000.0);
        }
        return Math.round(meters) + " м";
    }

    private static String formatDuration(long sec) {
        long s = Math.max(0, sec);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long rem = s % 60;
        return h > 0 ? String.format("%02d:%02d:%02d", h, m, rem) : String.format("%02d:%02d", m, rem);
    }

    private static String formatPace(double speedMps) {
        if (speedMps < 0.25) return "—";
        long secPerKm = Math.round(1000.0 / speedMps);
        return (secPerKm / 60) + ":" + String.format("%02d мин/км", secPerKm % 60);
    }
}
