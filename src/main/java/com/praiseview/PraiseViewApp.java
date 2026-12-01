package com.praiseview;

import com.praiseview.controller.MainController;
import com.praiseview.controller.ProjectionController;
import com.praiseview.model.ProjectionOutputConfig;
import com.praiseview.model.Theme;
import com.praiseview.service.PhoneRemoteServer;
import com.praiseview.service.BrowserProjectionServer;
import com.praiseview.service.UpdateService;
import com.praiseview.util.AppLogger;
import com.praiseview.util.PowerAwakeService;
import javafx.application.Application;
import javafx.application.HostServices;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.geometry.Rectangle2D;

import java.io.IOException;
import java.util.Objects;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import com.praiseview.model.Projectable;

public class PraiseViewApp extends Application {

    private static PraiseViewApp instance; // Static reference to the application instance
    private static ProjectionController projectionController;
    private MainController mainController; // Added reference to MainController
    private UpdateService updateService;
    private Stage primaryStage; // Keep a reference to the primary stage
    private final Map<String, ConfiguredProjectionWindow> configuredStageExtensions = new LinkedHashMap<>();

    private static HostServices staticHostServices; // Static field to hold HostServices

    @Override
    public void start(Stage primaryStage) throws IOException {
        instance = this; // Set the static instance
        this.primaryStage = primaryStage; // Store primary stage reference
        staticHostServices = getHostServices(); // Assign HostServices to the static field
        PowerAwakeService.requestAwakeMode();

        // Add handler to close projection stage when primary stage closes
        primaryStage.setOnCloseRequest(event -> {
            for (ConfiguredProjectionWindow window : new LinkedHashMap<>(configuredStageExtensions).values()) {
                if (window.stage != null) window.stage.close();
            }
            configuredStageExtensions.clear();
            BrowserProjectionServer.stopAll();
            PhoneRemoteServer.stopServer();
            PowerAwakeService.releaseAwakeMode();
            // Also ensure the application exits cleanly, especially if there are background threads
            Platform.exit();
            System.exit(0);
        });


        // Load main UI only after update check is initiated, and potentially shown later
        FXMLLoader mainLoader = new FXMLLoader(getClass().getResource("/com/praiseview/view/main-view.fxml"));
        Rectangle2D visualBounds = Screen.getPrimary().getVisualBounds();
        double initialWidth = Math.max(1000, Math.min(1280, visualBounds.getWidth() * 0.92));
        double initialHeight = Math.max(650, Math.min(820, visualBounds.getHeight() * 0.9));
        Scene mainScene = new Scene(mainLoader.load(), initialWidth, initialHeight);
    //    mainScene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/styles.css")).toExternalForm()); // Add this line

        primaryStage.setTitle("PraiseView - Operator Control");
        primaryStage.setScene(mainScene);
        primaryStage.setMinWidth(Math.min(900, visualBounds.getWidth() * 0.75));
        primaryStage.setMinHeight(Math.min(580, visualBounds.getHeight() * 0.75));
        primaryStage.show(); // Moved to Platform.runLater in update check or after if no update

        // Set application icon for the primary stage
        try {
            Image icon = new Image(Objects.requireNonNull(getClass().getResourceAsStream("/images/logo-transparent.png")));
            primaryStage.getIcons().add(icon);
        } catch (Exception e) {
            System.err.println("Error loading application icon: " + e.getMessage());
        }
        mainController = mainLoader.getController(); // Assign MainController instance
        mainController.setScene(mainScene);
        mainController.setupSceneKeyHandler();
        monitorProjectionScreenChanges();
        Platform.runLater(mainController::restoreConfiguredStageExtensionsOnStartup);

        // Initialize Update Service
        updateService = new UpdateService(getHostServices());

        // Check for updates automatically on startup without forcing a "no updates" popup.
        updateService.checkForUpdate(false);

    }

    private void monitorProjectionScreenChanges() {
        Screen.getScreens().addListener((ListChangeListener<Screen>) change ->
                Platform.runLater(() -> {
                    repositionConfiguredStageExtensions();
                }));
    }

