package com.syncmate.client.view;

import com.syncmate.client.logging.ClientLogBuffer;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

/**
 * Live log viewer dialog backed by {@link ClientLogBuffer}.
 */
public class LogViewerDialog extends JDialog {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    private final JComboBox<String> levelFilter;
    private final JTextArea logArea;
    private final Consumer<ClientLogBuffer.LogEntry> logListener;

    public LogViewerDialog(Window owner) {
        super(owner, "Логи клиента SyncMate", ModalityType.MODELESS);
        setSize(860, 540);
        setMinimumSize(new Dimension(640, 400));
        setLocationRelativeTo(owner);

        JPanel root = new JPanel(new MigLayout("fill, insets 16, wrap 1, gapy 12", "[grow, fill]", "[][grow, fill]"));
        root.setBackground(ThemePalette.BG_APP);

        logArea = new JTextArea();

        // Toolbar
        JPanel toolbar = new JPanel(new MigLayout("insets 0, gap 10, fillx", "[][][grow][][]", "[center]"));
        toolbar.setOpaque(false);

        JLabel filterLbl = UiFactory.mutedLabel("Уровень:");
        levelFilter = new JComboBox<>(new String[]{"ALL", "INFO", "WARN", "ERROR"});
        levelFilter.addActionListener(e -> reloadLogs());

        JButton copyBtn = UiFactory.secondaryButton("Копировать");
        copyBtn.addActionListener(e -> {
            StringSelection sel = new StringSelection(logArea.getText());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(sel, null);
        });

        JButton clearBtn = UiFactory.dangerOutlineButton("Очистить");
        clearBtn.addActionListener(e -> {
            ClientLogBuffer.getInstance().clear();
            logArea.setText("");
        });

        toolbar.add(filterLbl);
        toolbar.add(levelFilter);
        toolbar.add(new JPanel() {{ setOpaque(false); }}, "growx");
        toolbar.add(copyBtn);
        toolbar.add(clearBtn);
        root.add(toolbar, "growx");

        // Monospace terminal area
        logArea.setEditable(false);
        logArea.setFont(ThemeTypography.MONO_BODY);
        logArea.setBackground(ThemePalette.BG_SURFACE);
        logArea.setForeground(ThemePalette.TEXT_PRIMARY);
        logArea.setCaretColor(ThemePalette.ACCENT);

        JScrollPane scrollPane = UiFactory.scrollPane(logArea);
        root.add(scrollPane, "grow");

        setContentPane(root);

        reloadLogs();

        logListener = entry -> SwingUtilities.invokeLater(() -> {
            if (matchesFilter(entry)) {
                appendEntry(entry);
            }
        });
        ClientLogBuffer.getInstance().addListener(logListener);
    }

    private void reloadLogs() {
        logArea.setText("");
        for (ClientLogBuffer.LogEntry entry : ClientLogBuffer.getInstance().getEntries()) {
            if (matchesFilter(entry)) {
                appendEntry(entry);
            }
        }
    }

    private boolean matchesFilter(ClientLogBuffer.LogEntry entry) {
        String selected = (String) levelFilter.getSelectedItem();
        return selected == null || "ALL".equals(selected) || selected.equalsIgnoreCase(entry.level());
    }

    private void appendEntry(ClientLogBuffer.LogEntry entry) {
        String line = String.format("[%s] [%s] %s%n",
                TIME_FMT.format(entry.timestamp()),
                entry.level(),
                entry.message());
        logArea.append(line);
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    @Override
    public void dispose() {
        ClientLogBuffer.getInstance().removeListener(logListener);
        super.dispose();
    }
}
