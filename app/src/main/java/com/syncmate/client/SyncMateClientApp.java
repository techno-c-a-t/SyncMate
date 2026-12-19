package com.syncmate.client;

import com.syncmate.client.controller.MainController;
import com.syncmate.client.model.AppModel;
import com.syncmate.client.network.ApiClient;
import com.syncmate.client.theme.ThemeManager;
import com.syncmate.client.view.MainFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;

public final class SyncMateClientApp {

    private static final Logger log = LoggerFactory.getLogger(SyncMateClientApp.class);

    private SyncMateClientApp() {
    }

    public static void main(String[] args) {
        ThemeManager.apply();

        SwingUtilities.invokeLater(() -> {
            log.info("========================================");
            log.info("  SyncMate Desktop Client starting...");
            log.info("========================================");

            AppModel model = new AppModel();
            model.enableAndLoadPreferences();
            ApiClient apiClient = new ApiClient(model);
            MainFrame mainFrame = new MainFrame();
            new MainController(model, apiClient, mainFrame);

            mainFrame.setVisible(true);
            log.info("[APP] MainFrame visible");
        });
    }
}