    private void repositionConfiguredStageExtensions() {
        for (Map.Entry<String, ConfiguredProjectionWindow> entry : new LinkedHashMap<>(configuredStageExtensions).entrySet()) {
            ConfiguredProjectionWindow window = entry.getValue();
            if (window.stage == null) continue;
            Screen target = Screen.getScreens().stream()
                    .filter(screen -> screenIdentifier(screen).equals(window.displayId)).findFirst().orElse(null);
            if (target == null) {
                AppLogger.log("Configured display disconnected; closing Stage Extension: " + entry.getKey());
                window.stage.close();
            } else {
                window.stage.setX(target.getBounds().getMinX());
                window.stage.setY(target.getBounds().getMinY());
                window.stage.setWidth(target.getBounds().getWidth());
                window.stage.setHeight(target.getBounds().getHeight());
            }
        }
    }

    public static ProjectionController getProjectionController() {
        return projectionController;
    }

    public static ProjectionController getStageExtensionController(String configId) {
        if (instance == null) return null;
        ConfiguredProjectionWindow window = instance.configuredStageExtensions.get(configId);
        return window == null ? null : window.controller;
    }

    public static String connectStageExtension(ProjectionOutputConfig config, Theme theme,
                                               Projectable currentItem, int subItemIndex,
                                               boolean stageBlackout, boolean stageCleared) {
        if (instance == null) return "PraiseView application is not ready.";
        return instance.connectConfiguredStageExtension(config, theme, currentItem, subItemIndex, stageBlackout, stageCleared);
    }

    private String connectConfiguredStageExtension(ProjectionOutputConfig config, Theme theme,
                                                   Projectable currentItem, int subItemIndex,
                                                   boolean stageBlackout, boolean stageCleared) {
        if (config == null || config.getMode() != ProjectionOutputConfig.Mode.STAGE_EXTENSION) {
            return "Select a Stage Extension configuration.";
        }
        if (configuredStageExtensions.containsKey(config.getId())) return "This projection is already connected.";
        Screen target = Screen.getScreens().stream()
                .filter(screen -> screenIdentifier(screen).equals(config.getDisplayId())).findFirst().orElse(null);
        if (target == null) return "The saved display is unavailable. Edit the configuration and choose a detected display.";
        boolean displayOccupied = configuredStageExtensions.values().stream()
                .anyMatch(window -> Objects.equals(window.displayId, config.getDisplayId()));
        if (displayOccupied) return "Another configured projection is already using this display.";

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/praiseview/view/projection-view.fxml"));
            Scene scene = new Scene(loader.load());
            Stage stage = new Stage(StageStyle.UNDECORATED);
            stage.setTitle("PraiseView - " + config.getName());
            stage.setScene(scene);
            stage.setX(target.getBounds().getMinX());
            stage.setY(target.getBounds().getMinY());
            stage.setWidth(target.getBounds().getWidth());
            stage.setHeight(target.getBounds().getHeight());
            stage.setAlwaysOnTop(true);
            stage.setFullScreenExitHint("");
            stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH);
            ProjectionController controller = loader.getController();
            configuredStageExtensions.put(config.getId(), new ConfiguredProjectionWindow(
                    config.getDisplayId(), config.getThemeId(), stage, controller));
            if (projectionController == null) projectionController = controller;
            synchronizeProjectionAudio();
            stage.setOnHidden(event -> {
                ConfiguredProjectionWindow removed = configuredStageExtensions.remove(config.getId());
                if (removed != null && projectionController == removed.controller) {
                    projectionController = configuredStageExtensions.values().stream()
                            .map(window -> window.controller).findFirst().orElse(null);
                }
                synchronizeProjectionAudio();
            });
            stage.show();
            Platform.runLater(() -> applySnapshot(controller, theme, currentItem, subItemIndex,
                    config.isBlankOnConnect() || stageBlackout, stageCleared));
            return "Connected to " + target.getBounds().getWidth() + " × " + target.getBounds().getHeight() + " display.";
        } catch (Exception e) {
            AppLogger.log("Could not connect Stage Extension '" + config.getName() + "': " + e.getMessage());
            return "Could not open the projection window: " + e.getMessage();
        }
    }

    public static String disconnectStageExtension(String configId) {
        if (instance == null) return "PraiseView application is not ready.";
        ConfiguredProjectionWindow window = instance.configuredStageExtensions.remove(configId);
        if (window == null) return "This projection is not connected.";
        if (window.stage != null) window.stage.close();
        if (projectionController == window.controller) {
            projectionController = instance.configuredStageExtensions.values().stream()
                    .map(connected -> connected.controller).findFirst().orElse(null);
        }
        instance.synchronizeProjectionAudio();
        return "Projection disconnected.";
    }

    public static void setStageExtensionBlank(String configId, boolean blank, Theme theme,
                                              Projectable currentItem, int subItemIndex,
                                              boolean stageBlackout, boolean stageCleared) {
        if (instance == null) return;
        ConfiguredProjectionWindow window = instance.configuredStageExtensions.get(configId);
        if (window == null || window.controller == null) return;
        if (blank) window.controller.blackout();
        else applySnapshot(window.controller, theme, currentItem, subItemIndex, stageBlackout, stageCleared);
    }

    private static void applySnapshot(ProjectionController controller, Theme theme, Projectable item,
                                      int subItemIndex, boolean stageBlackout, boolean stageCleared) {
        if (controller == null) return;
        if (theme != null) controller.applyTheme(theme);
        if (stageBlackout) controller.blackout();
        else if (stageCleared) controller.clear();
        else if (item != null) controller.showItem(item, subItemIndex);
        else controller.clearScreen(true);
    }

    public static void broadcastStageItem(Projectable item, int subItemIndex) {
        broadcast(controller -> controller.showItem(item, subItemIndex));
    }

    public static void broadcastStageBlackout() { broadcast(ProjectionController::blackout); }

    public static void broadcastStageClear() { broadcast(ProjectionController::clear); }

    public static void broadcastStageTheme(Theme theme) {
        if (instance == null || theme == null) return;
        for (ConfiguredProjectionWindow window : instance.configuredStageExtensions.values()) {
            if (theme.getId().equals(window.themeId) && window.controller != null) {
                window.controller.applyTheme(theme);
            }
        }
    }

    public static void broadcastStageMediaPlayPause() { broadcast(ProjectionController::playPauseMedia); }

    public static void broadcastStageMediaSeek(double seconds) {
        broadcast(controller -> controller.seekMedia(seconds));
    }

    public static boolean isStageExtensionConnected(String configId) {
        return instance != null && instance.configuredStageExtensions.containsKey(configId);
    }

    public static boolean isDisplayAvailable(String displayId) {
        return instance != null && Screen.getScreens().stream()
                .anyMatch(screen -> screenIdentifier(screen).equals(displayId));
    }

    private static void broadcast(Consumer<ProjectionController> update) {
        if (instance == null) return;
        for (ConfiguredProjectionWindow window : instance.configuredStageExtensions.values()) {
            if (window.controller != null && window.controller != projectionController) update.accept(window.controller);
        }
    }

    private void synchronizeProjectionAudio() {
        for (ConfiguredProjectionWindow window : configuredStageExtensions.values()) {
            if (window.controller != null) window.controller.setMuteItemAudio(window.controller != projectionController);
        }
    }

    public static boolean hasConnectedStageExtension() {
        return instance != null && !instance.configuredStageExtensions.isEmpty();
    }

    public static String screenIdentifier(Screen screen) {
        Rectangle2D bounds = screen.getBounds();
        return String.format(java.util.Locale.ROOT, "screen:%.0f:%.0f:%.0f:%.0f",
                bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight());
    }

    private static final class ConfiguredProjectionWindow {
        private final String displayId;
        private final String themeId;
        private final Stage stage;
        private final ProjectionController controller;

        private ConfiguredProjectionWindow(String displayId, String themeId, Stage stage, ProjectionController controller) {
            this.displayId = displayId;
            this.themeId = themeId;
            this.stage = stage;
            this.controller = controller;
        }
    }

    // New static method to provide HostServices
    public static HostServices getStaticHostServices() {
        return staticHostServices;
    }

    /**
     * Checks if an extended screen (second screen) is available
     */
    public static boolean isExtendedScreenAvailable() {
        return Screen.getScreens().size() > 1;
    }

    /**
     * Gets the extended screen if available
     */
    public static Screen getExtendedScreen() {
        if (Screen.getScreens().size() > 1) {
            return Screen.getScreens().get(1);
        }
        return null;
    }

    public static void main(String[] args) {
        launch();
    }

    @Override
    public void stop() throws Exception{
        PhoneRemoteServer.stopServer();
        BrowserProjectionServer.stopAll();
        PowerAwakeService.releaseAwakeMode();
        super.stop();
    }
}
