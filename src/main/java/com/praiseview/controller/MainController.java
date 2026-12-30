package com.praiseview.controller;

import com.praiseview.PraiseViewApp;
import com.praiseview.db.DatabaseService;
import com.praiseview.model.*;
import com.praiseview.service.JsonService;
import com.praiseview.service.ProjectionConfigurationService;
import com.praiseview.service.BrowserProjectionServer;
import com.praiseview.service.PhoneRemoteServer;
import com.praiseview.service.VideoInputDiscovery;
import com.praiseview.service.VideoInputCaptureService;
import com.praiseview.service.YouTubeStreamingService;
import com.praiseview.service.AudioInputDiscovery;
import com.praiseview.service.FirstRunLibraryImportService;
import com.praiseview.service.SongMeaningSearchService;
import com.praiseview.service.UpdateService;
import com.praiseview.service.LicenseService;
import com.praiseview.service.LibrarySyncService;
import com.praiseview.service.CloudServiceClient;
import com.praiseview.util.AppLogger;
import com.praiseview.util.PowerAwakeService;
import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.SnapshotParameters;
import javafx.scene.transform.Scale;
import javafx.scene.input.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.layout.BorderPane;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;
import lombok.Getter;
import lombok.Setter;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.security.SecureRandom;
import java.util.stream.Collectors;

public class MainController {

    private static final Logger log = LogManager.getLogger(MainController.class);
    // Re-enable after reducing the JavaFX snapshot and encoder load.
    private static final boolean YOUTUBE_STREAMING_ENABLED = false;
    // Left: Service Planner
    @FXML private ListView<ServiceItem> servicePlannerList;
    @FXML private Button editSongButton;
    @FXML private Button moveUpButton;
    @FXML private Button moveDownButton;

    // Center: Stage View
    @FXML private StackPane livePreviewPane;
    @FXML private HBox livePreviewAspectContainer;
    // FXML elements for mirroring projection content
    @FXML private VBox liveTextContentContainer;
    @FXML private Label stageViewTitle;
    @FXML private Label stageViewHeading;
    @FXML private TextFlow livePreviewText;
    @FXML private ImageView liveItemImageView; // Renamed from liveImageView
    @FXML private MediaView liveItemMediaView; // Renamed from liveMediaView
    @FXML private VBox livePptPlaceholderContainer;
    @FXML private Text livePptPlaceholderText;
    @FXML private ImageView liveLogoImageView; // Added for logo in Stage View
    @FXML private Region projectionScreenStatusLight;
    @FXML private Label projectionScreenStatusLabel;
    @FXML private Label licenseStatusLabel;
    @FXML private Button manageLicenseButton;
    @FXML private Label librarySyncStatusLabel;

    // New FXML elements for theme backgrounds in live preview
    @FXML private ImageView liveThemeBackgroundImageView;
    @FXML private MediaView liveThemeBackgroundMediaView;


    // Right: Controls (moved from old right pane)
    @FXML private Button projectButton, blackoutButton, clearButton;
    @FXML private Button nextVerseButton, prevVerseButton;
    @FXML private ListView<SubItemDisplayItem> currentSubItemList; // Renamed from currentSongVersesList

    // Video Controls (newly added)
    @FXML private Button videoPlayPauseButton;
    @FXML private Button videoRewindButton;
    @FXML private Button videoForwardButton;

    // Right: Theme Editor
    @FXML private ListView<Theme> themeListView; // New FXML element for theme list
    @FXML private Button addThemeButton;
    @FXML private Button editThemeButton;
    @FXML private Button deleteThemeButton;
    @FXML private ListView<ProjectionOutputConfig> projectionOutputList;
    @FXML private Label projectionManagerStatusLabel;
    @FXML private MenuItem libraryManagementMenuItem;
    @FXML private VBox browserViewerDetailsPane;
    @FXML private TextArea browserViewerUrlArea;
    @FXML private Slider browserVideoOpacitySlider;
    @FXML private Slider browserTextOpacitySlider;
    @FXML private Button pairPhoneVideoButton;
    @FXML private TextField youtubeServerUrlField;
    @FXML private PasswordField youtubeStreamKeyField;
    @FXML private ComboBox<AudioInputDiscovery.AudioInput> youtubeAudioInputCombo;
    @FXML private ComboBox<StreamVideoMode> youtubeQualityCombo;
    @FXML private ComboBox<Integer> youtubeFrameRateCombo;
    @FXML private Label youtubeStreamStatusLabel;
    @FXML private Button startYoutubeStreamButton;
    @FXML private Button stopYoutubeStreamButton;
    @FXML private ComboBox<Theme> themeSelectionCombo; // New FXML element for theme dropdown
    @FXML private Button minimizeThemesButton; // New FXML element for minimize button
    @FXML private VBox themesPanel; // New FXML element for themes panel
    @FXML private CheckBox showTitleCheckBox; // New FXML element for show title checkbox

    // Menu Items
    @FXML private MenuItem updateApplicationMenuItem;


    // Bottom: Library
    @FXML private ListView<Song> songLibraryList;
    @FXML private TextField searchField;
    @FXML private ToggleButton meaningSearchToggle;
    @FXML private Label songSearchStatusLabel;
    @FXML private Button addSongButton;
    @FXML private Button deleteSelectedSongButton;
    @FXML private Button deleteSongCategoryButton;
    @FXML private Button deleteSongLanguageButton;
    @FXML private ComboBox<String> songLanguageFilter;
     
    // Song categories
    @FXML private TreeView<String> songCategoryList;
    @FXML private Button clearCategoryFilterButton;

    // Prayer tab
    @FXML private ListView<Prayer> prayerList;
    @FXML private Button addPrayerButton;
    @FXML private Button editPrayerButton;
    @FXML private Button deletePrayerButton;
    @FXML private Button deletePrayerCategoryButton;
    @FXML private ComboBox<String> prayerCategoryFilter;

    // Text tab
    @FXML private ListView<TextSlide> textLibraryList;
    @FXML private Button addTextButton;
    @FXML private Button editTextButton;
    @FXML private Button deleteTextButton;

    // Media tabs
    @FXML private Button openImageButton;
    @FXML private Button clearImageButton;
    @FXML private ListView<MediaItem> imageList;
    @FXML private Button deleteImageButton;
    @FXML private Button openVideoButton;
    @FXML private Button clearVideoButton;
    @FXML private ListView<MediaItem> videoList;
    @FXML private Button deleteVideoButton;
    @FXML private Button openAudioButton; // New FXML element for audio
    @FXML private Button clearAudioButton; // New FXML element for audio
    @FXML private ListView<MediaItem> audioList; // New FXML element for audio
    @FXML private Button deleteAudioButton;
    @FXML private Button openPptButton;
    @FXML private Button clearPptButton;
    @FXML private Button deletePptButton;
    @FXML private ListView<PptItem> pptList; // Changed to PptItem

    private MediaPlayer liveItemMediaPlayer; // For video playback in the live preview (content item)
    private MediaPlayer liveThemeBackgroundMediaPlayer; // For video playback in the live preview (theme background)
    private boolean syncingBrowserOpacityControls;

    private enum StreamVideoMode {
        SD_480("480p", 854, 480), HD_720("720p", 1280, 720), FULL_HD_1080("1080p", 1920, 1080);
        private final String label;
        private final int width;
        private final int height;
        StreamVideoMode(String label, int width, int height) { this.label = label; this.width = width; this.height = height; }
        int width() { return width; }
        int height() { return height; }
        @Override public String toString() { return label; }
    }


    private DatabaseService dbService = new DatabaseService();
    private JsonService jsonService = new JsonService();
    private final ProjectionConfigurationService projectionConfigurationService = new ProjectionConfigurationService();
    private UpdateService updateService; // Declare UpdateService
    private final LicenseService licenseService = new LicenseService();
    private final CloudServiceClient cloudServiceClient = new CloudServiceClient(licenseService);
    private final LibrarySyncService librarySyncService = new LibrarySyncService(dbService, licenseService);
    private Timeline licenseStatusTimeline;
    private long lastLicenseRefreshAttemptMillis;
    private boolean licenseRefreshInFlight;

    private ObservableList<Song> allSongs = FXCollections.observableArrayList();
    private FilteredList<Song> filteredSongs;
    private final ObservableList<Song> meaningSearchResults = FXCollections.observableArrayList();
    private final SongMeaningSearchService songMeaningSearchService = new SongMeaningSearchService();
    private String selectedSongCategory;
    private final Map<String, Integer> meaningMatchScores = new HashMap<>();
    private final Map<String, String> meaningMatchExplanations = new HashMap<>();
    private ObservableList<ServiceItem> serviceQueue = FXCollections.observableArrayList();
    private ObservableList<Prayer> allPrayers = FXCollections.observableArrayList();
    private FilteredList<Prayer> filteredPrayers;
    private ObservableList<TextSlide> allTexts = FXCollections.observableArrayList(); // New ObservableList for Texts
    private ObservableList<MediaItem> imageLibrary = FXCollections.observableArrayList();
    private ObservableList<MediaItem> videoLibrary = FXCollections.observableArrayList();
    private ObservableList<MediaItem> audioLibrary = FXCollections.observableArrayList(); // New ObservableList for Audio
    private ObservableList<PptItem> pptLibrary = FXCollections.observableArrayList();

    // Theme Management Getters/Setters
    // Theme Management
    @Getter
    private ObservableList<Theme> availableThemes = FXCollections.observableArrayList();
    private final ObservableList<ProjectionOutputConfig> projectionOutputConfigs = FXCollections.observableArrayList();
    private final Set<String> activeProjectionConnections = new HashSet<>();
    private static Path THEMES_FILE_PATH; // Changed to Path
    @Getter
    @Setter
    private Theme currentActiveTheme; // The theme selected in the main Theme Selector
    private boolean livePreviewThemeHiddenByBlackout = false; // Track if preview theme was hidden by blackout
    private String livePreviewBackgroundSignature = "";
    private boolean stageBlackoutActive = false;
    private boolean stageClearActive = false;
    private Timeline browserViewerStatusTimeline;
    private Timeline browserStageFrameTimeline;
    private String browserStageFrameOutputId = "";
    private long browserStageFrameTimestamp;
    private String youtubeStatusProjectionId = "";
    private String youtubeStatusMessage = "";
    private Stage localProjectionPreviewStage;
    private ProjectionController localProjectionPreviewController;
    private String localProjectionPreviewThemeId = "";
    
    // For theme pane minimize/restore state
    private double themesPanelWidth = 240; // Default width when visible

    private final java.util.concurrent.atomic.AtomicInteger currentQueueIndex = new java.util.concurrent.atomic.AtomicInteger(-1);
    private final java.util.concurrent.atomic.AtomicInteger currentSubItemIndex = new java.util.concurrent.atomic.AtomicInteger(0); // For songs: verse index, for prayers/announcements: page index
    private final Object navigationLock = new Object(); // Lock for coordinated navigation changes
    
    // Helper methods for atomic field access
    private int getCurrentQueueIndex() {
        return currentQueueIndex.get();
    }
    
    private void setCurrentQueueIndex(int value) {
        currentQueueIndex.set(value);
    }
    
    private int getCurrentSubItemIndex() {
        return currentSubItemIndex.get();
    }
    
    private void setCurrentSubItemIndex(int value) {
        currentSubItemIndex.set(value);
    }
    
    @Setter
    private javafx.scene.Scene scene;

    // Constants for preview text sizing (can be adjusted or made dynamic)
    private static final double PREVIEW_FONT_SIZE = 16.0;
    // For drag and drop reordering within servicePlannerList
    private int dragSourceIndex = -1;

    // Custom DataFormat for internal ListView reordering
    private static final DataFormat SERVICE_ITEM_REORDER = new DataFormat("application/x-java-service-item-reorder");
    
    // Track currently loaded service file for Save functionality
    private File currentServiceFile = null;
    private String currentCloudServiceId;
    private String currentCloudServiceName;
    private long currentCloudServiceRevision;
    private long activeServiceGeneration;
    private boolean cloudServiceSaveInProgress;


    // New method to initialize themes file path
    private void initializeThemesPath() {
        try {
            String userHome = System.getProperty("user.home");
            Path appDataDir = Paths.get(userHome, "AppData", "Local", "PraiseView");

            if (!Files.exists(appDataDir)) {
                Files.createDirectories(appDataDir);
                AppLogger.log("Created application data directory for themes: " + appDataDir.toAbsolutePath());
            }
            THEMES_FILE_PATH = appDataDir.resolve("themes.json");
            AppLogger.log("Themes file path: " + THEMES_FILE_PATH.toAbsolutePath());
        } catch (IOException e) {
            AppLogger.log("Error initializing themes file path: " + e.getMessage());
            // Fallback to current directory if app data path fails
            THEMES_FILE_PATH = Paths.get("themes.json");
            AppLogger.log("Falling back to current directory for themes file: " + THEMES_FILE_PATH.toAbsolutePath());
        }
    }

    @FXML
    public void initialize() {
        AppLogger.log("MainController: Initializing...");
        refreshLicenseStatus();
        dbService.setLibraryChangeListener(librarySyncService::onLocalChange);
        librarySyncService.setStatusListener(message -> Platform.runLater(() -> {
            if (librarySyncStatusLabel != null) librarySyncStatusLabel.setText(message);
            if ("Library synced".equals(message)) { loadSongs(); loadPrayers(); }
        }));
        librarySyncService.syncIfWeeklyDue();
        refreshLicenseIfDue();
        licenseStatusTimeline = new Timeline(new KeyFrame(Duration.minutes(1), event -> {
            refreshLicenseStatus();
            refreshLicenseIfDue();
            librarySyncService.syncIfWeeklyDue();
        }));
        licenseStatusTimeline.setCycleCount(Timeline.INDEFINITE);
        licenseStatusTimeline.play();
        AppLogger.log("MainController: currentSubItemList (before setup): " + (currentSubItemList != null ? "NOT NULL" : "NULL"));

        refreshProjectionScreenStatus();
        if (livePreviewAspectContainer != null) {
            livePreviewAspectContainer.widthProperty().addListener((observable, oldValue, newValue) -> resizeCenterPreviewPane());
            livePreviewAspectContainer.heightProperty().addListener((observable, oldValue, newValue) -> resizeCenterPreviewPane());
            Platform.runLater(this::resizeCenterPreviewPane);
        }
        Screen.getScreens().addListener((ListChangeListener<Screen>) change ->
                Platform.runLater(() -> {
                    refreshProjectionScreenStatus();
                    if (projectionOutputList != null) projectionOutputList.refresh();
                    updateProjectionOutputPaneStatus();
                }));

        initializeThemesPath(); // Initialize themes path first
        loadSongs();
        loadPrayers();
        loadTexts(); // Load texts on startup
        loadThemes(); // Load themes on startup
        loadProjectionConfigurations();

        Platform.runLater(this::updateCenterPreview);
        debugBackgroundImage();

        // Initialize UpdateService
        updateService = new UpdateService(PraiseViewApp.getStaticHostServices());

        // Show logo on projected screen on startup
        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.clearScreen(true);
        }
        // Show logo on live preview pane on startup
        showLivePreviewLogo();


        // Setup Song Library with Search
        filteredSongs = new FilteredList<>(allSongs, p -> true);
        songLibraryList.setItems(filteredSongs);
        songLibraryList.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(Song song, boolean empty) {
                super.updateItem(song, empty);
                if (empty || song == null) {
                    setText(null);
                    setGraphic(null);
                } else if (meaningSearchToggle != null && meaningSearchToggle.isSelected()) {
                    Label title = new Label(Objects.toString(song.getTitle(), "Untitled") + "   ·   "
                            + meaningMatchScores.getOrDefault(song.getId(), 0) + "% match");
                    Label reason = new Label(meaningMatchExplanations.getOrDefault(song.getId(), ""));
                    reason.setStyle("-fx-font-size: 10px; -fx-text-fill: #666;");
                    reason.setMaxWidth(Double.MAX_VALUE);
                    setText(null);
                    setGraphic(new VBox(2, title, reason));
                } else {
                    setGraphic(null);
                    setText(Objects.toString(song.getTitle(), "Untitled"));
                }
            }
        });

        searchField.textProperty().addListener((obs, old, newVal) -> refreshSongSearch());
        meaningSearchToggle.selectedProperty().addListener((obs, old, selected) -> {
            searchField.setPromptText(selected ? "Search a topic or meaning..." : "Search songs...");
            refreshSongSearch();
        });

        // Setup Song Categories
        initializeSongCategories();
        songCategoryList.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldItem, newItem) -> {

                    if (newItem == null) {
                        return;
                    }

                    // Ignore group headings like "📖 Mass Parts"
                    if (!newItem.isLeaf()) {
                        return;
                    }

                    String selectedCategory = newItem.getValue();
                    selectedSongCategory = selectedCategory;
                    if (deleteSongCategoryButton != null) {
                        deleteSongCategoryButton.setDisable("[All Songs]".equals(selectedCategory));
                    }
                    refreshSongSearch();
                });
         
        clearCategoryFilterButton.setOnAction(e -> {
            selectedSongCategory = null;
            songCategoryList.getSelectionModel().clearSelection();
            if (deleteSongCategoryButton != null) deleteSongCategoryButton.setDisable(true);
            refreshSongSearch();
        });
        if (deleteSongCategoryButton != null) deleteSongCategoryButton.setDisable(true);
        refreshSongSearch();

        // Setup Service Planner
        servicePlannerList.setItems(serviceQueue);
        serviceQueue.addListener((ListChangeListener<ServiceItem>) change -> sendServiceListToPhone());
        servicePlannerList.setCellFactory(lv -> new ListCell<ServiceItem>() {
            @Override
            protected void updateItem(ServiceItem serviceItem, boolean empty) { // Renamed 'item' to 'serviceItem'
                super.updateItem(serviceItem, empty);
                if (empty || serviceItem == null) {
                    setText(null);
                } else {
                    String prefix = "";
                    if (serviceItem.getContent() instanceof Song) {
                        prefix = "HYM";
                    } else if (serviceItem.getContent() instanceof Prayer) {
                        prefix = "PRY";
                    } else if (serviceItem.getContent() instanceof TextSlide) { // Handle TextSlide type
                        prefix = "TXT";
                    } else if (serviceItem.getContent() instanceof MediaItem) {
                        MediaItem media = (MediaItem) serviceItem.getContent();
                        if (media.getMediaType() == MediaItem.MediaType.IMAGE) {
                            prefix = "IMG";
                        } else if (media.getMediaType() == MediaItem.MediaType.VIDEO) {
                            prefix = "VID";
                        } else if (media.getMediaType() == MediaItem.MediaType.AUDIO) { // Handle Audio type
                            prefix = "AUD";
                        }
                    } else if (serviceItem.getContent() instanceof PptItem) {
                        prefix = "PPT";
                    }
                    setText(prefix + " - " + serviceItem.getContent().getTitle());
                }
            }
        });


        // Context menu for service list
        ContextMenu serviceContextMenu = new ContextMenu();
        MenuItem deleteItem = new MenuItem("Delete");
        serviceContextMenu.getItems().addAll(deleteItem);

        deleteItem.setOnAction(e -> {
            int selectedIdx = servicePlannerList.getSelectionModel().getSelectedIndex();
            if (selectedIdx >= 0) {
                ServiceItem removedItem = serviceQueue.remove(selectedIdx);
                // Clean up PPT temp files if a PptItem is removed
                if (removedItem != null && removedItem.getContent() instanceof PptItem) {
                    ((PptItem) removedItem.getContent()).dispose();
                }
                // Reset if we deleted the current item
                if (getCurrentQueueIndex() >= serviceQueue.size()) {
                    setCurrentQueueIndex(-1);
                }
                AppLogger.log("Item removed from service order");
            }
        });

        // Handle clicks on service items (double-click to start, right-click for context menu)
        servicePlannerList.setOnMouseClicked(e -> {
            ServiceItem selected = servicePlannerList.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && selected != null) {
                // Double-click: start from that song
                setCurrentQueueIndex(servicePlannerList.getSelectionModel().getSelectedIndex());
                setCurrentSubItemIndex(0);
                startProjection();
            } else if (e.getButton() == javafx.scene.input.MouseButton.SECONDARY && selected != null) {
                // Right-click: show context menu
                serviceContextMenu.show(servicePlannerList, e.getScreenX(), e.getScreenY());
                e.consume();
            }
        });

        // Handle DELETE key press on service list
        servicePlannerList.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.DELETE) {
                int selectedIdx = servicePlannerList.getSelectionModel().getSelectedIndex();
                if (selectedIdx >= 0) {
                    ServiceItem removedItem = serviceQueue.remove(selectedIdx);
                    // Clean up PPT temp files if a PptItem is removed
                    if (removedItem != null && removedItem.getContent() instanceof PptItem) {
                        ((PptItem) removedItem.getContent()).dispose();
                    }
                    // Reset if we deleted the current item
                    if (getCurrentQueueIndex() >= serviceQueue.size()) {
                        setCurrentQueueIndex(-1);
                    }
                    AppLogger.log("Item removed from service order");
                }
                e.consume();
            } else if (e.isControlDown() && e.getCode() == javafx.scene.input.KeyCode.UP) {
                moveServiceItemUp();
                e.consume();
            } else if (e.isControlDown() && e.getCode() == javafx.scene.input.KeyCode.DOWN) {
                moveServiceItemDown();
                e.consume();
            }
        });

        // Drag & Drop from Library to Service Order AND within Service Order
        setupDragAndDrop();

        // Button Actions
        addSongButton.setOnAction(e -> openSongEditor(null));
        if (libraryManagementMenuItem != null) libraryManagementMenuItem.setOnAction(e -> openLibraryManagement());
        if (songLanguageFilter != null) songLanguageFilter.setOnAction(e -> {
            if (deleteSongLanguageButton != null) deleteSongLanguageButton.setDisable(songLanguageFilter.getValue() == null
                    || "[All Languages]".equals(songLanguageFilter.getValue()));
            refreshSongSearch();
        });
        projectButton.setOnAction(e -> startProjection());
        blackoutButton.setOnAction(e -> blackout());
        clearButton.setOnAction(e -> clearScreen());
        editSongButton.setOnAction(e -> editSelectedSong());
        
        // Service list reorder buttons
        moveUpButton.setOnAction(e -> moveServiceItemUp());
        moveDownButton.setOnAction(e -> moveServiceItemDown());

        // Verse Navigation
        if (nextVerseButton != null) nextVerseButton.setOnAction(e -> nextItemOrSubItem());
        if (prevVerseButton != null) prevVerseButton.setOnAction(e -> previousItemOrSubItem());

        // Video Controls
        if (videoPlayPauseButton != null) videoPlayPauseButton.setOnAction(e -> playPauseMedia()); // Changed to playPauseMedia
        if (videoRewindButton != null) videoRewindButton.setOnAction(e -> onMediaRewind()); // Changed to onMediaRewind
        if (videoForwardButton != null) videoForwardButton.setOnAction(e -> onMediaForward()); // Changed to onMediaForward


        // Context menu for song library
        ContextMenu libraryContextMenu = new ContextMenu();

        songLibraryList.setOnMouseClicked(e -> {
            if (e.getButton() == javafx.scene.input.MouseButton.SECONDARY) {
                Song selected = songLibraryList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    libraryContextMenu.show(songLibraryList, e.getScreenX(), e.getScreenY());
                    e.consume();
                }
            }
        });

        // Add scene-level arrow key handler (global)
        livePreviewPane.setFocusTraversable(true);

        // Prayers
        filteredPrayers = new FilteredList<>(allPrayers, prayer -> true);
        prayerList.setItems(filteredPrayers);
        refreshPrayerCategoryFilter();
        if (prayerCategoryFilter != null) prayerCategoryFilter.setOnAction(e -> applyPrayerCategoryFilter());
        addPrayerButton.setOnAction(e -> openPrayerEditor(null));
        if (editPrayerButton != null) {
            editPrayerButton.setOnAction(e -> editSelectedPrayer());
        }

        // Texts
        if (textLibraryList != null) textLibraryList.setItems(allTexts);
        if (addTextButton != null) addTextButton.setOnAction(e -> addNewText());
        if (editTextButton != null) editTextButton.setOnAction(e -> editSelectedText());

        // Media Tab Setup
        if (imageList != null) imageList.setItems(imageLibrary);
        if (openImageButton != null) openImageButton.setOnAction(e -> openMediaFiles(MediaItem.MediaType.IMAGE));

        if (videoList != null) videoList.setItems(videoLibrary);
        if (openVideoButton != null) openVideoButton.setOnAction(e -> openMediaFiles(MediaItem.MediaType.VIDEO));

        if (audioList != null) audioList.setItems(audioLibrary); // Setup audioList
        if (openAudioButton != null) openAudioButton.setOnAction(e -> openMediaFiles(MediaItem.MediaType.AUDIO)); // Setup openAudioButton

        if (pptList != null) pptList.setItems(pptLibrary);
        if (openPptButton != null) openPptButton.setOnAction(e -> openMediaFiles(MediaItem.MediaType.PPT));

        // Theme Editor Pane Setup
        if (themeListView != null) {
            themeListView.setItems(availableThemes);
            themeListView.setCellFactory(lv -> new ListCell<Theme>() {
                private final ImageView imageView = new ImageView();
                private final Label nameLabel = new Label();
                private final HBox graphicBox = new HBox(5, imageView, nameLabel);

                {
                    imageView.setFitWidth(80); // Smaller preview image
                    imageView.setFitHeight(60);
                    imageView.setPreserveRatio(true);
                    graphicBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                }

                @Override
                protected void updateItem(Theme theme, boolean empty) {
                    super.updateItem(theme, empty);
                    if (empty || theme == null) {
                        setText(null);
                        setGraphic(null);
                    } else {
                        nameLabel.setText(theme.getName());
                        // Dynamically generate theme preview
                        imageView.setImage(createThemePreviewImage(theme, (int)imageView.getFitWidth(), (int)imageView.getFitHeight()));
                        setGraphic(graphicBox);
                    }
                }
            });

            themeListView.setOnMouseClicked(this::handleThemeSelection);
            themeListView.getSelectionModel().selectedItemProperty().addListener((obs, oldTheme, newTheme) -> {
                boolean selected = newTheme != null;
                if (editThemeButton != null) editThemeButton.setDisable(!selected || isProtectedTheme(newTheme));
                if (deleteThemeButton != null) deleteThemeButton.setDisable(!selected || availableThemes.size() <= 1 || isProtectedTheme(newTheme));
            });
        }

        if (projectionOutputList != null) {
            projectionOutputList.setItems(projectionOutputConfigs);
            projectionOutputList.setCellFactory(list -> new ListCell<>() {
                @Override
                protected void updateItem(ProjectionOutputConfig config, boolean empty) {
                    super.updateItem(config, empty);
                    if (empty || config == null) {
                        setText(null);
                    } else {
                        String state;
                        if (config.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION) {
                            state = PraiseViewApp.isStageExtensionConnected(config.getId()) ? "Connected"
                                    : PraiseViewApp.isDisplayAvailable(config.getDisplayId()) ? "Disconnected" : "Display unavailable";
                        } else {
                            BrowserProjectionServer server = BrowserProjectionServer.get(config.getId());
                            state = server == null ? "Browser viewer not running"
                                    : "Browser viewer active · " + server.getViewerCount() + " viewers";
                        }
                        setText(config.getName() + "  ·  " +
                                (config.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION ? "Stage Extension" : "Browser Video") +
                                "  ·  " + state + (config.isBlankOnConnect() ? "  ·  Starts blank" : ""));
                    }
                }
            });
            projectionOutputList.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
                boolean stoppedStream = oldValue != null && !Objects.equals(oldValue, newValue)
                        && YouTubeStreamingService.isStreaming(oldValue.getId());
                if (stoppedStream) YouTubeStreamingService.stop(oldValue.getId());
                updateProjectionOutputPaneStatus();
                refreshProjectionScreenStatus();
                updateStageViewHeading();
                updateCenterPreview();
                if (stoppedStream && projectionManagerStatusLabel != null) {
                    projectionManagerStatusLabel.setText("YouTube stream stopped because the selected projection changed.");
                }
            });
            browserViewerStatusTimeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
                ProjectionOutputConfig selected = selectedProjectionOutput();
                if (selected != null && selected.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO
                        && BrowserProjectionServer.isRunning(selected.getId())) {
                    updateProjectionOutputPaneStatus();
                    refreshProjectionScreenStatus();
                    projectionOutputList.refresh();
                }
            }));
            browserViewerStatusTimeline.setCycleCount(Timeline.INDEFINITE);
            browserViewerStatusTimeline.play();
            browserStageFrameTimeline = new Timeline(new KeyFrame(Duration.millis(33), event -> {
                ProjectionOutputConfig selected = selectedProjectionOutput();
                if (selected != null && selected.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
                    updateBrowserStageFrame(selected);
                    if (YOUTUBE_STREAMING_ENABLED && YouTubeStreamingService.isStreaming(selected.getId()) && livePreviewPane != null) {
                        double sourceWidth = Math.max(1, livePreviewPane.getWidth());
                        double sourceHeight = Math.max(1, livePreviewPane.getHeight());
                        StreamVideoMode streamMode = youtubeQualityCombo == null || youtubeQualityCombo.getValue() == null
                                ? StreamVideoMode.HD_720 : youtubeQualityCombo.getValue();
                        double renderScale = Math.min((double) streamMode.width() / sourceWidth,
                                (double) streamMode.height() / sourceHeight);
                        SnapshotParameters parameters = new SnapshotParameters();
                        parameters.setTransform(new Scale(renderScale, renderScale));
                        WritableImage streamFrame = livePreviewPane.snapshot(parameters, null);
                        YouTubeStreamingService.submitFrame(selected.getId(), streamFrame);
                    }
                }
            }));
            browserStageFrameTimeline.setCycleCount(Timeline.INDEFINITE);
            browserStageFrameTimeline.play();
        }

        if (browserVideoOpacitySlider != null && browserTextOpacitySlider != null) {
            javafx.beans.value.ChangeListener<Number> opacityListener = (obs, oldValue, newValue) -> {
                if (syncingBrowserOpacityControls) return;
                ProjectionOutputConfig selected = selectedProjectionOutput();
                if (selected == null || selected.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO) return;
                selected.setVideoOpacity(browserVideoOpacitySlider.getValue());
                selected.setTextOpacity(browserTextOpacitySlider.getValue());
                publishBrowserProjectionStates();
            };
            browserVideoOpacitySlider.valueProperty().addListener(opacityListener);
            browserTextOpacitySlider.valueProperty().addListener(opacityListener);
            javafx.event.EventHandler<javafx.scene.input.MouseEvent> persistOpacity = event -> persistProjectionConfigurations();
            browserVideoOpacitySlider.setOnMouseReleased(persistOpacity);
            browserTextOpacitySlider.setOnMouseReleased(persistOpacity);
            browserVideoOpacitySlider.setOnKeyReleased(event -> persistProjectionConfigurations());
            browserTextOpacitySlider.setOnKeyReleased(event -> persistProjectionConfigurations());
        }

        if (youtubeServerUrlField != null) youtubeServerUrlField.setText("rtmp://a.rtmp.youtube.com/live2");
        if (youtubeQualityCombo != null) {
            youtubeQualityCombo.setItems(FXCollections.observableArrayList(StreamVideoMode.values()));
            youtubeQualityCombo.setValue(StreamVideoMode.HD_720);
        }
        if (youtubeFrameRateCombo != null) {
            youtubeFrameRateCombo.setItems(FXCollections.observableArrayList(15, 24, 30));
            youtubeFrameRateCombo.setValue(15);
        }
        refreshYoutubeAudioInputs();

        // Theme Selection Dropdown Setup
        if (themeSelectionCombo != null) {
            themeSelectionCombo.setItems(availableThemes);
            themeSelectionCombo.setCellFactory(lv -> new ListCell<Theme>() {
                @Override
                protected void updateItem(Theme theme, boolean empty) {
                    super.updateItem(theme, empty);
                    if (empty || theme == null) {
                        setText(null);
                    } else {
                        setText(theme.getName());
                    }
                }
            });
            themeSelectionCombo.setButtonCell(new ListCell<Theme>() {
                @Override
                protected void updateItem(Theme theme, boolean empty) {
                    super.updateItem(theme, empty);
                    if (empty || theme == null) {
                        setText(null);
                    } else {
                        setText(theme.getName());
                    }
                }
            });
            // Set the initial selection to the current active theme
            if (currentActiveTheme != null) {
                themeSelectionCombo.setValue(currentActiveTheme);
            }
        }

        // Minimize Button Setup
        if (minimizeThemesButton != null) {
            minimizeThemesButton.setOnAction(this::minimizeThemesPane);
        }

        if (showTitleCheckBox != null) {
            // Set initial state based on the current active theme
            if (currentActiveTheme != null) {
                showTitleCheckBox.setSelected(currentActiveTheme.isShowTitle());
            } else {
                showTitleCheckBox.setSelected(true); // Default if no theme is active yet
            }
            showTitleCheckBox.setOnAction(this::handleShowTitleToggle);
        }


        AppLogger.log("MainController: currentSubItemList (after setup): " + (currentSubItemList != null ? "NOT NULL" : "NULL"));
        Platform.runLater(this::promptFirstRunLibraryImport);
    }

    private void promptFirstRunLibraryImport() {
        FirstRunLibraryImportService importer = new FirstRunLibraryImportService();
        if (!importer.shouldPrompt()) return;

        Alert prompt = new Alert(Alert.AlertType.CONFIRMATION);
        prompt.setTitle("Import Starter Libraries");
        prompt.setHeaderText("Import the PraiseView song and prayer libraries?");
        prompt.setContentText("PraiseView can import Joyful Celebration songs and the prayer collection from GitHub. "
                + "This is a one-time import for this Windows user profile. Existing matching items will be skipped.");
        prompt.getButtonTypes().setAll(new ButtonType("Import Libraries", ButtonBar.ButtonData.YES),
                new ButtonType("Not Now", ButtonBar.ButtonData.NO));
        if (scene != null && scene.getWindow() != null) prompt.initOwner(scene.getWindow());

        Optional<ButtonType> choice = prompt.showAndWait();
        if (choice.isEmpty() || choice.get().getButtonData() != ButtonBar.ButtonData.YES) {
            try { importer.markSkipped(); }
            catch (IOException e) { AppLogger.log("Could not save starter-library prompt choice: " + e.getMessage()); }
            return;
        }

        Set<String> existingSongIds = allSongs.stream().map(Song::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> existingPrayerIds = allPrayers.stream().map(Prayer::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        Alert progress = new Alert(Alert.AlertType.INFORMATION);
        progress.setTitle("Importing Starter Libraries");
        progress.setHeaderText("Importing songs and prayers");
        progress.setContentText("Downloading the library files from GitHub. You can close this window while the import continues.");
        progress.getButtonTypes().setAll(new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE));
        progress.initModality(javafx.stage.Modality.NONE);
        if (scene != null && scene.getWindow() != null) progress.initOwner(scene.getWindow());
        progress.show();

        java.util.concurrent.CompletableFuture
                .supplyAsync(() -> importer.importMissing(dbService, existingSongIds, existingPrayerIds))
                .whenComplete((result, failure) -> Platform.runLater(() -> {
                    progress.close();
                    if (failure != null) {
                        showProjectionMessage(Alert.AlertType.ERROR,
                                "The starter libraries could not be imported. PraiseView will offer the import again next time.\n\n"
                                        + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                        return;
                    }
                    loadSongs();
                    loadPrayers();
                    initializeSongCategories();
                    String summary = "Imported " + result.importedSongs() + " songs and " + result.importedPrayers() + " prayers.";
                    if (!result.errors().isEmpty()) {
                        summary += "\n\nSome files could not be imported:\n" + String.join("\n", result.errors())
                                + "\n\nPraiseView will offer the remaining import again next time.";
                    } else {
                        summary += "\nExisting matching items were skipped.";
                    }
                    showProjectionMessage(result.errors().isEmpty() ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING,
                            summary);
                }));
    }

    private void refreshProjectionScreenStatus() {
        if (projectionScreenStatusLight == null || projectionScreenStatusLabel == null) return;
        ProjectionOutputConfig selected = selectedProjectionOutput();
        boolean connected = selected != null && (selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                ? PraiseViewApp.isStageExtensionConnected(selected.getId())
                : BrowserProjectionServer.isRunning(selected.getId()));
        boolean displayUnavailable = selected != null
                && selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                && !PraiseViewApp.isDisplayAvailable(selected.getDisplayId());

        String color = connected ? "#16a34a" : "#dc2626";
        String glow = connected ? "rgba(22, 163, 74, 0.7)" : "rgba(220, 38, 38, 0.65)";
        projectionScreenStatusLight.setStyle("-fx-background-color: " + color + "; -fx-background-radius: 50%; "
                + "-fx-effect: dropshadow(gaussian, " + glow + ", 7, 0.3, 0, 0);");
        projectionScreenStatusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + color + ";");

        if (selected == null) {
            projectionScreenStatusLabel.setText("No projection selected · Disconnected");
        } else if (connected) {
            String mode = selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                    ? "Stage Extension" : "Browser Video";
            projectionScreenStatusLabel.setText(selected.getName() + " · " + mode + " · Connected");
        } else if (displayUnavailable) {
            projectionScreenStatusLabel.setText(selected.getName() + " · Display unavailable");
        } else {
            projectionScreenStatusLabel.setText(selected.getName() + " · Disconnected");
        }
    }

    public void setupSceneKeyHandler() {
        if (scene != null) {
            scene.setOnKeyPressed(this::handleArrowKey);
        }
    }

    private void handleArrowKey(KeyEvent e) {
        if (e.getCode() == KeyCode.LEFT) {
            previousItemOrSubItem();
            e.consume();
        } else if (e.getCode() == KeyCode.RIGHT) {
            nextItemOrSubItem();
            e.consume();
        }
    }

    private void loadSongs() {
        allSongs.setAll(dbService.loadAllSongs());
        refreshSongSearch();
        songLibraryList.refresh();
    }

    private void refreshSongSearch() {
        if (filteredSongs == null || searchField == null || songLibraryList == null) return;
        String query = Objects.toString(searchField.getText(), "").trim();
        boolean meaningMode = meaningSearchToggle != null && meaningSearchToggle.isSelected();

        if (meaningMode) {
            songLibraryList.setItems(meaningSearchResults);
            meaningMatchScores.clear();
            meaningMatchExplanations.clear();
            if (selectedSongCategory == null) {
                meaningSearchResults.clear();
                songSearchStatusLabel.setText("Choose a category first. Select [All Songs] to search the full library.");
            } else if (query.isEmpty()) {
                meaningSearchResults.clear();
                songSearchStatusLabel.setText("Enter a topic, theme, or idea to search this category.");
            } else {
                List<Song> categorySongs = allSongs.stream().filter(this::matchesSelectedSongCategory)
                        .filter(this::matchesSelectedSongLanguage).toList();
                List<SongMeaningSearchService.Match> matches = songMeaningSearchService.search(categorySongs, query);
                meaningSearchResults.setAll(matches.stream().map(SongMeaningSearchService.Match::song).toList());
                matches.forEach(match -> meaningMatchScores.put(match.song().getId(), match.score()));
                matches.forEach(match -> meaningMatchExplanations.put(match.song().getId(), match.explanation()));
                songLibraryList.refresh();
                songSearchStatusLabel.setText(matches.size() + " matching song" + (matches.size() == 1 ? "" : "s")
                        + " in " + selectedSongCategory + ". Scores show relative relevance, not probability.");
            }
            songLibraryList.refresh();
            return;
        }

        songLibraryList.setItems(filteredSongs);
        String lower = query.toLowerCase(Locale.ROOT);
        filteredSongs.setPredicate(song -> matchesSelectedSongCategory(song) && matchesSelectedSongLanguage(song)
                && (lower.isEmpty() || Objects.toString(song.getTitle(), "").toLowerCase(Locale.ROOT).contains(lower)
                || Objects.toString(song.getCategory(), "").toLowerCase(Locale.ROOT).contains(lower)));
        songSearchStatusLabel.setText(selectedSongCategory == null
                ? "Select a category, then choose Meaning to search by topic."
                : "Category: " + selectedSongCategory + ". Choose Meaning to search lyrics by topic.");
    }

    private boolean matchesSelectedSongCategory(Song song) {
        if (selectedSongCategory == null || "[All Songs]".equals(selectedSongCategory)) return true;
        if ("Others".equals(selectedSongCategory))
            return song.getCategory() == null || song.getCategory().trim().isEmpty();
        if (song.getCategory() == null) return false;
        return Arrays.stream(song.getCategory().split(","))
                .map(String::trim).anyMatch(selectedSongCategory::equals);
    }

    private boolean matchesSelectedSongLanguage(Song song) {
        String language = songLanguageFilter == null ? null : songLanguageFilter.getValue();
        return language == null || "[All Languages]".equals(language)
                || language.equalsIgnoreCase(Objects.toString(song.getLanguage(), "").trim());
    }

    private void deleteSelectedSong() {
        Song selected = songLibraryList.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        if (!confirmLibraryDeletion("Delete Song", "Delete '" + selected.getTitle() + "'?",
                "This permanently deletes the song and its verses from the library.")) return;
        dbService.deleteSong(selected.getId());
        allSongs.removeIf(song -> Objects.equals(song.getId(), selected.getId()));
        meaningSearchResults.removeIf(song -> Objects.equals(song.getId(), selected.getId()));
        if (selectedSongCategory != null && !"[All Songs]".equals(selectedSongCategory)
                && allSongs.stream().noneMatch(this::matchesSelectedSongCategory)) {
            selectedSongCategory = null;
            if (songCategoryList != null) songCategoryList.getSelectionModel().clearSelection();
            if (deleteSongCategoryButton != null) deleteSongCategoryButton.setDisable(true);
        }
        refreshSongSearch();
    }

    private void deleteSongsInSelectedCategory() {
        if (selectedSongCategory == null || "[All Songs]".equals(selectedSongCategory)) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Select a song category first. The All Songs group cannot be deleted as a category.");
            return;
        }
        List<Song> matches = allSongs.stream().filter(this::matchesSelectedSongCategory).toList();
        if (matches.isEmpty()) return;
        String detail = "This permanently deletes " + matches.size() + " song(s) from the library."
                + ("Others".equals(selectedSongCategory) ? "" : " Songs that also have other categories will be deleted completely.");
        if (!confirmLibraryDeletion("Delete Songs in Category", "Delete every song in '" + selectedSongCategory + "'?", detail)) return;
        matches.forEach(song -> dbService.deleteSong(song.getId()));
        Set<String> deletedIds = matches.stream().map(Song::getId).collect(java.util.stream.Collectors.toSet());
        allSongs.removeIf(song -> deletedIds.contains(song.getId()));
        meaningSearchResults.removeIf(song -> deletedIds.contains(song.getId()));
        selectedSongCategory = null;
        if (songCategoryList != null) songCategoryList.getSelectionModel().clearSelection();
        if (deleteSongCategoryButton != null) deleteSongCategoryButton.setDisable(true);
        refreshSongSearch();
    }

    private void deleteSongsInSelectedLanguage() {
        String language = songLanguageFilter == null ? null : songLanguageFilter.getValue();
        if (language == null || "[All Languages]".equals(language)) return;
        List<Song> matches = allSongs.stream()
                .filter(song -> language.equalsIgnoreCase(Objects.toString(song.getLanguage(), "").trim()))
                .toList();
        if (matches.isEmpty()) return;
        if (!confirmLibraryDeletion("Delete Songs by Language", "Delete every song in '" + language + "'?",
                "This permanently deletes " + matches.size() + " song(s) with this language from the library.")) return;
        matches.forEach(song -> dbService.deleteSong(song.getId()));
        Set<String> deletedIds = matches.stream().map(Song::getId).collect(java.util.stream.Collectors.toSet());
        allSongs.removeIf(song -> deletedIds.contains(song.getId()));
        meaningSearchResults.removeIf(song -> deletedIds.contains(song.getId()));
        refreshSongLanguageFilter();
        refreshSongSearch();
    }

    private void deleteSelectedPrayer() {
        Prayer selected = prayerList.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        if (!confirmLibraryDeletion("Delete Prayer", "Delete '" + selected.getTitle() + "'?",
                "This permanently deletes the prayer from the library.")) return;
        dbService.deletePrayer(selected.getId());
        allPrayers.removeIf(prayer -> Objects.equals(prayer.getId(), selected.getId()));
        refreshPrayerCategoryFilter();
    }

    private void deletePrayersInSelectedCategory() {
        String category = prayerCategoryFilter == null ? null : prayerCategoryFilter.getValue();
        if (category == null || "[All Prayers]".equals(category)) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Select a prayer category first. All Prayers cannot be deleted as a category.");
            return;
        }
        List<Prayer> matches = allPrayers.stream().filter(prayer -> category.equals(prayer.getCategory())).toList();
        if (matches.isEmpty()) return;
        if (!confirmLibraryDeletion("Delete Prayers in Category", "Delete every prayer in '" + category + "'?",
                "This permanently deletes " + matches.size() + " prayer(s) from the library.")) return;
        matches.forEach(prayer -> dbService.deletePrayer(prayer.getId()));
        Set<String> deletedIds = matches.stream().map(Prayer::getId).collect(java.util.stream.Collectors.toSet());
        allPrayers.removeIf(prayer -> deletedIds.contains(prayer.getId()));
        refreshPrayerCategoryFilter();
    }

    private void deleteSelectedText() {
        TextSlide selected = textLibraryList.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        if (!confirmLibraryDeletion("Delete Text", "Delete '" + selected.getTitle() + "'?",
                "This permanently deletes the text from the library.")) return;
        dbService.deleteText(selected.getId());
        allTexts.removeIf(text -> Objects.equals(text.getId(), selected.getId()));
    }

    private boolean confirmLibraryDeletion(String title, String header, String detail) {
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION, detail, ButtonType.CANCEL, ButtonType.OK);
        confirmation.setTitle(title);
        confirmation.setHeaderText(header);
        return confirmation.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private <T> void deleteSelectedLibraryItem(ListView<T> list, ObservableList<T> library,
                                               String itemName, java.util.function.Consumer<T> cleanup) {
        T selected = list == null ? null : list.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        if (!confirmLibraryDeletion("Remove " + itemName, "Remove the selected " + itemName + "?",
                "This removes it from the current PraiseView library list. The original file on disk will not be deleted.")) return;
        library.remove(selected);
        cleanup.accept(selected);
    }

    private <T> void clearLibrary(ObservableList<T> library, String libraryName,
                                  java.util.function.Consumer<T> cleanup) {
        if (library == null || library.isEmpty()) return;
        if (!confirmLibraryDeletion("Clear " + libraryName, "Remove all " + libraryName + " from the list?",
                "This removes " + library.size() + " item(s) from the current PraiseView library list. Original files on disk will not be deleted.")) return;
        List<T> removed = new ArrayList<>(library);
        library.clear();
        removed.forEach(cleanup);
    }

    private void disposePptIfUnused(PptItem ppt) {
        boolean stillQueued = serviceQueue.stream().anyMatch(item -> item.getContent() == ppt);
        if (!stillQueued) ppt.dispose();
    }

    private void refreshPrayerCategoryFilter() {
        if (prayerCategoryFilter == null) {
            applyPrayerCategoryFilter();
            return;
        }
        String previous = prayerCategoryFilter.getValue();
        TreeSet<String> categories = new TreeSet<>();
        for (Prayer prayer : allPrayers) {
            if (prayer.getCategory() != null && !prayer.getCategory().isBlank()) categories.add(prayer.getCategory().trim());
        }
        List<String> values = new ArrayList<>();
        values.add("[All Prayers]");
        values.addAll(categories);
        prayerCategoryFilter.getItems().setAll(values);
        prayerCategoryFilter.setValue(values.contains(previous) ? previous : "[All Prayers]");
        if (deletePrayerCategoryButton != null) {
            deletePrayerCategoryButton.setDisable("[All Prayers]".equals(prayerCategoryFilter.getValue()));
        }
        applyPrayerCategoryFilter();
    }

    private void applyPrayerCategoryFilter() {
        if (filteredPrayers == null) return;
        String category = prayerCategoryFilter == null ? "[All Prayers]" : prayerCategoryFilter.getValue();
        boolean allCategories = category == null || "[All Prayers]".equals(category);
        filteredPrayers.setPredicate(prayer -> allCategories || category.equals(prayer.getCategory()));
        if (deletePrayerCategoryButton != null) deletePrayerCategoryButton.setDisable(allCategories);
    }

    private void loadTexts() {
        allTexts.setAll(dbService.loadAllTexts());
        if (textLibraryList != null) {
            textLibraryList.refresh();
        }
    }

    private void initializeSongCategories() {
        // Get unique categories from all songs (handling comma-separated categories)
        Set<String> categories = new TreeSet<>();
        categories.add("[All Songs]"); // Add "All Songs" as first option
         
        boolean[] hasUncategorized = {false};
        allSongs.forEach(song -> {
            if (song.getCategory() != null && !song.getCategory().trim().isEmpty()) {
                // Split by comma and add each category individually
                String[] cats = song.getCategory().split(",");
                for (String cat : cats) {
                    String trimmedCat = cat.trim();
                    if (!trimmedCat.isEmpty()) {
                        categories.add(trimmedCat);
                    }
                }
            } else {
                hasUncategorized[0] = true;
            }
        });
         
        if (hasUncategorized[0]) {
            categories.add("Others"); // Add "Others" for uncategorized songs
        }

        TreeItem<String> root = getMassCategories(categories);

        songCategoryList.setRoot(root);
        refreshSongLanguageFilter();
        // Update the category list
        //songCategoryList.setItems(FXCollections.observableArrayList(categories));
         
        // Listen for changes to allSongs and refresh categories
        allSongs.addListener((ListChangeListener<Song>) change -> {

            Set<String> updatedCategories = new TreeSet<>();
            updatedCategories.add("[All Songs]");

            boolean hasUncategorizedSongs = false;

            for (Song song : allSongs) {

                if (song.getCategory() != null && !song.getCategory().trim().isEmpty()) {

                    for (String cat : song.getCategory().split(",")) {

                        String trimmed = cat.trim();

                        if (!trimmed.isEmpty()) {
                            updatedCategories.add(trimmed);
                        }
                    }

                } else {
                    hasUncategorizedSongs = true;
                }
            }

            if (hasUncategorizedSongs) {
                updatedCategories.add("Others");
            }

            TreeItem<String> massRoot = getMassCategories(updatedCategories);
            songCategoryList.setRoot(massRoot);
            refreshSongLanguageFilter();
        });
    }

    private static TreeItem<String> getMassCategories(Set<String> categories) {

        TreeItem<String> root = new TreeItem<>("Song Categories");
        root.setExpanded(true);

        // Always add All Songs first if present
        if (categories.contains("[All Songs]")) {
            root.getChildren().add(new TreeItem<>("[All Songs]"));
        }

        TreeItem<String> mass = new TreeItem<>("📖 Mass Parts");
        TreeItem<String> seasons = new TreeItem<>("🎄 Liturgical Seasons");
        TreeItem<String> devotion = new TreeItem<>("🙏 Devotions");
        TreeItem<String> special = new TreeItem<>("💍 Special Occasions");
        TreeItem<String> other = new TreeItem<>("📂 Other");

        // Mass Parts
        for (String cat : MASS_PART_ORDER) {
            if (categories.contains(cat)) {
                mass.getChildren().add(new TreeItem<>(cat));
            }
        }

        // Seasons
        for (String cat : SEASON_ORDER) {
            if (categories.contains(cat)) {
                seasons.getChildren().add(new TreeItem<>(cat));
            }
        }

        // Devotions
        for (String cat : DEVOTION_ORDER) {
            if (categories.contains(cat)) {
                devotion.getChildren().add(new TreeItem<>(cat));
            }
        }

        // Special Occasions
        for (String cat : SPECIAL_ORDER) {
            if (categories.contains(cat)) {
                special.getChildren().add(new TreeItem<>(cat));
            }
        }

        // Any remaining categories go under Other
        for (String cat : categories) {

            if ("[All Songs]".equals(cat)) {
                continue;
            }

            if (!MASS_PART_ORDER.contains(cat)
                    && !SEASON_ORDER.contains(cat)
                    && !DEVOTION_ORDER.contains(cat)
                    && !SPECIAL_ORDER.contains(cat)) {

                other.getChildren().add(new TreeItem<>(cat));
            }
        }

        // Only add non-empty groups
        if (!mass.getChildren().isEmpty()) {
            root.getChildren().add(mass);
        }

        if (!seasons.getChildren().isEmpty()) {
            root.getChildren().add(seasons);
        }

        if (!devotion.getChildren().isEmpty()) {
            root.getChildren().add(devotion);
        }

        if (!special.getChildren().isEmpty()) {
            root.getChildren().add(special);
        }

        if (!other.getChildren().isEmpty()) {
            root.getChildren().add(other);
        }

        return root;
    }

    private void refreshSongLanguageFilter() {
        if (songLanguageFilter == null) return;
        String previous = songLanguageFilter.getValue();
        TreeSet<String> languages = allSongs.stream()
                .map(Song::getLanguage)
                .filter(language -> language != null && !language.isBlank())
                .map(String::trim)
                .collect(Collectors.toCollection(TreeSet::new));
        List<String> options = new ArrayList<>();
        options.add("[All Languages]");
        options.addAll(languages);
        songLanguageFilter.getItems().setAll(options);
        songLanguageFilter.setValue(options.contains(previous) ? previous : "[All Languages]");
        if (deleteSongLanguageButton != null) {
            deleteSongLanguageButton.setDisable("[All Languages]".equals(songLanguageFilter.getValue()));
        }
    }
    private static final List<String> MASS_PART_ORDER = List.of(
            "Entrance Hymn",
            "Penitential Rite",
            "Gloria",
            "Responsorial Psalm",
            "Gospel Acclamation",
            "Offertory",
            "Sanctus (Holy Holy)",
            "Memorial Acclamation",
            "Lamb of God (Agnus Dei)",
            "Communion",
            "Meditation",
            "Recessional"
    );

    private static final List<String> SEASON_ORDER = List.of(
            "Advent Hymn",
            "Christmas Hymn",
            "Lenten Hymn",
            "Holy Week",
            "Easter Hymn"
    );

    private static final List<String> DEVOTION_ORDER = List.of(
            "Adoration",
            "Marian Hymn"
    );

    private static final List<String> SPECIAL_ORDER = List.of(
            "Wedding",
            "Funeral"
    );

    private void setupDragAndDrop() {
        // === Drag from Song Library ===
        songLibraryList.setOnDragDetected(e -> {
            Song selected = songLibraryList.getSelectionModel().getSelectedItem();
            if (selected != null) {
                Dragboard db = songLibraryList.startDragAndDrop(TransferMode.COPY);
                ClipboardContent content = new ClipboardContent();
                content.putString("SONG:" + selected.getId()); // Use ID for lookup
                db.setContent(content);
                e.consume();
            }
        });

        // === Drag from Prayers ===
        prayerList.setOnDragDetected(e -> {
            Prayer selected = prayerList.getSelectionModel().getSelectedItem();
            if (selected != null) {
                Dragboard db = prayerList.startDragAndDrop(TransferMode.COPY);
                ClipboardContent content = new ClipboardContent();
                content.putString("PRAYER:" + selected.getId()); // Use ID for lookup
                db.setContent(content);
                e.consume();
            }
        });

        // === Drag from Texts ===
        if (textLibraryList != null) {
            textLibraryList.setOnDragDetected(e -> {
                TextSlide selected = textLibraryList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    Dragboard db = textLibraryList.startDragAndDrop(TransferMode.COPY);
                    ClipboardContent content = new ClipboardContent();
                    content.putString("TEXT:" + selected.getId()); // Use ID for lookup
                    db.setContent(content);
                    e.consume();
                }
            });
        }

        // === Drag from Image List ===
        if (imageList != null) {
            imageList.setOnDragDetected(e -> {
                MediaItem selected = imageList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    Dragboard db = imageList.startDragAndDrop(TransferMode.COPY);
                    ClipboardContent content = new ClipboardContent();
                    content.putString("IMAGE:" + selected.getFilePath()); // Use file path for lookup
                    db.setContent(content);
                    e.consume();
            }
        });
        }

        // === Drag from Video List ===
        if (videoList != null) {
            videoList.setOnDragDetected(e -> {
                MediaItem selected = videoList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    Dragboard db = videoList.startDragAndDrop(TransferMode.COPY);
                    ClipboardContent content = new ClipboardContent();
                    content.putString("VIDEO:" + selected.getFilePath()); // Use file path for lookup
                    db.setContent(content);
                    e.consume();
                }
            });
        }

        // === Drag from Audio List ===
        if (audioList != null) {
            audioList.setOnDragDetected(e -> {
                MediaItem selected = audioList.getSelectionModel().getSelectedItem();
                if (selected != null) {
                    Dragboard db = audioList.startDragAndDrop(TransferMode.COPY);
                    ClipboardContent content = new ClipboardContent();
                    content.putString("AUDIO:" + selected.getFilePath()); // Use file path for lookup
                    db.setContent(content);
                    e.consume();
                }
            });
        }

        // === Drag from PPT List ===
        if (pptList != null) {
            pptList.setOnDragDetected(e -> {
                PptItem selected = pptList.getSelectionModel().getSelectedItem(); // Changed to PptItem
                if (selected != null) {
                    Dragboard db = pptList.startDragAndDrop(TransferMode.COPY);
                    ClipboardContent content = new ClipboardContent();
                    content.putString("PPT:" + selected.getOriginalFilePath()); // Use original file path for lookup
                    db.setContent(content);
                    e.consume();
                }
            });
        }


        // === Drop on Service Queue (from Library or for reordering) ===
        servicePlannerList.setOnDragOver(e -> {
            if (e.getDragboard().hasString() || e.getDragboard().hasContent(SERVICE_ITEM_REORDER)) {
                e.acceptTransferModes(TransferMode.COPY_OR_MOVE);
            }
            e.consume();
        });

        servicePlannerList.setOnDragDropped(e -> {
            Dragboard db = e.getDragboard();
            boolean success = false;

            if (db.hasContent(SERVICE_ITEM_REORDER)) { // Handle reordering within the list
                int draggedIdx = Integer.parseInt((String) db.getContent(SERVICE_ITEM_REORDER));
                
                // Determine the target index based on the drop location
                int targetIdx = -1;
                Node node = e.getGestureTarget() instanceof Node ? (Node) e.getGestureTarget() : null;

                // Find the ListCell that the drag is over
                ListCell<ServiceItem> targetCell = null;
                while (node != null && !(node instanceof ListCell) && node.getParent() != null) {
                    node = node.getParent();
                }
                if (node instanceof ListCell) {
                    targetCell = (ListCell<ServiceItem>) node;
                }

                if (targetCell != null && !targetCell.isEmpty()) {
                    // Dropped on an actual item
                    targetIdx = targetCell.getIndex();
                    // Determine if dropping before or after the target cell
                    // If the drop is in the lower half of the cell, insert after it
                    if (e.getY() > (targetCell.getBoundsInParent().getMinY() + targetCell.getHeight() / 2)) {
                        targetIdx++;
                    }
                } else {
                    // Dropped on empty space or an empty cell (e.g., below the last item)
                    targetIdx = serviceQueue.size(); // Append to the end
                }

                // Ensure targetIdx is within bounds
                if (targetIdx < 0) targetIdx = 0;
                if (targetIdx > serviceQueue.size()) targetIdx = serviceQueue.size();


                if (draggedIdx >= 0 && draggedIdx < serviceQueue.size()) {
                    ServiceItem draggedItem = serviceQueue.remove(draggedIdx);

                    // Adjust targetIdx if the item was removed from an earlier position
                    if (targetIdx > draggedIdx) {
                        targetIdx--;
                    }
                    // Ensure targetIdx is still valid after adjustment
                    if (targetIdx < 0) targetIdx = 0;
                    if (targetIdx > serviceQueue.size()) targetIdx = serviceQueue.size();

                    serviceQueue.add(targetIdx, draggedItem);
                    servicePlannerList.getSelectionModel().select(targetIdx);
                    AppLogger.log("Service item reordered from " + draggedIdx + " to " + targetIdx);
                    success = true;
                }
            } else if (db.hasString()) { // Handle drag from library (still uses PLAIN_TEXT)
                String data = db.getString();
                ServiceItem newItem = null;

                if (data.startsWith("SONG:")) {
                    String songId = data.substring("SONG:".length());
                    Song song = allSongs.stream().filter(s -> s.getId().equals(songId)).findFirst().orElse(null);
                    if (song != null) {
                        newItem = new ServiceItem(song);
                    }
                }
                else if (data.startsWith("PRAYER:")) {
                    String prayerId = data.substring("PRAYER:".length());
                    Prayer prayer = allPrayers.stream().filter(p -> p.getId().equals(prayerId)).findFirst().orElse(null);
                    if (prayer != null) {
                        newItem = new ServiceItem(prayer);
                    }
                }
                else if (data.startsWith("TEXT:")) { // Handle Text drag
                    String textId = data.substring("TEXT:".length());
                    // Retrieve the actual TextSlide object from allTexts
                    TextSlide text = allTexts.stream().filter(t -> t.getId().equals(textId)).findFirst().orElse(null);
                    if (text != null) {
                        newItem = new ServiceItem(text);
                    }
                }
                else if (data.startsWith("IMAGE:")) {
                    String filePath = data.substring("IMAGE:".length());
                    File file = new File(filePath);
                    if (file.exists()) {
                        newItem = new ServiceItem(new MediaItem(file, MediaItem.MediaType.IMAGE));
                    }
                }
                else if (data.startsWith("VIDEO:")) {
                    String filePath = data.substring("VIDEO:".length());
                    File file = new File(filePath);
                    if (file.exists()) {
                        newItem = new ServiceItem(new MediaItem(file, MediaItem.MediaType.VIDEO));
                    }
                }
                else if (data.startsWith("AUDIO:")) { // Handle Audio drag
                    String filePath = data.substring("AUDIO:".length());
                    File file = new File(filePath);
                    if (file.exists()) {
                        newItem = new ServiceItem(new MediaItem(file, MediaItem.MediaType.AUDIO));
                    }
                }
                else if (data.startsWith("PPT:")) {
                    String filePath = data.substring("PPT:".length());
                    File file = new File(filePath);
                    if (file.exists()) {
                        try {
                            newItem = new ServiceItem(new PptItem(file)); // Create PptItem
                        } catch (IOException ex) {
                            AppLogger.log("Failed to render PPT: " + ex.getMessage());
                            Alert alert = new Alert(Alert.AlertType.ERROR, "Failed to load PPT: " + ex.getMessage());
                            alert.show();
                        }
                    }
                }

                if (newItem != null) {
                    int targetIdx = servicePlannerList.getSelectionModel().getSelectedIndex();
                    if (targetIdx == -1) { // If dropped in empty space or no selection, add to end
                        serviceQueue.add(newItem);
                    } else {
                        serviceQueue.add(targetIdx, newItem);
                    }
                    AppLogger.log("Item added to service order: " + newItem.getContent().getTitle());
                    success = true;
                }
            }

            servicePlannerList.refresh(); // Explicitly refresh the ListView
            e.setDropCompleted(success);
            e.consume();
        });

        // === Drag within Service Queue ===
        servicePlannerList.setOnDragDetected(e -> {
            ServiceItem selectedItem = servicePlannerList.getSelectionModel().getSelectedItem();
            if (selectedItem != null && e.getButton() == MouseButton.PRIMARY) {
                Dragboard db = servicePlannerList.startDragAndDrop(TransferMode.MOVE);
                ClipboardContent content = new ClipboardContent();
                dragSourceIndex = servicePlannerList.getSelectionModel().getSelectedIndex();
                content.put(SERVICE_ITEM_REORDER, String.valueOf(dragSourceIndex)); // Use custom DataFormat
                db.setContent(content);
                e.consume();
            }
        });

        servicePlannerList.setOnDragDone(e -> {
            dragSourceIndex = -1; // Reset source index
            e.consume();
        });
    }

    private void openSongEditor(Song song) {
        SongEditorDialog dialog = new SongEditorDialog(song);
        System.out.println("Opening Song Editor for: " + (song != null ? song.getCategory() : "New Song"));
        dialog.showAndWait().ifPresent(result -> {
            dbService.saveSong(result);
            loadSongs();
            AppLogger.log("Song added/updated: " + result.getTitle());
        });
    }

    private void editSelectedSong() {
        Song selected = songLibraryList.getSelectionModel().getSelectedItem();
        if (selected != null) {
            openSongEditor(selected);
        } else {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Please select a song in the library to edit.");
            alert.show();
        }
    }

    @FXML
    private void editSelectedPrayer() {
        Prayer selected = prayerList.getSelectionModel().getSelectedItem();
        if (selected != null) {
            openPrayerEditor(selected);
        } else {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Please select a prayer in the library to edit.");
            alert.show();
        }
    }

    @FXML
    private void addNewText() {
        openTextEditor(null);
    }

    @FXML
    private void editSelectedText() {
        TextSlide selected = textLibraryList.getSelectionModel().getSelectedItem();
        if (selected != null) {
            openTextEditor(selected);
        } else {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Please select a text in the library to edit.");
            alert.show();
        }
    }

    private void openTextEditor(TextSlide text) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/praiseview/view/text-dialog.fxml"));
            DialogPane dialogPane = loader.load();

            TextDialogController controller = loader.getController();
            controller.setText(text); // Pass the text object to the controller

            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setDialogPane(dialogPane);
            dialog.initOwner(scene.getWindow());
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setResizable(true);
            applyResponsiveDialogSize(dialog, 720, 520, 520, 380);

            dialog.showAndWait().ifPresent(result -> {
                if (result == ButtonType.OK) {
                    TextSlide resultText = controller.getText();
                    if (resultText != null) {
                        dbService.saveText(resultText); // Save to DB
                        loadTexts(); // Refresh list
                        AppLogger.log("Text saved: " + resultText.getTitle());
                    }
                }
            });

        } catch (IOException e) {
            AppLogger.log("Error opening text editor: " + e.getMessage());
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Error");
            alert.setHeaderText("Could not open Text Editor");
            alert.setContentText("An error occurred while loading the text editor: " + e.getMessage());
            alert.showAndWait();
        }
    }


    // Generic method to open media files
    private void openMediaFiles(MediaItem.MediaType type) {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Open " + type.name() + " Files");

        // Set extension filters based on media type
        switch (type) {
            case IMAGE:
                fileChooser.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Image Files", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"),
                        new FileChooser.ExtensionFilter("All Files", "*.*")
                );
                break;
            case VIDEO:
                fileChooser.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Video Files", "*.mp4", "*.avi", "*.mov", "*.wmv", "*.flv"),
                        new FileChooser.ExtensionFilter("All Files", "*.*")
                );
                break;
            case AUDIO: // New case for AUDIO
                fileChooser.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Audio Files", "*.mp3", "*.wav", "*.aac", "*.m4a"),
                        new FileChooser.ExtensionFilter("All Files", "*.*")
                );
                break;
            case PPT:
                fileChooser.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Presentation Files", "*.ppt", "*.pptx"),
                        new FileChooser.ExtensionFilter("All Files", "*.*")
                );
                break;
        }

        Window ownerWindow = livePreviewPane.getScene().getWindow();
        List<File> selectedFiles = fileChooser.showOpenMultipleDialog(ownerWindow);

        if (selectedFiles != null) {
            for (File file : selectedFiles) {
                if (type == MediaItem.MediaType.PPT) {
                    try {
                        pptLibrary.add(new PptItem(file)); // Create PptItem
                    } catch (IOException e) {
                        AppLogger.log("Failed to render PPT " + file.getName() + ": " + e.getMessage());
                        Alert alert = new Alert(Alert.AlertType.ERROR, "Failed to load PPT: " + e.getMessage());
                        alert.show();
                    }
                } else if (type == MediaItem.MediaType.IMAGE) {
                    imageLibrary.add(new MediaItem(file, type)); // Create MediaItem
                } else if (type == MediaItem.MediaType.VIDEO) {
                    videoLibrary.add(new MediaItem(file, type)); // Create MediaItem
                } else if (type == MediaItem.MediaType.AUDIO) { // Add to audioLibrary
                    audioLibrary.add(new MediaItem(file, type));
                }
            }
        }
    }


    private void startProjection() {
        if (serviceQueue.isEmpty()) {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Please add items to the service order first.");
            alert.show();
            return;
        }
        if (!hasAvailableProjectionTarget()) {
            showProjectionModeChoice("No projection output is connected. Connect an extended display or run in Preview Mode on this screen.");
            return;
        }
        if (getCurrentQueueIndex() == -1) setCurrentQueueIndex(0);
        setCurrentSubItemIndex(0); // Reset sub-item position for new item

        // Update projection first, then mirror in preview
        ServiceItem item = serviceQueue.get(getCurrentQueueIndex());

        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.showItem(item.getContent(), getCurrentSubItemIndex());
        }
        stageBlackoutActive = false;
        stageClearActive = false;
        PraiseViewApp.broadcastStageItem(item.getContent(), getCurrentSubItemIndex());
        publishBrowserProjectionStates();
        updateCenterPreview(); // Mirror the projection
        livePreviewPane.requestFocus(); // Ensure focus for arrow keys
        notifyPhoneRemoteStateChanged();
    }

    private void showCurrentItem() {
        if (getCurrentQueueIndex() < 0 || getCurrentQueueIndex() >= serviceQueue.size()) {
            clearScreen();
            return;
        }

        ServiceItem item = serviceQueue.get(getCurrentQueueIndex());
        Projectable projectable = item.getContent();


        // Update projection first, then mirror in preview
        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.showItem(projectable, getCurrentSubItemIndex());
        }
        stageBlackoutActive = false;
        stageClearActive = false;
        PraiseViewApp.broadcastStageItem(projectable, getCurrentSubItemIndex());
        publishBrowserProjectionStates();
        updateCenterPreview(); // Mirror the projection
        livePreviewPane.requestFocus(); // Ensure focus for arrow keys
        notifyPhoneRemoteStateChanged();
    }

    private void notifyPhoneRemoteStateChanged() {
        sendServiceListToPhone();
        sendVerseListToPhone();
    }

    // Helper to hide all media preview elements
    private void hideAllLiveMediaViews() {
        if (liveTextContentContainer != null) {
            liveTextContentContainer.setVisible(false);
            liveTextContentContainer.setManaged(false);
        }
        if (liveItemImageView != null) {
            liveItemImageView.setVisible(false);
            liveItemImageView.setManaged(false);
            liveItemImageView.setImage(null); // Clear image
        }
        if (liveItemMediaView != null) {
            liveItemMediaView.setVisible(false);
            liveItemMediaView.setManaged(false);
            if (liveItemMediaPlayer != null) {
                liveItemMediaPlayer.stop();
                liveItemMediaPlayer.dispose();
                liveItemMediaPlayer = null;
            }
            liveItemMediaView.setMediaPlayer(null); // Clear media player
        }
        if (livePptPlaceholderContainer != null) {
            livePptPlaceholderContainer.setVisible(false);
            livePptPlaceholderContainer.setManaged(false);
        }
        // Do NOT hide the live preview logo here, showLivePreviewLogo() will handle its visibility
        // if (liveLogoImageView != null) {
        //     liveLogoImageView.setVisible(false);
        //     liveLogoImageView.setManaged(false);
        // }
        // Disable video controls when not showing video or audio
        if (videoPlayPauseButton != null) videoPlayPauseButton.setDisable(true);
        if (videoRewindButton != null) videoRewindButton.setDisable(true);
        if (videoForwardButton != null) {
            assert videoPlayPauseButton != null;
            videoPlayPauseButton.setDisable(true);
        }

        // Also hide theme background media views
        if (liveThemeBackgroundImageView != null) {
            liveThemeBackgroundImageView.setVisible(false);
            liveThemeBackgroundImageView.setManaged(false);
            liveThemeBackgroundImageView.setImage(null);
        }
        if (liveThemeBackgroundMediaView != null) {
            liveThemeBackgroundMediaView.setVisible(false);
            liveThemeBackgroundMediaView.setManaged(false);
            if (liveThemeBackgroundMediaPlayer != null) {
                liveThemeBackgroundMediaPlayer.stop();
                liveThemeBackgroundMediaPlayer.dispose();
                liveThemeBackgroundMediaPlayer = null;
            }
            liveThemeBackgroundMediaView.setMediaPlayer(null);
        }
    }

    private void resizeCenterPreviewPane() {
        if (livePreviewPane == null || livePreviewAspectContainer == null) return;
        ProjectionOutputConfig selectedOutput = selectedProjectionOutput();
        ProjectionController proj = selectedOutput != null
                && selectedOutput.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                ? PraiseViewApp.getStageExtensionController(selectedOutput.getId()) : null;
        if (proj == null) proj = projectionControllerForStageControls();
        double projectionWidth = proj != null && proj.projectionRoot != null ? proj.projectionRoot.getWidth() : 0;
        double projectionHeight = proj != null && proj.projectionRoot != null ? proj.projectionRoot.getHeight() : 0;
        double aspectRatio = projectionWidth > 0 && projectionHeight > 0
                ? projectionWidth / projectionHeight : 16.0 / 9.0;
        double availableWidth = livePreviewAspectContainer.getWidth();
        double availableHeight = livePreviewAspectContainer.getHeight();
        if (availableWidth <= 0 || availableHeight <= 0) return;

        double previewWidth = Math.min(availableWidth, availableHeight * aspectRatio);
        double previewHeight = previewWidth / aspectRatio;
        livePreviewPane.setMinSize(0, 0);
        livePreviewPane.setPrefSize(previewWidth, previewHeight);
        livePreviewPane.setMaxSize(previewWidth, previewHeight);

        Theme previewTheme = selectedOutput == null ? currentActiveTheme : availableThemes.stream()
                .filter(theme -> Objects.equals(theme.getId(), selectedOutput.getThemeId()))
                .findFirst().orElse(currentActiveTheme);
        if (previewTheme != null && projectionWidth > 0) {
            resizeCenterPreviewContent(previewTheme, previewWidth / projectionWidth, previewWidth);
        }
    }

    private void resizeCenterPreviewContent(Theme previewTheme, double scaleFactor, double previewWidth) {
        if (liveTextContentContainer != null && liveTextContentContainer.isManaged()) {
            double previewPadding = 50.0 * scaleFactor;
            double previewAvailableWidth = Math.max(0, previewWidth - 2 * previewPadding);
            liveTextContentContainer.setPadding(new Insets(previewPadding));
            liveTextContentContainer.setPrefWidth(previewWidth);
            liveTextContentContainer.setMaxWidth(previewWidth);
            liveTextContentContainer.setMaxHeight(livePreviewPane.getHeight());
            livePreviewText.setPrefWidth(previewAvailableWidth);
            livePreviewText.setMaxWidth(previewAvailableWidth);
            for (Node child : livePreviewText.getChildren()) {
                if (child instanceof Text text) {
                    text.setStyle(String.format("-fx-font-family: '%s'; -fx-font-size: %.1fpx; -fx-line-spacing: %.1fpx;",
                            previewTheme.getFontFamily(), previewTheme.getFontSize() * scaleFactor,
                            previewTheme.getLineSpacing() * scaleFactor));
                }
            }
        }
        if (stageViewTitle != null && stageViewTitle.isVisible()) {
            stageViewTitle.setStyle(String.format("-fx-font-family: '%s'; -fx-font-size: %.1fpx; -fx-text-fill: %s;",
                    previewTheme.getTitleFontFamily(), previewTheme.getTitleFontSize() * scaleFactor,
                    previewTheme.getTitleTextColor()));
        }
    }

    // This method now mirrors the projection screen
    private void updateCenterPreview() {
        AppLogger.log("MainController: updateCenterPreview called.");
        ProjectionOutputConfig selectedOutput = selectedProjectionOutput();
        Theme previewTheme = selectedOutput == null ? currentActiveTheme : availableThemes.stream()
                .filter(theme -> Objects.equals(theme.getId(), selectedOutput.getThemeId()))
                .findFirst().orElse(currentActiveTheme);
        ProjectionController proj = selectedOutput != null
                && selectedOutput.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                ? PraiseViewApp.getStageExtensionController(selectedOutput.getId()) : null;
        if (proj == null) proj = projectionControllerForStageControls();
        if (proj != null && proj == localProjectionPreviewController && previewTheme != null) {
            String signature = getPreviewBackgroundSignature(previewTheme) + "|" + previewTheme.getId()
                    + "|" + previewTheme.getFontFamily() + "|" + previewTheme.getFontSize()
                    + "|" + previewTheme.getTextColor() + "|" + previewTheme.getTextAlignment()
                    + "|" + previewTheme.isShowTitle() + "|" + previewTheme.getTitleFontFamily()
                    + "|" + previewTheme.getTitleFontSize() + "|" + previewTheme.getTitleTextColor();
            if (!Objects.equals(signature, localProjectionPreviewThemeId)) {
                proj.applyTheme(previewTheme);
                localProjectionPreviewThemeId = signature;
            }
        }
        
        // --- Start: Clear and reset all content views and media players ---
        liveTextContentContainer.setVisible(false);
        liveTextContentContainer.setManaged(false);
        liveTextContentContainer.setOpacity(1.0);
        liveItemImageView.setVisible(false);
        liveItemImageView.setManaged(false);
        liveItemImageView.setImage(null);
        liveItemMediaView.setVisible(false);
        liveItemMediaView.setManaged(false);
        if (liveItemMediaPlayer != null) {
            liveItemMediaPlayer.stop();
            liveItemMediaPlayer.dispose();
            liveItemMediaPlayer = null;
            AppLogger.log("MainController: Stopped and disposed live item media player before showing new item.");
        }
        liveItemMediaView.setMediaPlayer(null);
        livePptPlaceholderContainer.setVisible(false);
        livePptPlaceholderContainer.setManaged(false);
        liveLogoImageView.setVisible(false); // Hide logo when other content is displayed
        liveLogoImageView.setManaged(false); // Hide logo when other content is displayed
        if (videoPlayPauseButton != null) videoPlayPauseButton.setDisable(true);
        if (videoRewindButton != null) videoRewindButton.setDisable(true);
        if (videoForwardButton != null) videoPlayPauseButton.setDisable(true);
        // --- End: Clear and reset all content views and media players ---


        // Add null check here
        if (currentSubItemList != null) {
            currentSubItemList.getItems().clear(); // Clear sub-item list by default // Renamed
        }

        if (stageBlackoutActive && selectedOutput != null
                && selectedOutput.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO
                && !selectedOutput.isBlankOnConnect()) {
            renderBrowserProjectionPreview(previewTheme, selectedOutput);
            return;
        }

        if (stageBlackoutActive || (selectedOutput != null && selectedOutput.isBlankOnConnect())) {
            livePreviewPane.setStyle("-fx-background-color: black;");
            liveThemeBackgroundImageView.setVisible(false);
            liveThemeBackgroundImageView.setManaged(false);
            liveThemeBackgroundMediaView.setVisible(false);
            liveThemeBackgroundMediaView.setManaged(false);
            stageViewTitle.setText("");
            stageViewTitle.setVisible(false);
            stageViewTitle.setManaged(false);
            livePreviewThemeHiddenByBlackout = true;
            return;
        }

        if (previewTheme != null) {
            String backgroundSignature = getPreviewBackgroundSignature(previewTheme);
            if (livePreviewThemeHiddenByBlackout || !backgroundSignature.equals(livePreviewBackgroundSignature)) {
                livePreviewPane.setStyle("");
                applyThemeBackgroundToLivePreview(previewTheme);
                livePreviewBackgroundSignature = backgroundSignature;
            }
        }
        livePreviewThemeHiddenByBlackout = false;

        if (selectedOutput != null && selectedOutput.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
            renderBrowserProjectionPreview(previewTheme, selectedOutput);
            return;
        }

        if (proj == null) {
            AppLogger.log("MainController: ProjectionController is null.");
            stageViewTitle.setText(""); // Clear title even if no item
            stageViewTitle.setVisible(false); // Ensure title is hidden if no projection
            showLivePreviewLogo();
            return;
        }
        if (proj.getCurrentProjectedItem() == null) {
            AppLogger.log("MainController: No item currently projected.");
            stageViewTitle.setText(""); // Clear title even if no item
            stageViewTitle.setVisible(false); // Ensure title is hidden if no projection
            if (!stageClearActive) showLivePreviewLogo();
            return;
        }

        Projectable currentProjectedItem = proj.getCurrentProjectedItem();
        String displayedTitle = proj.getCurrentDisplayedTitle();
        String displayedContent = proj.getCurrentDisplayedContent(); // For text/PPT placeholder

        AppLogger.log("MainController: Projecting item type: " + currentProjectedItem.getType());
        AppLogger.log("MainController: Displayed Title: " + displayedTitle);
        AppLogger.log("MainController: Displayed Content (first 50 chars): " + (displayedContent != null && displayedContent.length() > 50 ? displayedContent.substring(0, 50) + "..." : displayedContent));

        // Get actual projection dimensions for proper aspect ratio
        double projectionWidth = proj.projectionRoot.getWidth();
        double projectionHeight = proj.projectionRoot.getHeight();
        double projectionAspectRatio = projectionWidth / projectionHeight; // Should be 16:9 or similar
        
        AppLogger.log("MainController: Projection dimensions - Width: " + projectionWidth + ", Height: " + projectionHeight + ", Aspect Ratio: " + projectionAspectRatio);

        // Set title visibility based on theme or title slide mode
        if (previewTheme != null && (previewTheme.isShowTitle() || proj.isCurrentSongTitleSlide())) {
            stageViewTitle.setText(displayedTitle);
            stageViewTitle.setVisible(true);
            stageViewTitle.setManaged(true);
            
            // Use actual projection dimensions for scaling
            double previewWidth = livePreviewPane.getWidth();
            double scaleFactor = previewWidth / projectionWidth;
            double previewFontSize = previewTheme.getTitleFontSize() * scaleFactor;

            stageViewTitle.setStyle(String.format(
                    "-fx-font-family: '%s'; -fx-font-size: %.1fpx; -fx-text-fill: %s;",
                    previewTheme.getTitleFontFamily(),
                    previewFontSize,
                    previewTheme.getTitleTextColor()
            ));
        } else {
            stageViewTitle.setText("");
            stageViewTitle.setVisible(false);
            stageViewTitle.setManaged(false);
        }


        switch (currentProjectedItem.getType()) {
            case "SONG":
            case "PRAYER":
            case "TEXT": // Handle Text type
            case "ANNOUNCEMENT":
                if (liveTextContentContainer != null) {
                    liveTextContentContainer.setVisible(true);
                    liveTextContentContainer.setManaged(true);
                    
                    // Calculate available width using same padding ratio as projection
                    // Projection uses: availableWidth = projectionRoot.getWidth() - (2 * TEXT_HORIZONTAL_PADDING)
                    // where TEXT_HORIZONTAL_PADDING = 50.0
                    double projectionPadding = 50.0;
                    double projectionAvailableWidth = projectionWidth - (2 * projectionPadding);
                    
                    // Scale padding proportionally for preview
                    double scaleFactor = livePreviewPane.getWidth() / projectionWidth;
                    double previewPadding = projectionPadding * scaleFactor;
                    double previewAvailableWidth = livePreviewPane.getWidth() - (2 * previewPadding);
                    
                    // Set padding on container
                    liveTextContentContainer.setPadding(new Insets(previewPadding, previewPadding, previewPadding, previewPadding));
                    
                    // Constrain TextFlow to available width for proper wrapping
                    liveTextContentContainer.setPrefWidth(livePreviewPane.getWidth());
                    liveTextContentContainer.setMaxWidth(livePreviewPane.getWidth());
                    
                    if (livePreviewText != null) {
                        livePreviewText.setPrefWidth(previewAvailableWidth);
                        livePreviewText.setMaxWidth(previewAvailableWidth);
                    }
                    
                    AppLogger.log("MainController: Preview padding scale - Projection padding: " + projectionPadding + 
                                 ", Preview padding: " + previewPadding + 
                                 ", Available width: " + previewAvailableWidth);
                }
                
                if (livePreviewText != null) {
                    livePreviewText.getChildren().clear();
                    Text mainText = new Text(displayedContent);
                    // Set fill color using theme's text color
                    try {
                        if (previewTheme != null) {
                            mainText.setFill(Color.web(previewTheme.getTextColor()));
                        } else {
                            AppLogger.log("CRITICAL: previewTheme is NULL in updateCenterPreview. Falling back to WHITE.");
                            mainText.setFill(Color.WHITE); // Fallback
                        }
                    } catch (IllegalArgumentException e) {
                        AppLogger.log("Invalid text color in preview theme: '" + (previewTheme != null ? previewTheme.getTextColor() : "NULL THEME") + "'. Falling back to WHITE. Error: " + e.getMessage());
                        mainText.setFill(Color.WHITE); // Fallback
                    }

                    // Scale text based on actual projection dimensions
                    double previewWidth = livePreviewPane.getWidth();
                    double scaleFactor = previewWidth / projectionWidth;
                    double previewFontSize = previewTheme.getFontSize() * scaleFactor;
                    double previewLineSpacing = previewTheme.getLineSpacing() * scaleFactor;

                    mainText.setStyle(String.format(
                            "-fx-font-family: '%s'; " +
                                    "-fx-font-size: %.1fpx; " +
                                    "-fx-line-spacing: %.1fpx;",
                            previewTheme.getFontFamily(),
                            previewFontSize,
                            previewLineSpacing
                    ));
                    livePreviewText.getChildren().add(mainText);
                    String alignment = previewTheme != null ? previewTheme.getTextAlignment() : null;
                    if ("LEFT".equalsIgnoreCase(alignment)) {
                        livePreviewText.setTextAlignment(javafx.scene.text.TextAlignment.LEFT);
                    } else if ("RIGHT".equalsIgnoreCase(alignment)) {
                        livePreviewText.setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
                    } else {
                        livePreviewText.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
                    }
                }

                // Update sub-item list for text-based items
                updateSubItemList(currentProjectedItem); // Generalized call
                // Select the current sub-item in the list
                if (proj.getCurrentSubItemIndex() >= 0 && currentSubItemList != null && proj.getCurrentSubItemIndex() < currentSubItemList.getItems().size()) {
                    currentSubItemList.getSelectionModel().select(proj.getCurrentSubItemIndex());
                    currentSubItemList.scrollTo(proj.getCurrentSubItemIndex());
                }
                break;

            case "IMAGE":
                if (liveItemImageView != null) {
                    liveItemImageView.setVisible(true);
                    liveItemImageView.setManaged(true);
                    File imageFile = new File(((MediaItem)currentProjectedItem).getFilePath());
                    AppLogger.log("MainController: Loading image for preview: " + imageFile.getAbsolutePath());
                    if (imageFile.exists()) {
                        try {
                            Image image = new Image(imageFile.toURI().toString());
                            liveItemImageView.setImage(image);
                            // Bind image view size to parent pane size
                            liveItemImageView.fitWidthProperty().bind(livePreviewPane.widthProperty());
                            liveItemImageView.fitHeightProperty().bind(livePreviewPane.heightProperty());
                            liveItemImageView.setPreserveRatio(true);
                            AppLogger.log("MainController: Image loaded successfully for preview.");
                        } catch (Exception e) {
                            AppLogger.log("MainController: Error loading image for preview: " + e.getMessage());
                            // Fallback to text error
                            if (liveTextContentContainer != null) {
                                liveTextContentContainer.setVisible(true);
                                liveTextContentContainer.setManaged(true);
                            }
                            stageViewTitle.setText("Error Loading Image");
                            if (livePreviewText != null) {
                                livePreviewText.getChildren().clear();
                                livePreviewText.getChildren().add(new Text("Error loading image: " + imageFile.getName() + "\n" + e.getMessage()));
                            }
                        }
                    } else {
                        AppLogger.log("MainController: Image file not found for preview: " + imageFile.getAbsolutePath());
                        // Display error message on screen
                        if (liveTextContentContainer != null) {
                            liveTextContentContainer.setVisible(true);
                            liveTextContentContainer.setManaged(true);
                        }
                        stageViewTitle.setText("Error Loading Image");
                        if (livePreviewText != null) {
                            livePreviewText.getChildren().clear();
                            livePreviewText.getChildren().add(new Text("File not found: " + imageFile.getName()));
                        }
                    }
                } else {
                    AppLogger.log("MainController: liveItemImageView is null.");
                }
                break;

            case "VIDEO":
            case "AUDIO": // Handle AUDIO type similarly to VIDEO for media controls
                if (liveItemMediaView != null) {
                    liveItemMediaView.setVisible(currentProjectedItem.getType().equals("VIDEO")); // Only show MediaView for video
                    liveItemMediaView.setManaged(currentProjectedItem.getType().equals("VIDEO")); // Only manage MediaView for video

                    File mediaFile = new File(((MediaItem)currentProjectedItem).getFilePath());
                    AppLogger.log("MainController: Preparing " + currentProjectedItem.getType() + " preview for: " + mediaFile.getAbsolutePath());
                    if (mediaFile.exists()) {
                        Media media = new Media(mediaFile.toURI().toString());
                        // liveItemMediaPlayer is already stopped/disposed at the start of updateCenterPreview
                        liveItemMediaPlayer = new MediaPlayer(media);
                        liveItemMediaView.setMediaPlayer(liveItemMediaPlayer);
                        liveItemMediaPlayer.setCycleCount(MediaPlayer.INDEFINITE); // Loop video/audio
                        liveItemMediaPlayer.setVolume(0.0); // Always mute the preview media player
                        liveItemMediaPlayer.play(); // Explicitly play the media

                        liveItemMediaView.fitWidthProperty().bind(livePreviewPane.widthProperty());
                        liveItemMediaView.fitHeightProperty().bind(livePreviewPane.heightProperty());
                        liveItemMediaView.setPreserveRatio(true);

                        // Enable media controls
                        if (videoPlayPauseButton != null) {
                            videoPlayPauseButton.setDisable(false);
                            videoPlayPauseButton.setText("Pause"); // Initial state
                        }
                        if (videoRewindButton != null) videoRewindButton.setDisable(false);
                        if (videoForwardButton != null) videoForwardButton.setDisable(false);

                        liveItemMediaPlayer.statusProperty().addListener((obs, oldStatus, newStatus) -> {
                            if (videoPlayPauseButton != null) {
                                if (newStatus == MediaPlayer.Status.PLAYING) {
                                    videoPlayPauseButton.setText("Pause");
                                } else {
                                    videoPlayPauseButton.setText("Play");
                                }
                            }
                        });

                    } else {
                        AppLogger.log("MainController: " + currentProjectedItem.getType() + " file not found for preview: " + mediaFile.getAbsolutePath());
                        // Display error message on screen
                        if (liveTextContentContainer != null) {
                            liveTextContentContainer.setVisible(true);
                            liveTextContentContainer.setManaged(true);
                        }
                        stageViewTitle.setText("Error Loading " + currentProjectedItem.getType());
                        if (livePreviewText != null) {
                            livePreviewText.getChildren().clear();
                            livePreviewText.getChildren().add(new Text("File not found: " + mediaFile.getName()));
                        }
                    }
                } else {
                    AppLogger.log("MainController: liveItemMediaView is null.");
                }
                break;

            case "PPT":
                if (liveItemImageView != null) { // Reuse liveItemImageView for PPT slides
                    liveItemImageView.setVisible(true);
                    liveItemImageView.setManaged(true);
                    PptItem pptItem = (PptItem) currentProjectedItem;
                    if (pptItem.getRenderedSlideImagePaths() != null && !pptItem.getRenderedSlideImagePaths().isEmpty()) {
                        String slideImagePath = pptItem.getSubItemContent(proj.getCurrentSubItemIndex(), PREVIEW_FONT_SIZE, livePreviewPane.getWidth(), livePreviewPane.getHeight());
                        File slideImageFile = new File(slideImagePath);
                        AppLogger.log("MainController: Loading PPT slide image for preview: " + slideImageFile.getAbsolutePath());

                        if (slideImageFile.exists()) {
                            try {
                                Image slideImage = new Image(slideImageFile.toURI().toString());
                                liveItemImageView.setImage(slideImage);
                                liveItemImageView.fitWidthProperty().bind(livePreviewPane.widthProperty());
                                liveItemImageView.fitHeightProperty().bind(livePreviewPane.heightProperty());
                                liveItemImageView.setPreserveRatio(true);
                                AppLogger.log("MainController: PPT slide image loaded successfully for preview.");
                            } catch (Exception e) {
                                AppLogger.log("MainController: Error loading PPT slide image for preview: " + e.getMessage());
                                // Fallback to text error
                                if (liveTextContentContainer != null) {
                                    liveTextContentContainer.setVisible(true);
                                    liveTextContentContainer.setManaged(true);
                                }
                                stageViewTitle.setText("Error Loading PPT Slide");
                                if (livePreviewText != null) {
                                    livePreviewText.getChildren().clear();
                                    livePreviewText.getChildren().add(new Text("Failed to load slide " + (proj.getCurrentSubItemIndex() + 1) + ": " + slideImageFile.getName() + "\n" + e.getMessage()));
                                }
                            }
                        } else {
                            AppLogger.log("MainController: PPT slide image file not found for preview: " + slideImageFile.getAbsolutePath());
                            // Fallback to text error
                            if (liveTextContentContainer != null) {
                                liveTextContentContainer.setVisible(true);
                                liveTextContentContainer.setManaged(true);
                            }
                            stageViewTitle.setText("Error Loading PPT Slide");
                            if (livePreviewText != null) {
                                livePreviewText.getChildren().clear();
                                livePreviewText.getChildren().add(new Text("File not found: " + slideImageFile.getName()));
                            }
                        }
                    } else {
                        AppLogger.log("MainController: No rendered slides found for PPT preview: " + pptItem.getTitle());
                        if (liveTextContentContainer != null) {
                            liveTextContentContainer.setVisible(true);
                            liveTextContentContainer.setManaged(true);
                        }
                        stageViewTitle.setText("Error Loading PPT");
                        if (livePreviewText != null) {
                            livePreviewText.getChildren().clear();
                            livePreviewText.getChildren().add(new Text("No slides rendered for: " + pptItem.getTitle()));
                        }
                    }

                } else {
                    AppLogger.log("MainController: liveItemImageView is null for PPT preview.");
                }
                // Update sub-item list for PPT slides
                updateSubItemList(currentProjectedItem); // Generalized call
                // Select the current sub-item in the list
                if (proj.getCurrentSubItemIndex() >= 0 && currentSubItemList != null && proj.getCurrentSubItemIndex() < currentSubItemList.getItems().size()) {
                    currentSubItemList.getSelectionModel().select(proj.getCurrentSubItemIndex());
                    currentSubItemList.scrollTo(proj.getCurrentSubItemIndex());
                }
                break;

            default:
                if (liveTextContentContainer != null) {
                    liveTextContentContainer.setVisible(true);
                    liveTextContentContainer.setManaged(true);
                }
                stageViewTitle.setText("Unsupported Item Type");
                if (livePreviewText != null) {
                    livePreviewText.getChildren().clear();
                    livePreviewText.getChildren().add(new Text("Cannot display: " + currentProjectedItem.getType()));
                }
                AppLogger.log("MainController: Unsupported item type: " + currentProjectedItem.getType());
                break;
        }
    }

    private void renderBrowserProjectionPreview(Theme theme, ProjectionOutputConfig config) {
        liveTextContentContainer.setOpacity(config.getTextOpacity());
        liveItemImageView.setVisible(false);
        liveItemImageView.setManaged(false);
        liveItemImageView.setImage(null);
        liveItemImageView.setOpacity(config.getVideoOpacity());
        liveItemImageView.setPreserveRatio(false);
        liveItemImageView.toFront();
        liveTextContentContainer.toFront();
        liveItemMediaView.setVisible(false);
        liveItemMediaView.setManaged(false);
        livePptPlaceholderContainer.setVisible(false);
        livePptPlaceholderContainer.setManaged(false);
        liveLogoImageView.setVisible(false);
        liveLogoImageView.setManaged(false);
        if (stageViewTitle != null) {
            stageViewTitle.setText("");
            stageViewTitle.setVisible(false);
            stageViewTitle.setManaged(false);
        }
        ProjectionController projectedOutput = projectionControllerForStageControls();
        Projectable item = projectedOutput == null ? null : projectedOutput.getCurrentProjectedItem();
        ServiceItem serviceItem = getCurrentQueueIndex() >= 0 && getCurrentQueueIndex() < serviceQueue.size()
                ? serviceQueue.get(getCurrentQueueIndex()) : null;
        if (item == null) item = serviceItem == null ? null : serviceItem.getContent();
        if (item != null) {
            updateSubItemList(item);
            int selectedSubItem = projectedOutput != null && projectedOutput.getCurrentProjectedItem() == item
                    ? projectedOutput.getCurrentSubItemIndex() : getCurrentSubItemIndex();
            if (currentSubItemList != null && selectedSubItem >= 0
                    && selectedSubItem < currentSubItemList.getItems().size()) {
                currentSubItemList.getSelectionModel().select(selectedSubItem);
                currentSubItemList.scrollTo(selectedSubItem);
            }
        }
        if (stageBlackoutActive || config.isBlankOnConnect()) {
            livePreviewPane.setStyle("-fx-background-color: black;");
            liveThemeBackgroundImageView.setVisible(false);
            liveThemeBackgroundImageView.setManaged(false);
            liveThemeBackgroundMediaView.setVisible(false);
            liveThemeBackgroundMediaView.setManaged(false);
            livePreviewThemeHiddenByBlackout = true;
            if (stageBlackoutActive && !config.isBlankOnConnect()) updateBrowserStageFrame(config);
            return;
        }

        if (theme != null) {
            String backgroundSignature = getPreviewBackgroundSignature(theme);
            if (livePreviewThemeHiddenByBlackout
                    || !backgroundSignature.equals(livePreviewBackgroundSignature)) {
                livePreviewPane.setStyle("");
                applyThemeBackgroundToLivePreview(theme);
                livePreviewBackgroundSignature = backgroundSignature;
            }
        }
        livePreviewThemeHiddenByBlackout = false;

        if (stageClearActive) {
            updateBrowserStageFrame(config);
            return;
        }

        updateBrowserStageFrame(config);
        if (item == null) {
            if (!liveItemImageView.isVisible()) showLivePreviewLogo();
            return;
        }

        String type = item.getType();
        if ("IMAGE".equals(type) || "VIDEO".equals(type)) {
            // Browser projections do not render library media files yet. Keep the live source
            // visible by itself until browser media playback is implemented.
            liveTextContentContainer.setVisible(false);
            liveTextContentContainer.setManaged(false);
            liveThemeBackgroundImageView.setVisible(false);
            liveThemeBackgroundImageView.setManaged(false);
            liveThemeBackgroundMediaView.setVisible(false);
            liveThemeBackgroundMediaView.setManaged(false);
            livePreviewPane.setStyle("-fx-background-color: black;");
            livePreviewThemeHiddenByBlackout = true;
            if (stageViewTitle != null) {
                stageViewTitle.setText("");
                stageViewTitle.setVisible(false);
                stageViewTitle.setManaged(false);
            }
            updateBrowserStageFrame(config);
            if (config.getSourceType() == ProjectionOutputConfig.SourceType.NONE && livePreviewText != null) {
                liveTextContentContainer.setVisible(true);
                liveTextContentContainer.setManaged(true);
                livePreviewText.getChildren().setAll(new Text("Select a live video source to show video while media slides are selected."));
            }
            return;
        }

        if (!List.of("SONG", "PRAYER", "TEXT", "ANNOUNCEMENT").contains(type)) {
            liveTextContentContainer.setVisible(true);
            liveTextContentContainer.setManaged(true);
            if (livePreviewText != null) {
                livePreviewText.getChildren().setAll(new Text("This content type will be available in the browser viewer in a later phase."));
            }
            return;
        }

        liveTextContentContainer.setVisible(true);
        liveTextContentContainer.setManaged(true);
        String text = "";
        int subItemIndex = projectedOutput != null && projectedOutput.getCurrentProjectedItem() == item
                ? projectedOutput.getCurrentSubItemIndex() : getCurrentSubItemIndex();
        try {
            if (projectedOutput != null && projectedOutput.getCurrentProjectedItem() == item) {
                text = projectedOutput.getCurrentDisplayedContent();
            } else {
                boolean titleSlide = item instanceof Song && theme != null
                        && theme.isShowTitleAsFirstSlide() && subItemIndex == 0;
                if (!titleSlide) text = item.getSubItemContent(subItemIndex,
                        theme == null ? PREVIEW_FONT_SIZE : theme.getFontSize(), 1600, 900);
            }
        } catch (Exception e) {
            AppLogger.log("Could not render selected browser projection preview: " + e.getMessage());
        }
        if (stageViewTitle != null && theme != null && (theme.isShowTitle() || text.isEmpty())) {
            stageViewTitle.setText(item.getTitle());
            stageViewTitle.setVisible(true);
            stageViewTitle.setManaged(true);
            double previewScale = livePreviewPane.getWidth() / 1600.0;
            stageViewTitle.setStyle(String.format("-fx-font-family: '%s'; -fx-font-size: %.1fpx; -fx-text-fill: %s;",
                    theme.getTitleFontFamily(), theme.getTitleFontSize() * previewScale, theme.getTitleTextColor()));
        }
        if (livePreviewText != null) {
            Text textNode = new Text(text);
            if (theme != null) {
                textNode.setFill(Color.web(theme.getTextColor()));
                double previewScale = livePreviewPane.getWidth() / 1600.0;
                textNode.setStyle(String.format("-fx-font-family: '%s'; -fx-font-size: %.1fpx; -fx-line-spacing: %.1fpx;",
                        theme.getFontFamily(), theme.getFontSize() * previewScale, theme.getLineSpacing() * previewScale));
                livePreviewText.setTextAlignment(switch (theme.getTextAlignment().toUpperCase(Locale.ROOT)) {
                    case "LEFT" -> javafx.scene.text.TextAlignment.LEFT;
                    case "RIGHT" -> javafx.scene.text.TextAlignment.RIGHT;
                    default -> javafx.scene.text.TextAlignment.CENTER;
                });
            }
            livePreviewText.getChildren().setAll(textNode);
        }
    }

    private void updateBrowserStageFrame(ProjectionOutputConfig config) {
        if (config == null || livePreviewPane == null || liveItemImageView == null
                || config.isBlankOnConnect()) return;
        ProjectionController projectedOutput = projectionControllerForStageControls();
        Projectable currentItem = projectedOutput == null ? null : projectedOutput.getCurrentProjectedItem();
        if (currentItem == null && getCurrentQueueIndex() >= 0 && getCurrentQueueIndex() < serviceQueue.size()) {
            currentItem = serviceQueue.get(getCurrentQueueIndex()).getContent();
        }
        boolean mediaFallback = currentItem != null
                && ("IMAGE".equals(currentItem.getType()) || "VIDEO".equals(currentItem.getType()));
        double previewOpacity = stageBlackoutActive || stageClearActive || mediaFallback
                ? 1.0 : config.getVideoOpacity();
        BrowserProjectionServer selectedServer = BrowserProjectionServer.get(config.getId());
        long frameTimestamp = selectedServer == null ? 0 : selectedServer.getCurrentVideoFrameTimestamp();
        if (Objects.equals(browserStageFrameOutputId, config.getId())
                && frameTimestamp > 0 && frameTimestamp == browserStageFrameTimestamp
                && liveItemImageView.isVisible()) {
            liveItemImageView.setOpacity(previewOpacity);
            return;
        }
        byte[] cameraFrame = selectedServer == null ? null : selectedServer.getCurrentVideoFrame();
        if (cameraFrame != null && cameraFrame.length > 0) {
            try (java.io.ByteArrayInputStream input = new java.io.ByteArrayInputStream(cameraFrame)) {
                javafx.scene.image.Image frameImage = new javafx.scene.image.Image(input,
                        Math.max(1, livePreviewPane.getWidth()), Math.max(1, livePreviewPane.getHeight()),
                        false, true);
                liveItemImageView.setImage(frameImage);
                liveItemImageView.setOpacity(previewOpacity);
                liveItemImageView.setVisible(true);
                liveItemImageView.setManaged(true);
                liveItemImageView.toFront();
                liveTextContentContainer.toFront();
                browserStageFrameOutputId = config.getId();
                browserStageFrameTimestamp = frameTimestamp;
            } catch (Exception e) {
                AppLogger.log("Could not render selected browser camera in Stage View: " + e.getMessage());
            } finally {
                java.util.Arrays.fill(cameraFrame, (byte) 0);
            }
        } else {
            liveItemImageView.setVisible(false);
            liveItemImageView.setManaged(false);
            liveItemImageView.setImage(null);
            browserStageFrameOutputId = config.getId();
            browserStageFrameTimestamp = 0;
        }
    }

    private void publishBrowserProjectionStates() {
        ProjectionController projectedOutput = projectionControllerForStageControls();
        ServiceItem queuedItem = getCurrentQueueIndex() >= 0 && getCurrentQueueIndex() < serviceQueue.size()
                ? serviceQueue.get(getCurrentQueueIndex()) : null;
        for (ProjectionOutputConfig config : projectionOutputConfigs) {
            if (config.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO) continue;
            BrowserProjectionServer server = BrowserProjectionServer.get(config.getId());
            if (server == null) continue;

            Theme theme = availableThemes.stream()
                    .filter(candidate -> Objects.equals(candidate.getId(), config.getThemeId()))
                    .findFirst().orElse(currentActiveTheme);
            String title = "";
            String type = "";
            String text = "";
            if (!stageBlackoutActive && !stageClearActive) {
                Projectable item = projectedOutput == null ? null : projectedOutput.getCurrentProjectedItem();
                int subItem = projectedOutput == null ? getCurrentSubItemIndex() : projectedOutput.getCurrentSubItemIndex();
                if (item == null && queuedItem != null) item = queuedItem.getContent();
                if (item != null) {
                    type = item.getType();
                    title = projectedOutput != null && projectedOutput.getCurrentProjectedItem() == item
                            ? projectedOutput.getCurrentDisplayedTitle() : item.getTitle();
                    if (projectedOutput != null && projectedOutput.getCurrentProjectedItem() == item) {
                        text = projectedOutput.getCurrentDisplayedContent();
                    } else if (!"IMAGE".equals(type) && !"VIDEO".equals(type) && !"PPT".equals(type)) {
                        try {
                            boolean titleSlide = item instanceof Song && theme != null
                                    && theme.isShowTitleAsFirstSlide() && subItem == 0;
                            if (!titleSlide) {
                                int contentIndex = item instanceof Song && theme != null && theme.isShowTitleAsFirstSlide()
                                        ? Math.max(0, subItem - 1) : subItem;
                                text = item.getSubItemContent(contentIndex,
                                        theme == null ? 48 : theme.getFontSize(), 1600, 900);
                            }
                        } catch (Exception e) {
                            AppLogger.log("Could not create browser projection text for '" + item.getTitle() + "': " + e.getMessage());
                        }
                    }
                }
            }
            String backgroundImagePath = theme == null ? "" : theme.getBackgroundImagePath();
            File backgroundImage = backgroundImagePath == null || backgroundImagePath.isBlank()
                    ? null : new File(backgroundImagePath);
            boolean hasBackgroundImage = backgroundImage != null && backgroundImage.isFile();
            String backgroundImageVersion = hasBackgroundImage
                    ? backgroundImage.length() + "-" + backgroundImage.lastModified() : "";
            BrowserProjectionServer.PresentationState state = new BrowserProjectionServer.PresentationState(
                    title, type, text, stageBlackoutActive, stageClearActive, config.isBlankOnConnect(),
                    theme == null ? "#000000" : theme.getBackgroundColor(),
                    theme == null ? "#FFFFFF" : theme.getTextColor(),
                    theme == null ? "Arial" : theme.getFontFamily(),
                    theme == null ? 48 : theme.getFontSize(),
                    theme == null ? "Arial" : theme.getTitleFontFamily(),
                    theme == null ? 32 : theme.getTitleFontSize(),
                    theme != null && theme.isShowTitle(),
                    theme != null && theme.isShowTitleAsFirstSlide(),
                    theme == null ? "#FFD700" : theme.getTitleTextColor(),
                    theme == null ? 8 : theme.getLineSpacing(),
                    theme == null ? "center" : theme.getTextAlignment().toLowerCase(Locale.ROOT),
                    hasBackgroundImage, backgroundImageVersion,
                    config.getVideoOpacity(), config.getTextOpacity(),
                    config.getSourceType() != ProjectionOutputConfig.SourceType.NONE);
            server.publish(state, hasBackgroundImage ? backgroundImagePath : null);
        }
    }

    @FXML
    private void playPauseMedia() { // Renamed from playPauseVideo
        // Control local preview media player
        if (liveItemMediaPlayer != null) {
            if (liveItemMediaPlayer.getStatus() == MediaPlayer.Status.PLAYING) {
                liveItemMediaPlayer.pause();
                if (videoPlayPauseButton != null) videoPlayPauseButton.setText("Play");
            } else {
                liveItemMediaPlayer.play();
                if (videoPlayPauseButton != null) videoPlayPauseButton.setText("Pause");
            }
        }

        // Control projection media player
        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.playPauseMedia(); // Changed to playPauseMedia
        }
        PraiseViewApp.broadcastStageMediaPlayPause();
    }

    @FXML
    private void onMediaRewind() { // Renamed from onVideoRewind
        seekMedia(-10.0); // Changed to seekMedia
    }

    @FXML
    private void onMediaForward() { // Renamed from onVideoForward
        seekMedia(10.0); // Changed to seekMedia
    }

    public boolean handleRemoteCommand(String command) {
        if (command == null || command.isBlank()) {
            return false;
        }

        String trimmed = command.trim();
        
        // Handle JSON commands with parameters
        if (trimmed.startsWith("{")) {
            return handleJsonRemoteCommand(trimmed);
        }
        
        // Handle simple text commands
        return handleSimpleRemoteCommand(trimmed.toLowerCase(Locale.ROOT));
    }

    private boolean handleJsonRemoteCommand(String jsonCommand) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            java.util.Map<String, Object> cmdMap = mapper.readValue(jsonCommand, java.util.Map.class);
            
            String cmd = (String) cmdMap.get("command");
            if (cmd == null) {
                return false;
            }
            
            cmd = cmd.toLowerCase(Locale.ROOT);
            
            return switch (cmd) {
                case "get-services" -> {
                    sendServiceListToPhone();
                    yield true;
                }
                case "select-service" -> {
                    Object indexObj = cmdMap.get("index");
                    if (indexObj != null) {
                        int index = ((Number) indexObj).intValue();
                        selectServiceAndSendVerses(index);
                        yield true;
                    }
                    yield false;
                }
                case "select-verse" -> {
                    Object verseIndexObj = cmdMap.get("verse_index");
                    Object contentIdObj = cmdMap.get("content_id");
                    if (verseIndexObj != null && contentIdObj != null) {
                        int verseIndex = ((Number) verseIndexObj).intValue();
                        String contentId = (String) contentIdObj;
                        selectVerseAndProject(contentId, verseIndex);
                        yield true;
                    }
                    yield false;
                }
                default -> handleSimpleRemoteCommand(cmd);
            };
        } catch (Exception e) {
            AppLogger.log("Error parsing JSON remote command: " + e.getMessage());
            return false;
        }
    }

    private boolean handleSimpleRemoteCommand(String command) {
        return switch (command) {
            case "start", "project" -> {
                startProjection();
                yield true;
            }
            case "next" -> {
                nextItemOrSubItem();
                yield true;
            }
            case "previous", "prev" -> {
                previousItemOrSubItem();
                yield true;
            }
            case "blackout" -> {
                blackout();
                yield true;
            }
            case "clear" -> {
                clearScreen();
                yield true;
            }
            case "playpause", "play-pause" -> {
                playPauseMedia();
                yield true;
            }
            case "rewind" -> {
                onMediaRewind();
                yield true;
            }
            case "forward" -> {
                onMediaForward();
                yield true;
            }
            case "get-services" -> {
                sendServiceListToPhone();
                yield true;
            }
            default -> {
                AppLogger.log("Unknown phone remote command: " + command);
                yield false;
            }
        };
    }

    private void sendServiceListToPhone() {
        PhoneRemoteServer server = PhoneRemoteServer.getInstance();
        if (server == null) {
            return;
        }

        java.util.List<ServiceListDTO.ServiceItemDTO> items = new java.util.ArrayList<>();
        for (int i = 0; i < serviceQueue.size(); i++) {
            ServiceItem item = serviceQueue.get(i);
            items.add(new ServiceListDTO.ServiceItemDTO(
                item.getId(),
                i,
                item.getTitle(),
                item.getType()
            ));
        }

        ServiceListDTO dto = new ServiceListDTO(items, getCurrentQueueIndex());
        server.sendServiceListToClients(dto);
    }

    private void selectServiceAndSendVerses(int serviceIndex) {
        if (serviceIndex < 0 || serviceIndex >= serviceQueue.size()) {
            AppLogger.log("Invalid service index: " + serviceIndex);
            return;
        }

        setCurrentQueueIndex(serviceIndex);
        setCurrentSubItemIndex(0);
        showCurrentItem();
    }

    private void selectVerseAndProject(String contentId, int verseIndex) {
        if (contentId == null || contentId.isBlank()) {
            AppLogger.log("Invalid content ID");
            return;
        }

        // Find the service by content ID
        int serviceIndex = -1;
        for (int i = 0; i < serviceQueue.size(); i++) {
            ServiceItem item = serviceQueue.get(i);
            Projectable content = item.getContent();
            if (content instanceof Song) {
                if (((Song) content).getId().equals(contentId)) {
                    serviceIndex = i;
                    break;
                }
            } else if (content instanceof Prayer) {
                if (((Prayer) content).getId().equals(contentId)) {
                    serviceIndex = i;
                    break;
                }
            } else if (content instanceof TextSlide) {
                if (((TextSlide) content).getId().equals(contentId)) {
                    serviceIndex = i;
                    break;
                }
            } else if (content instanceof MediaItem) {
                if (((MediaItem) content).getId().equals(contentId)) {
                    serviceIndex = i;
                    break;
                }
            } else if (content instanceof PptItem) {
                if (((PptItem) content).getId().equals(contentId)) {
                    serviceIndex = i;
                    break;
                }
            }
        }

        if (serviceIndex < 0) {
            AppLogger.log("Content not found with ID: " + contentId);
            return;
        }

        setCurrentQueueIndex(serviceIndex);
        
        ServiceItem currentItem = serviceQueue.get(getCurrentQueueIndex());
        Projectable projectable = currentItem.getContent();
        
        if (projectable == null) {
            return;
        }

        ProjectionController proj = projectionControllerForStageControls();
        if (proj == null) {
            return;
        }

        int maxVerses = proj.getCurrentProjectedItemSubItemCount();
        if (verseIndex >= 0 && verseIndex < maxVerses) {
            setCurrentSubItemIndex(verseIndex);
            showCurrentItem();
        } else {
            AppLogger.log("Invalid verse index: " + verseIndex + " (max: " + maxVerses + ")");
        }
    }

    private void sendVerseListToPhone() {
        PhoneRemoteServer server = PhoneRemoteServer.getInstance();
        if (server == null || getCurrentQueueIndex() < 0 || getCurrentQueueIndex() >= serviceQueue.size()) {
            return;
        }

        ServiceItem currentItem = serviceQueue.get(getCurrentQueueIndex());
        Projectable projectable = currentItem.getContent();
        
        if (projectable == null) {
            return;
        }

        ProjectionController proj = projectionControllerForStageControls();
        if (proj == null) {
            return;
        }

        String contentId = getContentId(projectable);
        if (contentId == null) {
            AppLogger.log("Could not get content ID for projectable");
            return;
        }

        java.util.List<String> projectedPages = proj.getCurrentProjectedItemPages();
        boolean showTitleFirstSlide = proj.isSongTitleFirstSlideEnabled(projectable);
        java.util.List<String> pages = projectedPages != null ? projectedPages : java.util.Collections.emptyList();

        if (!showTitleFirstSlide && pages.isEmpty()) {
            AppLogger.log("No projected pages available for phone verse list.");
            return;
        }

        java.util.List<VerseListDTO.VerseItemDTO> verseItems = new java.util.ArrayList<>();

        if (showTitleFirstSlide) {
            verseItems.add(new VerseListDTO.VerseItemDTO(
                    0,
                    "Title",
                    projectable.getTitle(),
                    projectable.getTitle()
            ));
        }

        for (int i = 0; i < pages.size(); i++) {
            int verseIndex = showTitleFirstSlide ? i + 1 : i;
            String label = projectable.getSubItemLabel(i);
            String content = pages.get(i);
            String preview = content.length() > 100 ? content.substring(0, 100) + "..." : content;
            verseItems.add(new VerseListDTO.VerseItemDTO(verseIndex, label, preview, content));
        }

        VerseListDTO dto = new VerseListDTO(
            currentItem.getTitle(),
            contentId,
            verseItems,
            getCurrentSubItemIndex()
        );
        server.sendVerseListToClients(dto);
    }

    // Public methods for reconnection state recovery
    public ServiceListDTO getCurrentServiceList() {
        java.util.List<ServiceListDTO.ServiceItemDTO> items = new java.util.ArrayList<>();
        for (int i = 0; i < serviceQueue.size(); i++) {
            ServiceItem item = serviceQueue.get(i);
            items.add(new ServiceListDTO.ServiceItemDTO(
                item.getId(),
                i,
                item.getTitle(),
                item.getType()
            ));
        }
        return new ServiceListDTO(items, getCurrentQueueIndex());
    }

    public VerseListDTO getCurrentVerseList() {
        PhoneRemoteServer server = PhoneRemoteServer.getInstance();
        if (server == null) {
            return null;
        }

        int queueIdx = getCurrentQueueIndex();
        if (queueIdx < 0 || queueIdx >= serviceQueue.size()) {
            AppLogger.log("Cannot get verse list - no current service selected");
            return null;
        }

        ServiceItem currentItem = serviceQueue.get(queueIdx);
        Projectable projectable = currentItem.getContent();
        if (projectable == null) {
            return null;
        }

        ProjectionController proj = projectionControllerForStageControls();
        if (proj == null) {
            return null;
        }

        String contentId = getContentId(projectable);
        if (contentId == null) {
            AppLogger.log("Could not get content ID for projectable");
            return null;
        }

        java.util.List<String> projectedPages = proj.getCurrentProjectedItemPages();
        boolean showTitleFirstSlide = proj.isSongTitleFirstSlideEnabled(projectable);
        java.util.List<String> pages = projectedPages != null ? projectedPages : java.util.Collections.emptyList();

        if (!showTitleFirstSlide && pages.isEmpty()) {
            AppLogger.log("No projected pages available for current item");
            return null;
        }

        java.util.List<VerseListDTO.VerseItemDTO> verseItems = new java.util.ArrayList<>();

        if (showTitleFirstSlide) {
            verseItems.add(new VerseListDTO.VerseItemDTO(
                    0,
                    "Title",
                    projectable.getTitle(),
                    projectable.getTitle()
            ));
        }

        for (int i = 0; i < pages.size(); i++) {
            int verseIndex = showTitleFirstSlide ? i + 1 : i;
            String label = projectable.getSubItemLabel(i);
            String content = pages.get(i);
            String preview = content.length() > 100 ? content.substring(0, 100) + "..." : content;
            verseItems.add(new VerseListDTO.VerseItemDTO(verseIndex, label, preview, content));
        }

        return new VerseListDTO(
            currentItem.getTitle(),
            contentId,
            verseItems,
            getCurrentSubItemIndex()
        );
    }


    private String getContentId(Projectable projectable) {
        if (projectable instanceof Song) {
            return ((Song) projectable).getId();
        } else if (projectable instanceof Prayer) {
            return ((Prayer) projectable).getId();
        } else if (projectable instanceof TextSlide) {
            return ((TextSlide) projectable).getId();
        } else if (projectable instanceof MediaItem) {
            return ((MediaItem) projectable).getId();
        } else if (projectable instanceof PptItem) {
            return ((PptItem) projectable).getId();
        }
        return null;
    }

    private void seekMedia(double seconds) { // Renamed from seekVideo
        // Control local preview media player
        if (liveItemMediaPlayer != null && liveItemMediaPlayer.getStatus() != MediaPlayer.Status.STOPPED) {
            Duration currentTime = liveItemMediaPlayer.getCurrentTime();
            Duration newTime = currentTime.add(Duration.seconds(seconds));
            liveItemMediaPlayer.seek(newTime);
        }

        // Control projection media player
        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.seekMedia(seconds); // Changed to seekMedia
        }
        PraiseViewApp.broadcastStageMediaSeek(seconds);
    }


    @FXML
    private void nextItemOrSubItem() {
        if (getCurrentQueueIndex() < 0 || getCurrentQueueIndex() >= serviceQueue.size()) {
            return; // No item selected or queue is empty
        }

        ServiceItem currentItem = serviceQueue.get(getCurrentQueueIndex());
        Projectable currentProjectable = currentItem.getContent();

        ProjectionController proj = projectionControllerForStageControls();
        int totalSubItems = proj == null
                ? getProjectedSubItemCount(currentProjectable)
                : proj.getCurrentProjectedItemSubItemCount();

        if (getCurrentSubItemIndex() < totalSubItems - 1) {
            setCurrentSubItemIndex(getCurrentSubItemIndex() + 1); // Move to next sub-item (verse/page)
            showCurrentItem();
        } else {
            // Last sub-item of current Projectable, move to next ServiceItem
            if (getCurrentQueueIndex() < serviceQueue.size() - 1) {
                setCurrentQueueIndex(getCurrentQueueIndex() + 1);
                setCurrentSubItemIndex(0); // Reset sub-item position for new item
                showCurrentItem();
            }
        }
    }

    @FXML
    private void previousItemOrSubItem() {
        if (getCurrentQueueIndex() < 0 || getCurrentQueueIndex() >= serviceQueue.size()) {
            return; // No item selected or queue is empty
        }

        ServiceItem currentItem = serviceQueue.get(getCurrentQueueIndex());
        Projectable currentProjectable = currentItem.getContent();

        ProjectionController proj = projectionControllerForStageControls();

        if (getCurrentSubItemIndex() > 0) {
            setCurrentSubItemIndex(getCurrentSubItemIndex() - 1); // Move to previous sub-item (verse/page)
            showCurrentItem();
        } else {
            // First sub-item of current Projectable, move to previous ServiceItem
            if (getCurrentQueueIndex() > 0) {
                setCurrentQueueIndex(getCurrentQueueIndex() - 1);
                // For previous item, go to its last sub-item
                ServiceItem prevItem = serviceQueue.get(getCurrentQueueIndex());
                Projectable prevProjectable = prevItem.getContent();

                // This call is now redundant as ProjectionController will handle pagination for all text types
                // if (prevProjectable instanceof Announcement) {
                //     ((Announcement) prevProjectable).rePaginate(proj.currentFontSize, proj.getLyricsFlow().getWidth(), proj.getLyricsFlow().getHeight());
                // }

                // getCurrentSubItemIndex() will be set to the last sub-item of the previous item
                // Ensure pagination is up-to-date in ProjectionController before getting count
                if (proj != null) {
                    proj.showItem(prevProjectable, 0); // Temporarily show item to ensure pagination is done
                    setCurrentSubItemIndex(proj.getCurrentProjectedItemSubItemCount() - 1);
                } else {
                    setCurrentSubItemIndex(Math.max(0, getProjectedSubItemCount(prevProjectable) - 1));
                }

                showCurrentItem(); // Now display the previous item at its last sub-item
            }
        }
    }

    private int getProjectedSubItemCount(Projectable item) {
        if (item == null) return 0;
        ProjectionOutputConfig selected = selectedProjectionOutput();
        Theme theme = selected == null ? currentActiveTheme : availableThemes.stream()
                .filter(candidate -> Objects.equals(candidate.getId(), selected.getThemeId()))
                .findFirst().orElse(currentActiveTheme);
        double fontSize = theme == null ? PREVIEW_FONT_SIZE : theme.getFontSize();
        int count = item.getSubItemCount(fontSize, 1600, 900);
        if (item instanceof Song && theme != null && theme.isShowTitleAsFirstSlide()) count++;
        return Math.max(1, count);
    }

    private void blackout() {
        stageBlackoutActive = true;
        stageClearActive = false;
        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.blackout();
        }
        PraiseViewApp.broadcastStageBlackout();
        publishBrowserProjectionStates();

        // Mirror blackout in live preview pane
        if (livePreviewPane != null) {
            livePreviewPane.setStyle("-fx-background-color: black;");

            // Hide live preview background image
            if (liveThemeBackgroundImageView != null) {
                liveThemeBackgroundImageView.setVisible(false);
                liveThemeBackgroundImageView.setManaged(false);
                liveThemeBackgroundImageView.setImage(null);
            }

            if (liveThemeBackgroundMediaView != null) {
                liveThemeBackgroundMediaView.setVisible(false);
                liveThemeBackgroundMediaView.setManaged(false);
            }
        }

        livePreviewThemeHiddenByBlackout = true; // Mark preview theme as hidden by blackout
        updateCenterPreview(); // or whatever method refreshes the preview
        AppLogger.log("MainController: Blackout mirrored to preview pane.");
    }

    private void clearScreen() {
        stageBlackoutActive = false;
        stageClearActive = true;
        ProjectionController proj = projectionControllerForStageControls();
        if (proj != null) {
            proj.clear(); // This will now call showLogo() internally
        }
        PraiseViewApp.broadcastStageClear();
        publishBrowserProjectionStates();
        updateCenterPreview(); // Mirror the clear state in the stage view
        //showLivePreviewLogo(); // Show logo in live preview as well
    }

    private void moveServiceItemUp() {
        int selectedIdx = servicePlannerList.getSelectionModel().getSelectedIndex();
        if (selectedIdx > 0) {
            // Swap items
            ServiceItem item = serviceQueue.remove(selectedIdx);
            serviceQueue.add(selectedIdx - 1, item);
            
            // Maintain selection on the moved item
            servicePlannerList.getSelectionModel().select(selectedIdx - 1);
            servicePlannerList.scrollTo(selectedIdx - 1);
            
            AppLogger.log("Service item moved up from " + selectedIdx + " to " + (selectedIdx - 1));
        }
    }

    private void moveServiceItemDown() {
        int selectedIdx = servicePlannerList.getSelectionModel().getSelectedIndex();
        if (selectedIdx >= 0 && selectedIdx < serviceQueue.size() - 1) {
            // Swap items
            ServiceItem item = serviceQueue.remove(selectedIdx);
            serviceQueue.add(selectedIdx + 1, item);
            
            // Maintain selection on the moved item
            servicePlannerList.getSelectionModel().select(selectedIdx + 1);
            servicePlannerList.scrollTo(selectedIdx + 1);
            
            AppLogger.log("Service item moved down from " + selectedIdx + " to " + (selectedIdx + 1));
        }
    }

    private void showLivePreviewLogo() {
        hideAllLiveMediaViews(); // Hide all other preview elements
        if (liveLogoImageView != null) {
            // Load default logo if not already set
            if (liveLogoImageView.getImage() == null) {
                try {
                    // Assuming a default logo image exists in resources
                    Image defaultLogo = new Image(getClass().getResourceAsStream("/com/praiseview/images/default_logo.png"));
                    liveLogoImageView.setImage(defaultLogo);
                    liveLogoImageView.setPreserveRatio(true);
                    liveLogoImageView.setFitWidth(200); // Set a reasonable size for the logo
                    liveLogoImageView.setFitHeight(200);
                    AppLogger.log("MainController: Loaded default logo image for live preview.");
                } catch (Exception e) {
                    AppLogger.log("MainController: Error loading default logo for live preview: " + e.getMessage());
                }
            }
            liveLogoImageView.setVisible(true);
            liveLogoImageView.setManaged(true);
            AppLogger.log("MainController: Displaying logo in live preview.");
        }
        stageViewTitle.setText(""); // Clear title when showing logo
        stageViewTitle.setVisible(false); // Hide title when showing logo

    }

    // Menu Actions
    @FXML private void newService() {
        Alert confirmAlert = new Alert(Alert.AlertType.CONFIRMATION);
        confirmAlert.setTitle("New Service");
        confirmAlert.setHeaderText("Create New Service?");
        confirmAlert.setContentText("This will clear all items from the current service. Continue?");

        if (confirmAlert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
            serviceQueue.clear();
            servicePlannerList.getItems().clear();
            setCurrentQueueIndex(-1);
            setCurrentSubItemIndex(0);
            currentServiceFile = null; // Reset the loaded file reference
            currentCloudServiceId = null;
            currentCloudServiceName = null;
            currentCloudServiceRevision = 0;
            activeServiceGeneration++;
            clearScreen(); // Clear main preview as well
            updateWindowTitle(); // Update window title back to default
            AppLogger.log("New service created");
        }
    }

    @FXML private void saveService() {
        if (serviceQueue.isEmpty()) {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Cannot save empty service. Add items first.");
            alert.show();
            return;
        }

        // If we already have a file loaded, save directly to it
        if (currentServiceFile != null) {
            jsonService.saveService(new java.util.ArrayList<>(serviceQueue), currentServiceFile);
            AppLogger.log("Service saved: " + currentServiceFile.getName());
            updateWindowTitle();
            return;
        }

        // Otherwise, show Save As dialog
        FileChooser fc = new FileChooser();
        fc.setTitle("Save Service");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Service Files", "*.service"));
        fc.setInitialFileName("service_" + System.currentTimeMillis() + ".service");

        File file = fc.showSaveDialog(scene.getWindow());
        if (file != null) {
            currentServiceFile = file;
            jsonService.saveService(new java.util.ArrayList<>(serviceQueue), file);
            AppLogger.log("Service saved: " + file.getName());
            updateWindowTitle();
        }
    }

    @FXML private void saveServiceAs() {
        if (serviceQueue.isEmpty()) {
            Alert alert = new Alert(Alert.AlertType.WARNING, "Cannot save empty service. Add items first.");
            alert.show();
            return;
        }

        // Always show Save As dialog
        FileChooser fc = new FileChooser();
        fc.setTitle("Save Service As");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Service Files", "*.service"));
        
        // Pre-populate with current file name if one exists
        if (currentServiceFile != null) {
            fc.setInitialFileName(currentServiceFile.getName());
            fc.setInitialDirectory(currentServiceFile.getParentFile());
        } else {
            fc.setInitialFileName("service_" + System.currentTimeMillis() + ".service");
        }

        File file = fc.showSaveDialog(scene.getWindow());
        if (file != null) {
            currentServiceFile = file; // Update to new file
            jsonService.saveService(new java.util.ArrayList<>(serviceQueue), file);
            AppLogger.log("Service saved as: " + file.getName());
            updateWindowTitle();
        }
    }

    @FXML private void importService() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Load Service");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Service Files", "*.service"));

        File file = fc.showOpenDialog(scene.getWindow());
        if (file != null) {
            java.util.List<ServiceItem> loadedService = jsonService.loadService(file);
            if (loadedService != null && !loadedService.isEmpty()) {
                serviceQueue.clear();
                serviceQueue.addAll(loadedService);
                currentServiceFile = file; // Track the loaded file for future saves
                currentCloudServiceId = null;
                currentCloudServiceName = null;
                currentCloudServiceRevision = 0;
                activeServiceGeneration++;
                servicePlannerList.refresh();
                setCurrentQueueIndex(-1);
                setCurrentSubItemIndex(0);
                clearScreen(); // Clear main preview after loading new service
                updateWindowTitle(); // Update window title with loaded file name
                sendServiceListToPhone();
                AppLogger.log("Service loaded: " + file.getName());
            } else {
                Alert alert = new Alert(Alert.AlertType.ERROR, "Failed to load service file.");
                alert.show();
            }
        }
    }

    @FXML
    private void saveServiceToCloud() {
        if (cloudServiceSaveInProgress) return;
        if (serviceQueue.isEmpty()) {
            showProjectionMessage(Alert.AlertType.WARNING, "Cannot save an empty service. Add items first.");
            return;
        }
        if (!licenseService.status().permitsLicensedFeatures()) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Activate a parish license before saving services to the cloud.");
            return;
        }

        boolean creatingCloudService = currentCloudServiceId == null;
        String serviceId = creatingCloudService ? UUID.randomUUID().toString() : currentCloudServiceId;
        long expectedRevision = creatingCloudService ? 0 : currentCloudServiceRevision;
        String serviceName = currentCloudServiceName;
        if (creatingCloudService) {
            String suggestedName = currentServiceFile == null ? "Worship Service" : currentServiceFile.getName();
            if (suggestedName.toLowerCase(Locale.ROOT).endsWith(".service")) {
                suggestedName = suggestedName.substring(0, suggestedName.length() - ".service".length());
            }
            TextInputDialog dialog = new TextInputDialog(suggestedName);
            dialog.setTitle("Save to Parish Cloud");
            dialog.setHeaderText("Name this shared service");
            dialog.setContentText("Service name:");
            serviceName = dialog.showAndWait().map(String::trim).orElse("");
            if (serviceName.isBlank()) return;
        }

        final String saveName = serviceName;
        final long generation = activeServiceGeneration;
        final List<ServiceItem> serviceSnapshot = new ArrayList<>(serviceQueue);
        cloudServiceSaveInProgress = true;
        Stage progress = showCloudProgress("Saving to Parish Cloud", "Saving the service and backing up its images…");
        CompletableFuture.runAsync(() -> {
            try {
                CloudServiceClient.CloudServiceSummary saved = cloudServiceClient.save(
                        serviceId, expectedRevision, saveName, serviceSnapshot);
                Platform.runLater(() -> {
                    cloudServiceSaveInProgress = false;
                    progress.close();
                    if (generation == activeServiceGeneration) {
                        currentCloudServiceId = saved.id();
                        currentCloudServiceName = saved.name();
                        currentCloudServiceRevision = saved.revision();
                        updateWindowTitle();
                    }
                    showProjectionMessage(Alert.AlertType.INFORMATION,
                            "Saved “" + saved.name() + "” to the parish cloud. It is available to licensed computers until "
                                    + saved.expiresAt() + ".");
                });
            } catch (Exception e) {
                AppLogger.log("Cloud service save failed: " + e.getMessage());
                Platform.runLater(() -> {
                    cloudServiceSaveInProgress = false;
                    progress.close();
                    showProjectionMessage(Alert.AlertType.ERROR,
                            e.getMessage() == null ? "Could not save the service to the parish cloud." : e.getMessage());
                });
            }
        });
    }

    @FXML
    private void loadServiceFromCloud() {
        if (!licenseService.status().permitsLicensedFeatures()) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Activate a parish license to open services from the cloud.");
            return;
        }
        Stage progress = showCloudProgress("Opening Parish Cloud Service", "Fetching the parish service list…");
        CompletableFuture.supplyAsync(() -> {
            try { return cloudServiceClient.list(); }
            catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
        }).whenComplete((services, error) -> Platform.runLater(() -> {
            progress.close();
            if (error != null) {
                Throwable cause = error.getCause() == null ? error : error.getCause();
                showProjectionMessage(Alert.AlertType.ERROR,
                        cause.getMessage() == null ? "Could not get the parish cloud service list." : cause.getMessage());
                return;
            }
            if (services == null || services.isEmpty()) {
                showProjectionMessage(Alert.AlertType.INFORMATION, "There are no unexpired services in the parish cloud.");
                return;
            }
            ChoiceDialog<CloudServiceClient.CloudServiceSummary> dialog =
                    new ChoiceDialog<>(services.get(0), services);
            dialog.setTitle("Open Parish Cloud Service");
            dialog.setHeaderText("Choose a service to load");
            dialog.setContentText("Parish services:");
            dialog.showAndWait().ifPresent(this::openCloudService);
        }));
    }

    private void openCloudService(CloudServiceClient.CloudServiceSummary selected) {
        Stage progress = showCloudProgress("Opening Parish Cloud Service", "Downloading the service and its images…");
        CompletableFuture.supplyAsync(() -> {
            try { return cloudServiceClient.load(selected.id()); }
            catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
        }).whenComplete((loaded, error) -> Platform.runLater(() -> {
            progress.close();
            if (error != null) {
                Throwable cause = error.getCause() == null ? error : error.getCause();
                showProjectionMessage(Alert.AlertType.ERROR,
                        cause.getMessage() == null ? "Could not download the cloud service." : cause.getMessage());
                return;
            }
            if (loaded.items().isEmpty()) {
                showProjectionMessage(Alert.AlertType.WARNING, "The selected cloud service is empty.");
                return;
            }
            serviceQueue.setAll(loaded.items());
            currentServiceFile = null;
            currentCloudServiceId = loaded.summary().id();
            currentCloudServiceName = loaded.summary().name();
            currentCloudServiceRevision = loaded.summary().revision();
            activeServiceGeneration++;
            servicePlannerList.refresh();
            setCurrentQueueIndex(-1);
            setCurrentSubItemIndex(0);
            clearScreen();
            updateWindowTitle();
            sendServiceListToPhone();
            long missingMedia = loaded.items().stream().map(ServiceItem::getContent)
                    .filter(content -> {
                        if (content instanceof MediaItem media && media.getMediaType() != MediaItem.MediaType.IMAGE) {
                            return media.getFilePath() == null || !new File(media.getFilePath()).isFile();
                        }
                        if (content instanceof PptItem ppt) {
                            return ppt.getOriginalFilePath() == null || !new File(ppt.getOriginalFilePath()).isFile();
                        }
                        return false;
                    }).count();
            String message = "Opened “" + loaded.summary().name() + "” from the parish cloud.";
            if (missingMedia > 0) {
                message += "\n\n" + missingMedia + " video, audio, or PowerPoint file(s) are not available on this computer. Those media files are not included in cloud services.";
            }
            showProjectionMessage(Alert.AlertType.INFORMATION, message);
        }));
    }

    private Stage showCloudProgress(String title, String message) {
        Stage progress = new Stage(StageStyle.UTILITY);
        if (scene != null && scene.getWindow() != null) {
            progress.initOwner(scene.getWindow());
            progress.initModality(Modality.WINDOW_MODAL);
        }
        progress.setTitle(title);
        progress.setResizable(false);
        ProgressIndicator indicator = new ProgressIndicator();
        indicator.setProgress(ProgressIndicator.INDETERMINATE_PROGRESS);
        indicator.setPrefSize(46, 46);
        Label status = new Label(message);
        status.setWrapText(true);
        status.setMaxWidth(330);
        VBox content = new VBox(14, indicator, status);
        content.setAlignment(javafx.geometry.Pos.CENTER);
        content.setPadding(new Insets(24));
        progress.setScene(new Scene(content));
        progress.setOnCloseRequest(event -> event.consume());
        progress.show();
        return progress;
    }

    @FXML private void exportSongs() {
        // 1. Get all unique languages
        Set<String> uniqueLanguages = allSongs.stream()
                .map(Song::getLanguage)
                .filter(lang -> lang != null && !lang.trim().isEmpty())
                .collect(Collectors.toCollection(HashSet::new));

        // 2. Create a custom dialog for language selection
        Dialog<List<String>> dialog = new Dialog<>();
        dialog.setTitle("Export Songs by Language");
        dialog.setHeaderText("Select languages to export:");

        ButtonType exportButtonType = new ButtonType("Export", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(exportButtonType, ButtonType.CANCEL);

        VBox content = new VBox(10);
        content.setPadding(new Insets(10));

        CheckBox exportAllCheckbox = new CheckBox("Export All Languages");
        exportAllCheckbox.setSelected(true); // Default to exporting all

        List<CheckBox> languageCheckBoxes = new ArrayList<>();
        if (uniqueLanguages.isEmpty()) {
            content.getChildren().add(new Label("No languages found in your song library. Exporting all songs."));
            exportAllCheckbox.setDisable(true);
        } else {
            for (String lang : uniqueLanguages) {
                CheckBox cb = new CheckBox(lang);
                cb.setSelected(true); // Default to selecting all found languages
                cb.disableProperty().bind(exportAllCheckbox.selectedProperty()); // Disable if "Export All" is selected
                languageCheckBoxes.add(cb);
                content.getChildren().add(cb);
            }
        }

        content.getChildren().addFirst(exportAllCheckbox); // Add "Export All" at the top

        dialog.getDialogPane().setContent(content);

        // Convert the result to a list of selected languages
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == exportButtonType) {
                if (exportAllCheckbox.isSelected() || uniqueLanguages.isEmpty()) {
                    return new ArrayList<>(uniqueLanguages); // Return all unique languages to signify "export all"
                } else {
                    return languageCheckBoxes.stream()
                            .filter(CheckBox::isSelected)
                            .map(CheckBox::getText)
                            .collect(Collectors.toList());
                }
            }
            return null;
        });

        Optional<List<String>> result = dialog.showAndWait();

        result.ifPresent(selectedLanguages -> {
            FileChooser fileChooser = new FileChooser();
            fileChooser.setTitle("Save Songs Export");
            fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
            fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All Files", "*.*"));
            fileChooser.setInitialFileName("songs_export.json");

            File file = fileChooser.showSaveDialog(null);
            if (file != null) {
                List<Song> songsToExport;
                if (new HashSet<>(selectedLanguages).containsAll(uniqueLanguages) && selectedLanguages.size() == uniqueLanguages.size()) {
                    // If all languages were selected (or no languages existed), export all songs
                    songsToExport = new ArrayList<>(allSongs);
                    AppLogger.log("Exporting all songs to: " + file.getAbsolutePath());
                } else {
                    // Filter songs by selected languages
                    songsToExport = allSongs.stream()
                            .filter(song -> selectedLanguages.contains(song.getLanguage()))
                            .collect(Collectors.toList());
                    AppLogger.log("Exporting songs for languages " + selectedLanguages + " to: " + file.getAbsolutePath());
                }
                jsonService.exportSongs(songsToExport, file);
            }
        });
    }

    @FXML private void importSongs() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Import Songs");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All Files", "*.*"));

        File file = fileChooser.showOpenDialog(null);
        if (file != null) {
            List<Song> importedSongs = jsonService.importSongs(file);
            if (importedSongs != null && !importedSongs.isEmpty()) {
                // Check for duplicates before adding
                int initialSize = allSongs.size();
                for (Song newSong : importedSongs) {
                    if (allSongs.stream().noneMatch(existingSong -> existingSong.getId().equals(newSong.getId()))) {
                        allSongs.add(newSong);
                        dbService.saveSong(newSong); // Save imported song to DB
                    } else {
                        AppLogger.log("Skipping duplicate song on import: " + newSong.getTitle());
                    }
                }
                if (allSongs.size() > initialSize) {
                    songLibraryList.refresh();
                    AppLogger.log((allSongs.size() - initialSize) + " new songs imported from: " + file.getAbsolutePath());
                } else {
                    AppLogger.log("No new songs imported (all were duplicates or file was empty): " + file.getAbsolutePath());
                }
            }
        }
    }

    @FXML private void exportPrayers() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Prayers");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All Files", "*.*"));
        fileChooser.setInitialFileName("prayers_export.json");

        File file = fileChooser.showSaveDialog(null);
        if (file != null) {
            jsonService.exportPrayers(new ArrayList<>(allPrayers), file);
            AppLogger.log("Prayers exported to: " + file.getAbsolutePath());
        }
    }

    @FXML private void importPrayers() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Import Prayers");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All Files", "*.*"));

        File file = fileChooser.showOpenDialog(null);
        if (file != null) {
            List<Prayer> importedPrayers = jsonService.importPrayers(file);
            if (importedPrayers != null && !importedPrayers.isEmpty()) {
                // Check for duplicates before adding
                int initialSize = allPrayers.size();
                for (Prayer newPrayer : importedPrayers) {
                    if (allPrayers.stream().noneMatch(existingPrayer -> existingPrayer.getId().equals(newPrayer.getId()))) {
                        allPrayers.add(newPrayer);
                        dbService.savePrayer(newPrayer); // Save imported prayer to DB
                    } else {
                        AppLogger.log("Skipping duplicate prayer on import: " + newPrayer.getTitle());
                    }
                }
                if (allPrayers.size() > initialSize) {
                    prayerList.refresh();
                    AppLogger.log((allPrayers.size() - initialSize) + " new prayers imported from: " + file.getAbsolutePath());
                } else {
                    AppLogger.log("No new prayers imported (all were duplicates or file was empty): " + file.getAbsolutePath());
                }
            } else {
                AppLogger.log("No prayers imported or file was empty: " + file.getAbsolutePath());
            }
        }
    }

    @FXML private void exportTexts() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Texts");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        fileChooser.setInitialFileName("texts_export.json");

        File file = fileChooser.showSaveDialog(null);
        if (file != null) {
            jsonService.exportTexts(new ArrayList<>(allTexts), file);
            AppLogger.log("Texts exported to: " + file.getAbsolutePath());
        }
    }

    @FXML private void importTexts() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Import Texts");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));

        File file = fileChooser.showOpenDialog(null);
        if (file != null) {
            List<TextSlide> importedTexts = jsonService.importTexts(file);
            if (importedTexts != null && !importedTexts.isEmpty()) {
                // Check for duplicates before adding
                int initialSize = allTexts.size();
                for (TextSlide newText : importedTexts) {
                    if (allTexts.stream().noneMatch(existingText -> existingText.getId().equals(newText.getId()))) {
                        allTexts.add(newText);
                        dbService.saveText(newText); // Save imported text to DB
                    } else {
                        AppLogger.log("Skipping duplicate text on import: " + newText.getTitle());
                    }
                }
                if (allTexts.size() > initialSize) {
                    textLibraryList.refresh();
                    AppLogger.log((allTexts.size() - initialSize) + " new texts imported from: " + file.getAbsolutePath());
                } else {
                    AppLogger.log("No new texts imported (all were duplicates or file was empty): " + file.getAbsolutePath());
                }
            } else {
                AppLogger.log("No texts imported or file was empty: " + file.getAbsolutePath());
            }
        }
    }

    @FXML private void exitApp() {
        AppLogger.log("Application exited");
        PhoneRemoteServer.stopServer();
        PowerAwakeService.releaseAwakeMode();
        // Clean up all temporary PPT image directories on exit
        for (ServiceItem item : serviceQueue) {
            if (item.getContent() instanceof PptItem) {
                ((PptItem) item.getContent()).dispose();
            }
        }
        for (PptItem item : pptLibrary) {
            item.dispose();
        }
        System.exit(0);
    }

    private void loadThemes() {
        // Use the initialized THEMES_FILE_PATH
        File themesFile = THEMES_FILE_PATH.toFile();
        List<Theme> loadedThemes = null;

        if (themesFile.exists()) {
            loadedThemes = jsonService.importThemes(themesFile);
            if (loadedThemes != null && !loadedThemes.isEmpty()) {
                availableThemes.setAll(loadedThemes);
                AppLogger.log("Themes loaded from " + THEMES_FILE_PATH.toAbsolutePath());
                try {
                    String rawThemes = Files.readString(THEMES_FILE_PATH);
                    long storedIds = java.util.regex.Pattern.compile("\\\"id\\\"\\s*:").matcher(rawThemes).results().count();
                    if (storedIds < availableThemes.size()) {
                        saveThemes(); // One-time migration: assign and persist stable IDs for older theme JSON.
                    }
                } catch (IOException e) {
                    AppLogger.log("Theme ID migration check failed: " + e.getMessage());
                }
            } else {
                AppLogger.log("No themes found in " + THEMES_FILE_PATH.toAbsolutePath() + ". Will create default.");
            }
        } else {
            AppLogger.log(THEMES_FILE_PATH.toAbsolutePath() + " not found. Will create default.");
        }

        // If no themes were loaded or found, create a default one
        if (availableThemes.isEmpty()) {
            Theme defaultTheme = new Theme();
            availableThemes.add(defaultTheme);
            saveThemes();
            AppLogger.log("Default theme created and saved.");
        }

        // Ensure currentActiveTheme is set
        currentActiveTheme = availableThemes.getFirst();
        applyTheme(currentActiveTheme);   // This should still be here
    }

    public void saveThemes() { // Made public so ThemeEditorController can call it
        // Use the initialized THEMES_FILE_PATH
        File themesFile = THEMES_FILE_PATH.toFile();
        jsonService.exportThemes(new ArrayList<>(availableThemes), themesFile);
        AppLogger.log("Themes saved to " + THEMES_FILE_PATH.toAbsolutePath());
    }

    /**
     * Applies the given theme to both the preview and projection screens.
     * This method will need to be expanded as more theme properties are supported.
     * @param theme The theme to apply.
     */
    public void applyTheme(Theme theme) { // Made public so ThemeEditorController can call it
        if (theme == null) {
            AppLogger.log("Attempted to apply a null theme.");
            return;
        }
        this.currentActiveTheme = theme;
        AppLogger.log("Applying theme: " + theme.getName());

        // Update showTitleCheckBox state
        if (showTitleCheckBox != null) {
            showTitleCheckBox.setSelected(theme.isShowTitle());
        }

        // Projection outputs retain their own saved theme assignment.
        PraiseViewApp.broadcastStageTheme(theme);
        publishBrowserProjectionStates();

        updateCenterPreview();
    }

    /**
     * Helper method to apply theme background to the live preview pane.
     * Separated to be reusable for showLivePreviewLogo.
     */
    private void applyThemeBackgroundToLivePreview(Theme theme) {
        // Stop and hide any existing theme background media
        if (liveThemeBackgroundMediaPlayer != null) {
            liveThemeBackgroundMediaPlayer.stop();
            liveThemeBackgroundMediaPlayer.dispose();
            liveThemeBackgroundMediaPlayer = null;
        }
        liveThemeBackgroundImageView.setVisible(false);
        liveThemeBackgroundImageView.setManaged(false);
        liveThemeBackgroundImageView.setImage(null);
        liveThemeBackgroundMediaView.setVisible(false);
        liveThemeBackgroundMediaView.setManaged(false);
        liveThemeBackgroundMediaView.setMediaPlayer(null);

        // Apply new background based on theme
        if (theme.getBackgroundImagePath() != null && !theme.getBackgroundImagePath().isEmpty()) {
            File imageFile = new File(theme.getBackgroundImagePath());
            if (imageFile.exists()) {
                try {
                    Image image = new Image(imageFile.toURI().toString(), true);

                    liveThemeBackgroundImageView.setImage(image);

                    // Unbind before any set to avoid "bound value cannot be set" error
                    liveThemeBackgroundImageView.fitWidthProperty().unbind();
                    liveThemeBackgroundImageView.fitHeightProperty().unbind();

                    // Bind to pane (this is the correct way)
                    liveThemeBackgroundImageView.fitWidthProperty().bind(livePreviewPane.widthProperty());
                    liveThemeBackgroundImageView.fitHeightProperty().bind(livePreviewPane.heightProperty());

                    liveThemeBackgroundImageView.setPreserveRatio(true);
                    liveThemeBackgroundImageView.setSmooth(true);
                    liveThemeBackgroundImageView.setVisible(true);
                    liveThemeBackgroundImageView.setManaged(true);

                    livePreviewPane.setStyle("");
                    AppLogger.log("MainController: Successfully applied background image: " + theme.getBackgroundImagePath());
                } catch (Exception e) {
                    AppLogger.log("MainController: Error applying live preview background image: " + e.getMessage());
                    livePreviewPane.setStyle("-fx-background-color: " + theme.getBackgroundColor() + ";"); // Fallback to color
                }
            } else {
                AppLogger.log("MainController: Live preview background image file not found: " + theme.getBackgroundImagePath());
                livePreviewPane.setStyle("-fx-background-color: " + theme.getBackgroundColor() + ";"); // Fallback to color
            }
        } else if (theme.getBackgroundVideoPath() != null && !theme.getBackgroundVideoPath().isEmpty()) {
            File videoFile = new File(theme.getBackgroundVideoPath());
            if (videoFile.exists()) {
                try {
                    Media media = new Media(videoFile.toURI().toString());
                    liveThemeBackgroundMediaPlayer = new MediaPlayer(media);
                    liveThemeBackgroundMediaPlayer.setCycleCount(MediaPlayer.INDEFINITE);
                    liveThemeBackgroundMediaPlayer.setVolume(0.0); // Mute background video
                    liveThemeBackgroundMediaPlayer.play();
                    liveThemeBackgroundMediaView.setMediaPlayer(liveThemeBackgroundMediaPlayer);
                    // Explicitly unbind before binding to prevent multiple bindings
                    liveThemeBackgroundMediaView.fitWidthProperty().unbind();
                    liveThemeBackgroundMediaView.fitHeightProperty().unbind();
                    liveThemeBackgroundMediaView.fitWidthProperty().bind(livePreviewPane.widthProperty());
                    liveThemeBackgroundMediaView.fitHeightProperty().bind(livePreviewPane.heightProperty());
                    liveThemeBackgroundMediaView.setPreserveRatio(true);
                    liveThemeBackgroundMediaView.setVisible(true);
                    liveThemeBackgroundMediaView.setManaged(true);
                    livePreviewPane.setStyle(""); // Clear background color if video is present
                    AppLogger.log("MainController: Applied live preview background video: " + theme.getBackgroundVideoPath());
                } catch (Exception e) {
                    AppLogger.log("MainController: Error applying live preview background video: " + e.getMessage());
                    livePreviewPane.setStyle("-fx-background-color: " + theme.getBackgroundColor() + ";"); // Fallback to color
                }
            } else {
                AppLogger.log("MainController: Live preview background video file not found: " + theme.getBackgroundVideoPath());
                livePreviewPane.setStyle("-fx-background-color: " + theme.getBackgroundColor() + ";"); // Fallback to color
            }
        } else {
            livePreviewPane.setStyle("-fx-background-color: " + theme.getBackgroundColor() + ";"); // Apply background color
        }
        debugBackgroundImage();
    }

    private String getPreviewBackgroundSignature(Theme theme) {
        return Objects.toString(theme.getBackgroundColor(), "") + "|"
                + Objects.toString(theme.getBackgroundImagePath(), "") + "|"
                + Objects.toString(theme.getBackgroundVideoPath(), "");
    }


    @FXML
    private void handleThemeSelection(MouseEvent event) {
        if (event.getClickCount() == 2) { // Double-click to apply theme
            Theme selectedTheme = themeListView.getSelectionModel().getSelectedItem();
            if (selectedTheme != null) {
                applyTheme(selectedTheme);
            }
        }
    }

    @FXML
    private void handleShowTitleToggle(ActionEvent event) {
        if (currentActiveTheme != null) {
            currentActiveTheme.setShowTitle(showTitleCheckBox.isSelected());
            if (showTitleCheckBox.isSelected()) {
                currentActiveTheme.setShowTitleAsFirstSlide(false);
            }
            applyTheme(currentActiveTheme); // Re-apply theme to propagate change
            saveThemes(); // Save the updated theme setting
            AppLogger.log("Show Title on All Slides toggled to: " + showTitleCheckBox.isSelected() + " for theme: " + currentActiveTheme.getName());
        }
    }

    @FXML
    private void handleThemeComboSelection(ActionEvent event) {
        Theme selectedTheme = themeSelectionCombo.getValue();
        if (selectedTheme != null) {
            applyTheme(selectedTheme);
            AppLogger.log("Theme applied from dropdown: " + selectedTheme.getName());
        }
    }

    @FXML
    private void minimizeThemesPane(ActionEvent event) {
        if (themesPanel != null) {
            if (themesPanel.isVisible()) {
                themesPanel.setVisible(false);
                themesPanel.setManaged(false);
                minimizeThemesButton.setText("📂 Show");
                AppLogger.log("Themes pane minimized");
            } else {
                themesPanel.setVisible(true);
                themesPanel.setManaged(true);
                minimizeThemesButton.setText("📁 Minimize");
                AppLogger.log("Themes pane restored");
            }
        }
    }


    @FXML
    private void openThemeEditor() {
        openThemeEditor(null);
    }

    private void openThemeEditor(Theme themeToEdit) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/praiseview/view/theme-editor-wizard.fxml"));
            DialogPane dialogPane = loader.load();

            ThemeEditorWizardController themeEditorController = loader.getController();
            themeEditorController.setMainController(this); // Pass reference to MainController
            if (themeToEdit != null) {
                themeEditorController.setThemeToEdit(themeToEdit);
            }

            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setDialogPane(dialogPane);
            dialog.initOwner(scene.getWindow()); // Set owner to main window
            dialog.initModality(Modality.APPLICATION_MODAL); // Block interaction with other windows
            dialog.setResizable(true);
            applyResponsiveDialogSize(dialog, 600, 500, 550, 450);

            dialog.showAndWait();

        } catch (IOException e) {
            AppLogger.log("Error opening theme editor: " + e.getMessage());
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Error");
            alert.setHeaderText("Could not open Theme Editor");
            alert.setContentText("An error occurred while loading the theme editor: " + e.getMessage());
            alert.showAndWait();
        }
    }

    @FXML
    private void addThemeFromPane() {
        openThemeEditor(null);
    }

    @FXML
    private void editThemeFromPane() {
        Theme selected = themeListView == null ? null : themeListView.getSelectionModel().getSelectedItem();
        if (selected != null && !isProtectedTheme(selected)) openThemeEditor(selected);
    }

    @FXML
    private void deleteThemeFromPane() {
        Theme selected = themeListView == null ? null : themeListView.getSelectionModel().getSelectedItem();
        if (selected == null || availableThemes.size() <= 1 || isProtectedTheme(selected)) return;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Delete Theme");
        confirm.setHeaderText("Delete ‘" + selected.getName() + "’?");
        confirm.setContentText("This removes the theme from PraiseView. At least one theme must remain.");
        confirm.showAndWait().filter(result -> result == ButtonType.OK).ifPresent(result -> {
            if (!reassignProjectionThemeReferences(selected)) return;
            int selectedIndex = availableThemes.indexOf(selected);
            availableThemes.remove(selected);
            if (currentActiveTheme == selected) {
                applyTheme(availableThemes.get(Math.min(selectedIndex, availableThemes.size() - 1)));
            }
            saveThemes();
            themeListView.getSelectionModel().select(Math.min(selectedIndex, availableThemes.size() - 1));
        });
    }

    private boolean isProtectedTheme(Theme theme) {
        return theme != null && "Default Theme".equalsIgnoreCase(theme.getName());
    }

    public boolean reassignProjectionThemeReferences(Theme themeToDelete) {
        List<ProjectionOutputConfig> affected = projectionOutputConfigs.stream()
                .filter(config -> Objects.equals(config.getThemeId(), themeToDelete.getId())).toList();
        if (affected.isEmpty()) return true;
        List<Theme> replacements = availableThemes.stream().filter(theme -> theme != themeToDelete).toList();
        if (replacements.isEmpty()) return false;
        Theme initial = replacements.stream().filter(theme -> theme == currentActiveTheme).findFirst().orElse(replacements.getFirst());
        ChoiceDialog<Theme> dialog = new ChoiceDialog<>(initial, replacements);
        dialog.setTitle("Reassign Projection Theme");
        dialog.setHeaderText("This theme is assigned to " + affected.size() + " projection(s).");
        dialog.setContentText("Choose a replacement theme before deleting it:");
        Optional<Theme> selectedReplacement = dialog.showAndWait();
        if (selectedReplacement.isEmpty()) return false;
        String replacementId = selectedReplacement.get().getId();
        affected.forEach(config -> config.setThemeId(replacementId));
        persistProjectionConfigurations();
        return true;
    }

    @FXML
    private void addProjectionOutput() {
        ProjectionOutputConfig config = new ProjectionOutputConfig();
        config.setName("Projection " + (projectionOutputConfigs.size() + 1));
        config.setBrowserPort(nextAvailableProjectionPort());
        if (currentActiveTheme != null) config.setThemeId(currentActiveTheme.getId());
        openProjectionConfigurationDialog(config, true);
    }

    @FXML
    private void editProjectionOutput() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null) return;
        if (activeProjectionConnections.contains(selected.getId())) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Disconnect this output before editing its configuration.");
            return;
        }
        openProjectionConfigurationDialog(selected, false);
    }

    @FXML
    private void deleteProjectionOutput() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null) return;
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, "Delete '" + selected.getName() + "'?", ButtonType.CANCEL, ButtonType.OK);
        confirm.setTitle("Delete Projection");
        confirm.setHeaderText("Remove this projection configuration?");
        confirm.showAndWait().filter(result -> result == ButtonType.OK).ifPresent(result -> {
            projectionOutputConfigs.remove(selected);
            PraiseViewApp.disconnectStageExtension(selected.getId());
            BrowserProjectionServer.stop(selected.getId());
            activeProjectionConnections.remove(selected.getId());
            persistProjectionConfigurations();
            updateProjectionOutputPaneStatus();
        });
    }

    @FXML
    private void connectProjectionOutput() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null) return;
        if (selected.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
            if (!requireLicensedBrowserFeature("Browser Video Projection")) return;
            try {
                int configuredPort = selected.getBrowserPort();
                BrowserProjectionServer server = BrowserProjectionServer.start(selected);
                if (selected.getBrowserPort() != configuredPort) persistProjectionConfigurations();
                VideoInputCaptureService.attach(selected, server);
                activeProjectionConnections.add(selected.getId());
                publishBrowserProjectionStates();
                projectionOutputList.refresh();
                updateProjectionOutputPaneStatus();
                projectionManagerStatusLabel.setText(browserViewerStatus(selected, server));
            } catch (Exception e) {
                AppLogger.log("Could not start browser projection '" + selected.getName() + "': " + e.getMessage());
                showProjectionMessage(Alert.AlertType.ERROR, e.getMessage() == null
                        ? "The browser viewer could not be started." : e.getMessage());
                updateProjectionOutputPaneStatus();
            }
            return;
        }
        ServiceItem queuedItem = getCurrentQueueIndex() >= 0 && getCurrentQueueIndex() < serviceQueue.size()
                ? serviceQueue.get(getCurrentQueueIndex()) : null;
        Projectable currentItem = queuedItem == null ? null : queuedItem.getContent();
        Theme outputTheme = availableThemes.stream()
                .filter(theme -> Objects.equals(theme.getId(), selected.getThemeId()))
                .findFirst().orElse(currentActiveTheme);
        String result = PraiseViewApp.connectStageExtension(selected, outputTheme, currentItem,
                getCurrentSubItemIndex(), stageBlackoutActive, stageClearActive);
        if (result.startsWith("Connected")) {
            activeProjectionConnections.add(selected.getId());
            closeProjectionPreviewMode();
            projectionOutputList.refresh();
            Platform.runLater(this::updateCenterPreview);
        } else {
            showProjectionModeChoice(result + "\n\nConnect the display when available, or use Preview Mode on this computer.");
        }
        updateProjectionOutputPaneStatus();
        projectionManagerStatusLabel.setText(result);
    }

    public void restoreConfiguredStageExtensionsOnStartup() {
        List<ProjectionOutputConfig> stageExtensions = projectionOutputConfigs.stream()
                .filter(config -> config.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION)
                .toList();
        List<String> failures = new ArrayList<>();
        int connectedCount = 0;

        for (ProjectionOutputConfig config : stageExtensions) {
            ServiceItem queuedItem = getCurrentQueueIndex() >= 0 && getCurrentQueueIndex() < serviceQueue.size()
                    ? serviceQueue.get(getCurrentQueueIndex()) : null;
            Projectable currentItem = queuedItem == null ? null : queuedItem.getContent();
            Theme outputTheme = availableThemes.stream()
                    .filter(theme -> Objects.equals(theme.getId(), config.getThemeId()))
                    .findFirst().orElse(currentActiveTheme);
            String result = PraiseViewApp.connectStageExtension(config, outputTheme, currentItem,
                    getCurrentSubItemIndex(), stageBlackoutActive, stageClearActive);
            if (result.startsWith("Connected")) {
                activeProjectionConnections.add(config.getId());
                connectedCount++;
            } else {
                failures.add(config.getName() + ": " + result);
            }
        }

        if (connectedCount > 0) {
            ProjectionOutputConfig firstConnected = stageExtensions.stream()
                    .filter(config -> PraiseViewApp.isStageExtensionConnected(config.getId()))
                    .findFirst().orElse(null);
                    if (firstConnected != null) {
                        projectionOutputList.getSelectionModel().select(firstConnected);
                        closeProjectionPreviewMode();
                    }
            projectionOutputList.refresh();
            updateProjectionOutputPaneStatus();
            updateStageViewHeading();
            Platform.runLater(this::updateCenterPreview);
        }

        if (connectedCount == 0) {
            boolean hasBrowserConfig = projectionOutputConfigs.stream()
                    .anyMatch(config -> config.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO);
            String message = stageExtensions.isEmpty()
                    ? (hasBrowserConfig
                        ? "No Stage Extension is configured. Connect a Browser Video Projection or add a Stage Extension in the Projection Controller."
                        : "No projection output is configured. Add a Stage Extension or Browser Video Projection in the Projection Controller.")
                    : "No configured extendable screen could be restored. Connect the saved display or edit its Stage Extension configuration.\n\n"
                        + String.join("\n", failures);
            projectionManagerStatusLabel.setText(message);
            showProjectionModeChoice(message);
        } else if (!failures.isEmpty()) {
            showProjectionMessage(Alert.AlertType.WARNING,
                    "Some configured projection displays could not be restored:\n\n" + String.join("\n", failures));
        }
    }

    @FXML
    private void disconnectProjectionOutput() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected != null) {
            String message;
            if (selected.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
                BrowserProjectionServer.stop(selected.getId());
                message = "Browser viewer disconnected. All viewer sessions were revoked.";
            } else {
                message = PraiseViewApp.disconnectStageExtension(selected.getId());
            }
            activeProjectionConnections.remove(selected.getId());
            projectionOutputList.refresh();
            updateProjectionOutputPaneStatus();
            projectionManagerStatusLabel.setText(message);
            updateCenterPreview();
        }
    }

    @FXML
    private void blankProjectionOutput() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected != null) {
            selected.setBlankOnConnect(true);
            persistProjectionConfigurations();
            ProjectionController projection = projectionControllerForStageControls();
            Projectable item = projection == null ? null : projection.getCurrentProjectedItem();
            PraiseViewApp.setStageExtensionBlank(selected.getId(), true, currentActiveTheme,
                    item, getCurrentSubItemIndex(), stageBlackoutActive, stageClearActive);
            if (localProjectionPreviewController != null && localProjectionPreviewStage != null
                    && localProjectionPreviewStage.isShowing()
                    && !PraiseViewApp.isStageExtensionConnected(selected.getId())) {
                localProjectionPreviewController.blackout();
            }
            publishBrowserProjectionStates();
            updateProjectionOutputPaneStatus();
            updateCenterPreview();
        }
    }

    @FXML
    private void unblankProjectionOutput() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected != null) {
            selected.setBlankOnConnect(false);
            persistProjectionConfigurations();
            ProjectionController projection = projectionControllerForStageControls();
            Projectable item = projection == null ? null : projection.getCurrentProjectedItem();
            Theme outputTheme = availableThemes.stream()
                    .filter(theme -> Objects.equals(theme.getId(), selected.getThemeId()))
                    .findFirst().orElse(currentActiveTheme);
            PraiseViewApp.setStageExtensionBlank(selected.getId(), false, outputTheme,
                    item, getCurrentSubItemIndex(), stageBlackoutActive, stageClearActive);
            if (localProjectionPreviewController != null && localProjectionPreviewStage != null
                    && localProjectionPreviewStage.isShowing()
                    && !PraiseViewApp.isStageExtensionConnected(selected.getId())) {
                localProjectionPreviewController.applyTheme(outputTheme);
                if (stageBlackoutActive) localProjectionPreviewController.blackout();
                else if (stageClearActive) localProjectionPreviewController.clear();
                else if (item != null) localProjectionPreviewController.showItem(item, getCurrentSubItemIndex());
                else localProjectionPreviewController.clearScreen(true);
            }
            publishBrowserProjectionStates();
            updateProjectionOutputPaneStatus();
            updateCenterPreview();
        }
    }

    private ProjectionOutputConfig selectedProjectionOutput() {
        return projectionOutputList == null ? null : projectionOutputList.getSelectionModel().getSelectedItem();
    }

    private ProjectionController projectionControllerForStageControls() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected != null && selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION) {
            ProjectionController selectedExtension = PraiseViewApp.getStageExtensionController(selected.getId());
            if (selectedExtension != null) return selectedExtension;
        }
        ProjectionController connected = PraiseViewApp.getProjectionController();
        if (connected != null) return connected;
        if (localProjectionPreviewController != null && localProjectionPreviewStage != null
                && localProjectionPreviewStage.isShowing()) return localProjectionPreviewController;
        return null;
    }

    private boolean hasAvailableProjectionTarget() {
        return PraiseViewApp.hasConnectedStageExtension() || BrowserProjectionServer.isAnyRunning()
                || (localProjectionPreviewStage != null && localProjectionPreviewStage.isShowing());
    }

    private void updateStageViewHeading() {
        if (stageViewHeading == null) return;
        ProjectionOutputConfig selected = selectedProjectionOutput();
        stageViewHeading.setText(selected == null
                ? "Stage View (Current Projection)"
                : "Stage View (" + selected.getName() + ")");
    }

    private void updateProjectionOutputPaneStatus() {
        if (projectionManagerStatusLabel == null) return;
        refreshProjectionScreenStatus();
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null) {
            projectionManagerStatusLabel.setText("No projection selected. Add a projection configuration to begin.");
            if (browserViewerDetailsPane != null) {
                browserViewerDetailsPane.setVisible(false);
                browserViewerDetailsPane.setManaged(false);
            }
            updateYoutubeStreamControls(selected);
            return;
        }
        boolean isConnected = selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                ? PraiseViewApp.isStageExtensionConnected(selected.getId())
                : activeProjectionConnections.contains(selected.getId());
        String state = isConnected ? "Connected" : "Disconnected";
        String mode = selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION ? "Stage Extension" : "Browser Video";
        String pinStatus = selected.hasViewerPin() ? "PIN configured" : "PIN not set";
        if (selected.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
            if (browserVideoOpacitySlider != null && browserTextOpacitySlider != null) {
                syncingBrowserOpacityControls = true;
                browserVideoOpacitySlider.setValue(selected.getVideoOpacity());
                browserTextOpacitySlider.setValue(selected.getTextOpacity());
                syncingBrowserOpacityControls = false;
            }
            if (browserViewerDetailsPane != null) {
                browserViewerDetailsPane.setVisible(true);
                browserViewerDetailsPane.setManaged(true);
            }
            if (pairPhoneVideoButton != null) {
                boolean phoneSourceSelected = selected.getSourceType() == ProjectionOutputConfig.SourceType.COMPANION_PHONE;
                pairPhoneVideoButton.setVisible(phoneSourceSelected);
                pairPhoneVideoButton.setManaged(phoneSourceSelected);
            }
            BrowserProjectionServer server = BrowserProjectionServer.get(selected.getId());
            if (server != null) {
                List<String> urls = server.getLanUrls();
                String linkDetails = urls.isEmpty()
                        ? "No LAN address was detected. On this computer: " + server.getLocalUrl()
                        : String.join("\n", urls);
                if (browserViewerUrlArea != null) browserViewerUrlArea.setText(linkDetails + "\nPort: " + server.getPort());
                String sourceStatus = switch (selected.getSourceType()) {
                    case NONE -> "Lyrics-only output";
                    case LOCAL_VIDEO_DEVICE -> server.isVideoSourceAvailable()
                            ? "Camera source live" : server.getVideoSourceError().isBlank()
                            ? "Waiting for camera source" : server.getVideoSourceError();
                    case COMPANION_PHONE -> server.isVideoSourceAvailable()
                            ? "Phone camera source live" : server.getVideoSourceError().isBlank()
                            ? "Waiting for Companion camera" : server.getVideoSourceError();
                };
                projectionManagerStatusLabel.setText(selected.getName() + " · Browser Video · Connected · "
                        + server.getViewerCount() + " authorized sessions\n" + sourceStatus);
            } else {
                if (browserViewerUrlArea != null) browserViewerUrlArea.setText(
                        "Connect this Browser Video Projection to show its IP address and port here.\nPort: " + selected.getBrowserPort());
                projectionManagerStatusLabel.setText(selected.getName() + " · Browser Video · Disconnected"
                        + "\nPort " + selected.getBrowserPort() + " · " + pinStatus
                        + "\nConnect to start the PIN-protected viewer.");
            }
            return;
        }
        if (browserViewerDetailsPane != null) {
            browserViewerDetailsPane.setVisible(false);
            browserViewerDetailsPane.setManaged(false);
        }
        if (youtubeStreamStatusLabel != null) youtubeStreamStatusLabel.setText("YouTube output is available for Browser Video projections.");
        if (pairPhoneVideoButton != null) {
            pairPhoneVideoButton.setVisible(false);
            pairPhoneVideoButton.setManaged(false);
        }
        String detail = selected.getMode() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                ? (isConnected ? "Stage content and controls are mirrored to the selected display."
                    : "Choose a detected display and connect to mirror the stage.")
                : "Browser viewer connection will be implemented in a later phase.";
        projectionManagerStatusLabel.setText(selected.getName() + " · " + mode + " · " + state +
                (selected.isBlankOnConnect() ? " · Blank on connect" : "") +
                "\nPort " + selected.getBrowserPort() + " · " + pinStatus +
                "\n" + detail);
    }

    private void updateYoutubeStreamControls(ProjectionOutputConfig selected) {
        if (youtubeStreamStatusLabel == null || selected == null) return;
        YouTubeStreamingService.State streamState = YouTubeStreamingService.getState(selected.getId());
        boolean streaming = streamState == YouTubeStreamingService.State.STREAMING
                || streamState == YouTubeStreamingService.State.STARTING;
        boolean connected = BrowserProjectionServer.isRunning(selected.getId());
        String status = streamState == YouTubeStreamingService.State.STARTING ? "Connecting to YouTube…"
                : streamState == YouTubeStreamingService.State.STREAMING ? "Streaming to YouTube"
                : Objects.equals(youtubeStatusProjectionId, selected.getId()) && !youtubeStatusMessage.isBlank()
                ? youtubeStatusMessage : connected ? "Ready. Stream key is requested each time and is not saved."
                : "Connect this Browser Video projection before streaming.";
        youtubeStreamStatusLabel.setText(status);
        if (startYoutubeStreamButton != null) startYoutubeStreamButton.setDisable(streaming || !connected);
        if (stopYoutubeStreamButton != null) stopYoutubeStreamButton.setDisable(!streaming);
        if (youtubeServerUrlField != null) youtubeServerUrlField.setDisable(streaming);
        if (youtubeStreamKeyField != null) youtubeStreamKeyField.setDisable(streaming);
        if (youtubeAudioInputCombo != null) youtubeAudioInputCombo.setDisable(streaming);
        if (youtubeQualityCombo != null) youtubeQualityCombo.setDisable(streaming);
        if (youtubeFrameRateCombo != null) youtubeFrameRateCombo.setDisable(streaming);
    }

    private void refreshYoutubeAudioInputs() {
        if (!YOUTUBE_STREAMING_ENABLED || youtubeAudioInputCombo == null) return;
        String previous = youtubeAudioInputCombo.getValue() == null ? null : youtubeAudioInputCombo.getValue().id();
        List<AudioInputDiscovery.AudioInput> inputs = new ArrayList<>(YouTubeStreamingService.discoverAudioInputs());
        PhoneRemoteServer remoteServer = PhoneRemoteServer.getInstance();
        if (remoteServer != null) {
            Set<String> connectedPhoneSources = remoteServer.getConnectedVideoSourceIds();
            projectionOutputConfigs.stream()
                    .filter(config -> config.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO
                            && config.getSourceType() == ProjectionOutputConfig.SourceType.COMPANION_PHONE
                            && connectedPhoneSources.contains(config.getId()))
                    .forEach(config -> inputs.add(new AudioInputDiscovery.AudioInput(
                            "companion:" + config.getId(), "Phone microphone · " + config.getName())));
        }
        youtubeAudioInputCombo.setItems(FXCollections.observableArrayList(inputs));
        youtubeAudioInputCombo.setPromptText(inputs.isEmpty() ? "No audio inputs found" : "Select one audio input");
        if (previous != null) inputs.stream().filter(input -> input.id().equals(previous)).findFirst()
                .ifPresent(youtubeAudioInputCombo::setValue);
        if (youtubeAudioInputCombo.getValue() == null && !inputs.isEmpty()) youtubeAudioInputCombo.getSelectionModel().selectFirst();
    }

    public void refreshCompanionAudioSourceChoices() {
        if (Platform.isFxApplicationThread()) refreshYoutubeAudioInputs();
        else Platform.runLater(this::refreshYoutubeAudioInputs);
    }

    @FXML
    private void refreshYoutubeAudioInputsAction() { refreshYoutubeAudioInputs(); }

    @FXML
    private void startYoutubeStream() {
        if (!requireLicensedBrowserFeature("Streaming")) return;
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null || selected.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Select a Browser Video projection to stream to YouTube.");
            return;
        }
        char[] key = youtubeStreamKeyField == null ? new char[0] : youtubeStreamKeyField.getText().toCharArray();
        try {
            AudioInputDiscovery.AudioInput audio = youtubeAudioInputCombo == null ? null : youtubeAudioInputCombo.getValue();
            StreamVideoMode quality = youtubeQualityCombo == null ? StreamVideoMode.HD_720 : youtubeQualityCombo.getValue();
            int fps = youtubeFrameRateCombo == null || youtubeFrameRateCombo.getValue() == null ? 15 : youtubeFrameRateCombo.getValue();
            YouTubeStreamingService.start(selected.getId(), youtubeServerUrlField.getText(), key,
                    audio == null ? null : audio.id(), quality.width(), quality.height(), fps, state -> Platform.runLater(() -> {
                        if (Objects.equals(selectedProjectionOutput() == null ? null : selectedProjectionOutput().getId(), selected.getId())) {
                            youtubeStreamStatusLabel.setText(switch (state) {
                                case STARTING -> "Connecting to YouTube…";
                                case STREAMING -> "Streaming to YouTube";
                                case STOPPED -> "YouTube stream stopped.";
                                case FAILED -> "Could not stream. Check the RTMP(S) URL, stream key, network, and selected audio device.";
                            });
                            youtubeStatusProjectionId = selected.getId();
                            youtubeStatusMessage = youtubeStreamStatusLabel.getText();
                            updateYoutubeStreamControls(selected);
                        }
                    }));
            if (youtubeStreamKeyField != null) youtubeStreamKeyField.clear();
            if (youtubeStreamStatusLabel != null) youtubeStreamStatusLabel.setText("Connecting to YouTube…");
            youtubeStatusProjectionId = selected.getId();
            youtubeStatusMessage = "Connecting to YouTube…";
            updateYoutubeStreamControls(selected);
        } catch (Exception e) {
            youtubeStatusProjectionId = selected.getId();
            youtubeStatusMessage = e.getMessage() == null ? "Could not start YouTube streaming." : e.getMessage();
            if (youtubeStreamStatusLabel != null) youtubeStreamStatusLabel.setText(youtubeStatusMessage);
        } finally {
            Arrays.fill(key, '\0');
        }
    }

    @FXML
    private void stopYoutubeStream() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null) return;
        YouTubeStreamingService.stop(selected.getId());
        updateYoutubeStreamControls(selected);
        if (youtubeStreamStatusLabel != null) youtubeStreamStatusLabel.setText("Stopping YouTube stream…");
        youtubeStatusProjectionId = selected.getId();
        youtubeStatusMessage = "YouTube stream stopped.";
    }

    private String browserViewerStatus(ProjectionOutputConfig config, BrowserProjectionServer server) {
        List<String> urls = server.getLanUrls();
        String reachableUrls = urls.isEmpty() ? server.getLocalUrl() : String.join("\n", urls);
        return config.getName() + " · Browser Video · Connected · " + server.getViewerCount() + " authorized sessions"
                + "\nPort: " + server.getPort() + "\nSame-network URL:\n" + reachableUrls;
    }

    @FXML
    private void openBrowserProjection() {
        if (!requireLicensedBrowserFeature("Browser Video Projection")) return;
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null || selected.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Select a Browser Video Projection first.");
            return;
        }
        BrowserProjectionServer server = BrowserProjectionServer.get(selected.getId());
        if (server == null) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Connect this Browser Video Projection before opening its viewer.");
            return;
        }
        if (PraiseViewApp.getStaticHostServices() != null) {
            PraiseViewApp.getStaticHostServices().showDocument(server.getLocalUrl());
        }
    }

    @FXML
    private void copyBrowserProjectionUrl() {
        if (!requireLicensedBrowserFeature("Browser Video Projection")) return;
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null || selected.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Select a Browser Video Projection first.");
            return;
        }
        BrowserProjectionServer server = BrowserProjectionServer.get(selected.getId());
        if (server == null) {
            showProjectionMessage(Alert.AlertType.INFORMATION, "Connect this Browser Video Projection before copying its URL.");
            return;
        }
        List<String> urls = server.getLanUrls();
        String value = urls.isEmpty() ? server.getLocalUrl() : String.join(System.lineSeparator(), urls);
        ClipboardContent content = new ClipboardContent();
        content.putString(value);
        Clipboard.getSystemClipboard().setContent(content);
        projectionManagerStatusLabel.setText(browserViewerStatus(selected, server) + "\nURL copied.");
    }

    private int nextAvailableProjectionPort() {
        Set<Integer> used = new HashSet<>();
        for (ProjectionOutputConfig config : projectionOutputConfigs) used.add(config.getBrowserPort());
        int candidate = 8765;
        while (used.contains(candidate) && candidate < 65535) candidate++;
        return candidate;
    }

    private void openProjectionPreview() {
        if (localProjectionPreviewStage != null && localProjectionPreviewStage.isShowing()) {
            updateCenterPreview();
            localProjectionPreviewStage.toFront();
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/praiseview/view/projection-view.fxml"));
            Parent root = loader.load();
            localProjectionPreviewController = loader.getController();
            localProjectionPreviewController.setMuteItemAudio(false);

            Stage preview = new Stage();
            preview.setTitle("PraiseView - Preview Mode");
            preview.setScene(new Scene(root));
            preview.setResizable(true);
            Rectangle2D primaryBounds = Screen.getPrimary().getVisualBounds();
            double width = Math.min(1100, primaryBounds.getWidth() * 0.72);
            double height = Math.min(680, primaryBounds.getHeight() * 0.72);
            width = Math.max(Math.min(640, primaryBounds.getWidth()), width);
            height = Math.max(Math.min(360, primaryBounds.getHeight()), height);
            preview.setWidth(width);
            preview.setHeight(height);
            preview.setX(primaryBounds.getMinX() + (primaryBounds.getWidth() - width) / 2);
            preview.setY(primaryBounds.getMinY() + (primaryBounds.getHeight() - height) / 2);
            preview.setOnHidden(event -> {
                if (localProjectionPreviewController != null) localProjectionPreviewController.dispose();
                localProjectionPreviewStage = null;
                localProjectionPreviewController = null;
                localProjectionPreviewThemeId = "";
            });
            localProjectionPreviewStage = preview;
            preview.show();
            ProjectionOutputConfig selected = selectedProjectionOutput();
            Theme theme = selected == null ? currentActiveTheme : availableThemes.stream()
                    .filter(value -> Objects.equals(value.getId(), selected.getThemeId()))
                    .findFirst().orElse(currentActiveTheme);
            if (theme != null) localProjectionPreviewController.applyTheme(theme);
            Platform.runLater(this::updateCenterPreview);
        } catch (Exception e) {
            AppLogger.log("Could not open local projection preview: " + e.getMessage());
            showProjectionMessage(Alert.AlertType.ERROR, "The projection preview window could not be opened.");
        }
    }

    private void closeProjectionPreviewMode() {
        if (localProjectionPreviewStage != null) localProjectionPreviewStage.close();
    }

    private void showProjectionModeChoice(String message) {
        ButtonType connectButton = new ButtonType("Connect a Display", ButtonBar.ButtonData.OK_DONE);
        ButtonType previewButton = new ButtonType("Run in Preview Mode", ButtonBar.ButtonData.APPLY);
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Projection Output Unavailable");
        alert.setHeaderText("Connect or preview locally");
        alert.setContentText(message);
        alert.getButtonTypes().setAll(connectButton, previewButton, ButtonType.CANCEL);
        if (scene != null && scene.getWindow() != null) alert.initOwner(scene.getWindow());
        alert.showAndWait().ifPresent(choice -> {
            if (choice == previewButton) {
                openProjectionPreview();
                projectionManagerStatusLabel.setText("Preview Mode is active on this computer.");
                if (!serviceQueue.isEmpty()) startProjection();
            } else if (choice == connectButton) {
                projectionManagerStatusLabel.setText("Select or configure a Stage Extension in the Projection Controller, then click Connect.");
            }
        });
    }

    @FXML
    private void openLibraryManagement() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Library Management");
        dialog.setHeaderText("Select a library to review and delete content");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        TabPane tabs = new TabPane();
        tabs.getTabs().add(createSongManagementTab());
        tabs.getTabs().add(createSimpleManagementTab("Prayers", allPrayers, Prayer::getTitle,
                this::deletePrayerFromManagement, this::deletePrayerCategoryFromManagement));
        tabs.getTabs().add(createSimpleManagementTab("Texts", allTexts, TextSlide::getTitle,
                this::deleteTextFromManagement, null));
        tabs.getTabs().add(createSimpleManagementTab("Images", imageLibrary, MediaItem::getTitle,
                item -> deleteMediaFromManagement(item, imageLibrary, "image", ignored -> { }), null));
        tabs.getTabs().add(createSimpleManagementTab("Videos", videoLibrary, MediaItem::getTitle,
                item -> deleteMediaFromManagement(item, videoLibrary, "video", ignored -> { }), null));
        tabs.getTabs().add(createSimpleManagementTab("Audio", audioLibrary, MediaItem::getTitle,
                item -> deleteMediaFromManagement(item, audioLibrary, "audio item", ignored -> { }), null));
        tabs.getTabs().add(createSimpleManagementTab("PowerPoint", pptLibrary, PptItem::getTitle,
                item -> deleteMediaFromManagement(item, pptLibrary, "PowerPoint", this::disposePptIfUnused), null));
        tabs.setPrefSize(700, 480);
        dialog.getDialogPane().setContent(tabs);
        if (scene != null && scene.getWindow() != null) dialog.initOwner(scene.getWindow());
        dialog.showAndWait();
    }

    private Tab createSongManagementTab() {
        ListView<Song> list = new ListView<>(allSongs);
        list.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(Song song, boolean empty) {
                super.updateItem(song, empty);
                setText(empty || song == null ? null : song.getTitle() + "   ·   "
                        + Objects.toString(song.getLanguage(), "Unspecified language") + "   ·   "
                        + Objects.toString(song.getCategory(), "Uncategorized"));
            }
        });
        Button deleteSelected = new Button("Delete Selected Song");
        deleteSelected.setOnAction(event -> {
            Song song = list.getSelectionModel().getSelectedItem();
            if (song != null) deleteSongFromManagement(song);
        });
        ComboBox<String> language = new ComboBox<>();
        language.setPromptText("Select language");
        Button deleteLanguage = new Button("Delete Songs in Language");
        Runnable refreshLanguages = () -> language.getItems().setAll(allSongs.stream().map(Song::getLanguage)
                .filter(value -> value != null && !value.isBlank()).map(String::trim)
                .collect(Collectors.toCollection(TreeSet::new)));
        refreshLanguages.run();
        deleteLanguage.setOnAction(event -> {
            String selected = language.getValue();
            if (selected == null) return;
            List<Song> matches = allSongs.stream().filter(song -> selected.equalsIgnoreCase(
                    Objects.toString(song.getLanguage(), "").trim())).toList();
            if (matches.isEmpty() || !confirmLibraryDeletion("Delete Songs by Language",
                    "Delete every song in '" + selected + "'?", "This permanently deletes " + matches.size() + " song(s).")) return;
            matches.forEach(song -> dbService.deleteSong(song.getId()));
            Set<String> ids = matches.stream().map(Song::getId).collect(Collectors.toSet());
            allSongs.removeIf(song -> ids.contains(song.getId()));
            meaningSearchResults.removeIf(song -> ids.contains(song.getId()));
            refreshLanguages.run(); refreshSongLanguageFilter(); refreshSongSearch();
            language.setValue(null);
        });
        ComboBox<String> category = new ComboBox<>();
        category.setPromptText("Select category");
        Button deleteCategory = new Button("Delete Songs in Category");
        Runnable refreshCategories = () -> {
            TreeSet<String> categories = new TreeSet<>();
            boolean others = false;
            for (Song song : allSongs) {
                if (song.getCategory() == null || song.getCategory().isBlank()) others = true;
                else Arrays.stream(song.getCategory().split(",")).map(String::trim).forEach(categories::add);
            }
            if (others) categories.add("Others");
            category.getItems().setAll(categories);
        };
        refreshCategories.run();
        deleteCategory.setOnAction(event -> {
            String selected = category.getValue();
            if (selected == null) return;
            List<Song> matches = allSongs.stream().filter(song -> "Others".equals(selected)
                    ? song.getCategory() == null || song.getCategory().isBlank()
                    : song.getCategory() != null && Arrays.stream(song.getCategory().split(","))
                    .map(String::trim).anyMatch(selected::equals)).toList();
            if (matches.isEmpty() || !confirmLibraryDeletion("Delete Songs in Category",
                    "Delete every song in '" + selected + "'?", "This permanently deletes " + matches.size()
                    + " song(s). Songs tagged in multiple categories will be deleted completely.")) return;
            matches.forEach(song -> dbService.deleteSong(song.getId()));
            Set<String> ids = matches.stream().map(Song::getId).collect(Collectors.toSet());
            allSongs.removeIf(song -> ids.contains(song.getId()));
            meaningSearchResults.removeIf(song -> ids.contains(song.getId()));
            refreshCategories.run(); refreshLanguages.run(); refreshSongLanguageFilter(); refreshSongSearch();
            category.setValue(null);
        });
        VBox content = new VBox(8, list, new HBox(8, deleteSelected), new HBox(8, language, deleteLanguage),
                new HBox(8, category, deleteCategory));
        VBox.setVgrow(list, Priority.ALWAYS);
        return new Tab("Songs", content);
    }

    private <T> Tab createSimpleManagementTab(String name, ObservableList<T> items,
            java.util.function.Function<T, String> title, java.util.function.Consumer<T> deleteOne,
            java.util.function.Consumer<String> deleteCategory) {
        ListView<T> list = new ListView<>(items);
        list.setCellFactory(view -> new ListCell<>() {
            @Override protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : Objects.toString(title.apply(item), "Untitled"));
            }
        });
        Button deleteSelected = new Button("Delete Selected");
        deleteSelected.setOnAction(event -> {
            T selected = list.getSelectionModel().getSelectedItem();
            if (selected != null) deleteOne.accept(selected);
        });
        VBox content = new VBox(8, list, deleteSelected);
        VBox.setVgrow(list, Priority.ALWAYS);
        if (deleteCategory != null) {
            ComboBox<String> category = new ComboBox<>();
            category.setPromptText("Select category");
            Runnable refresh = () -> {
                TreeSet<String> categories = new TreeSet<>();
                for (T item : items) {
                    String value = item instanceof Prayer prayer ? prayer.getCategory() : null;
                    if (value != null && !value.isBlank()) categories.add(value.trim());
                }
                category.getItems().setAll(categories);
            };
            refresh.run();
            Button deleteGroup = new Button("Delete Prayers in Category");
            deleteGroup.setOnAction(event -> {
                String selected = category.getValue();
                if (selected != null) { deleteCategory.accept(selected); refresh.run(); category.setValue(null); }
            });
            content.getChildren().add(new HBox(8, category, deleteGroup));
        }
        return new Tab(name, content);
    }

    private void deletePrayerCategoryFromManagement(String category) {
        List<Prayer> matches = allPrayers.stream().filter(prayer -> category.equals(prayer.getCategory())).toList();
        if (matches.isEmpty() || !confirmLibraryDeletion("Delete Prayer Category", "Delete every prayer in '" + category + "'?",
                "This permanently deletes " + matches.size() + " prayer(s).")) return;
        matches.forEach(prayer -> dbService.deletePrayer(prayer.getId()));
        Set<String> ids = matches.stream().map(Prayer::getId).collect(Collectors.toSet());
        allPrayers.removeIf(prayer -> ids.contains(prayer.getId())); refreshPrayerCategoryFilter();
    }

    private void deleteSongFromManagement(Song song) {
        if (!confirmLibraryDeletion("Delete Song", "Delete '" + song.getTitle() + "'?",
                "This permanently deletes the song and its verses from the library.")) return;
        dbService.deleteSong(song.getId());
        allSongs.removeIf(item -> Objects.equals(item.getId(), song.getId()));
        meaningSearchResults.removeIf(item -> Objects.equals(item.getId(), song.getId()));
        refreshSongLanguageFilter(); refreshSongSearch();
    }

    private void deletePrayerFromManagement(Prayer prayer) {
        if (!confirmLibraryDeletion("Delete Prayer", "Delete '" + prayer.getTitle() + "'?",
                "This permanently deletes the prayer from the library.")) return;
        dbService.deletePrayer(prayer.getId());
        allPrayers.removeIf(item -> Objects.equals(item.getId(), prayer.getId())); refreshPrayerCategoryFilter();
    }

    private void deleteTextFromManagement(TextSlide slide) {
        if (!confirmLibraryDeletion("Delete Text", "Delete '" + slide.getTitle() + "'?",
                "This permanently deletes the text from the library.")) return;
        dbService.deleteText(slide.getId()); allTexts.removeIf(item -> Objects.equals(item.getId(), slide.getId()));
    }

    private <T> void deleteMediaFromManagement(T item, ObservableList<T> library, String itemName,
                                               java.util.function.Consumer<T> cleanup) {
        if (!confirmLibraryDeletion("Remove " + itemName, "Remove the selected " + itemName + "?",
                "This removes it from the current PraiseView list. The original file on disk will remain.")) return;
        library.remove(item); cleanup.accept(item);
    }

    private void loadProjectionConfigurations() {
        try {
            projectionOutputConfigs.setAll(projectionConfigurationService.load());
            Set<String> themeIds = new HashSet<>();
            for (Theme theme : availableThemes) themeIds.add(theme.getId());
            boolean migrated = false;
            for (ProjectionOutputConfig config : projectionOutputConfigs) {
                if (!themeIds.contains(config.getThemeId())) {
                    config.setThemeId(currentActiveTheme == null ? "" : currentActiveTheme.getId());
                    migrated = true;
                }
            }
            if (migrated) persistProjectionConfigurations();
            updateProjectionOutputPaneStatus();
        } catch (IOException e) {
            AppLogger.log("Could not load projection configuration: " + e.getMessage());
            showProjectionMessage(Alert.AlertType.WARNING, "Projection settings could not be loaded. Existing saved data was left untouched.");
        }
    }

    public ProjectionOutputConfig getProjectionOutputConfig(String configId) {
        return projectionOutputConfigs.stream().filter(config -> config.getId().equals(configId)).findFirst().orElse(null);
    }

    private void persistProjectionConfigurations() {
        try {
            projectionConfigurationService.save(new ArrayList<>(projectionOutputConfigs));
            if (projectionOutputList != null) projectionOutputList.refresh();
        } catch (IOException e) {
            AppLogger.log("Could not save projection configuration: " + e.getMessage());
            showProjectionMessage(Alert.AlertType.ERROR, "Projection settings could not be saved. Check that the PraiseView data folder is writable.");
        }
    }

    private void refreshVideoInputs(ComboBox<VideoInputDiscovery.VideoInput> choices, String selectedId) {
        choices.getItems().clear();
        try {
            choices.getItems().addAll(VideoInputDiscovery.discover());
            if (selectedId != null && !selectedId.isBlank()) {
                VideoInputDiscovery.VideoInput selected = choices.getItems().stream()
                        .filter(input -> selectedId.equals(input.id())).findFirst().orElse(null);
                if (selected == null) {
                    selected = new VideoInputDiscovery.VideoInput("Saved input unavailable", selectedId);
                    choices.getItems().add(selected);
                }
                choices.setValue(selected);
            }
        } catch (Exception e) {
            AppLogger.log("Could not discover video inputs: " + e.getMessage());
        }
    }

    private void openProjectionConfigurationDialog(ProjectionOutputConfig config, boolean isNew) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(isNew ? "Add Projection" : "Edit Projection");
        dialog.setHeaderText("Projection configuration");
        if (scene != null && scene.getWindow() != null) dialog.initOwner(scene.getWindow());
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);

        TextField nameField = new TextField(config.getName());
        ComboBox<ProjectionOutputConfig.Mode> modeBox = new ComboBox<>(FXCollections.observableArrayList(ProjectionOutputConfig.Mode.values()));
        modeBox.setValue(config.getMode());
        modeBox.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(ProjectionOutputConfig.Mode mode) {
                return mode == ProjectionOutputConfig.Mode.STAGE_EXTENSION ? "Stage Extension" : "Browser Video Projection";
            }
            @Override public ProjectionOutputConfig.Mode fromString(String value) { return null; }
        });
        ComboBox<DisplayChoice> displayChoiceBox = new ComboBox<>(FXCollections.observableArrayList(getDisplayChoices()));
        displayChoiceBox.setPromptText("Choose detected display");
        DisplayChoice savedDisplay = displayChoiceBox.getItems().stream()
                .filter(choice -> choice.id.equals(config.getDisplayId())).findFirst().orElse(null);
        if (savedDisplay != null) displayChoiceBox.setValue(savedDisplay);
        else if (!config.getDisplayId().isBlank()) displayChoiceBox.setPromptText("Saved display unavailable — choose another");
        ComboBox<ProjectionOutputConfig.SourceType> sourceTypeBox = new ComboBox<>(FXCollections.observableArrayList(ProjectionOutputConfig.SourceType.values()));
        sourceTypeBox.setValue(config.getSourceType());
        sourceTypeBox.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(ProjectionOutputConfig.SourceType type) {
                return switch (type) {
                    case NONE -> "No video source";
                    case LOCAL_VIDEO_DEVICE -> "Camera / video input";
                    case COMPANION_PHONE -> "Wireless phone (Companion)";
                };
            }
            @Override public ProjectionOutputConfig.SourceType fromString(String value) { return null; }
        });
        ComboBox<VideoInputDiscovery.VideoInput> videoInputBox = new ComboBox<>();
        videoInputBox.setPromptText("Select a detected camera or capture device");
        videoInputBox.setMaxWidth(Double.MAX_VALUE);
        refreshVideoInputs(videoInputBox, config.getSourceId());
        ComboBox<VideoInputDiscovery.VideoMode> qualityBox = new ComboBox<>();
        qualityBox.setPromptText("Select supported quality");
        ComboBox<Integer> sourceFpsBox = new ComboBox<>(FXCollections.observableArrayList(15, 24, 30));
        sourceFpsBox.setValue(config.getVideoFrameRate());
        videoInputBox.valueProperty().addListener((obs, oldValue, selected) -> {
            qualityBox.getItems().clear();
            if (selected != null) qualityBox.getItems().setAll(selected.modes());
            VideoInputDiscovery.VideoMode preferred = qualityBox.getItems().stream()
                    .filter(mode -> mode.width() == config.getVideoWidth() && mode.height() == config.getVideoHeight())
                    .findFirst().orElse(null);
            if (preferred == null && !qualityBox.getItems().isEmpty()) {
                preferred = qualityBox.getItems().stream().filter(mode -> mode.width() <= 1920 && mode.height() <= 1080)
                        .reduce((first, second) -> second).orElse(qualityBox.getItems().getLast());
            }
            qualityBox.setValue(preferred);
        });
        if (videoInputBox.getValue() != null) videoInputBox.getValue().modes().forEach(qualityBox.getItems()::add);
        VideoInputDiscovery.VideoMode savedMode = qualityBox.getItems().stream()
                .filter(mode -> mode.width() == config.getVideoWidth() && mode.height() == config.getVideoHeight()).findFirst().orElse(null);
        if (savedMode != null) qualityBox.setValue(savedMode);
        HBox sourceQualityRow = new HBox(6, qualityBox, sourceFpsBox);
        HBox.setHgrow(qualityBox, javafx.scene.layout.Priority.ALWAYS);
        Button refreshVideoInputsButton = new Button("Refresh");
        HBox videoInputRow = new HBox(6, videoInputBox, refreshVideoInputsButton);
        videoInputRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox.setHgrow(videoInputBox, javafx.scene.layout.Priority.ALWAYS);
        Label sourceSelectionStatus = new Label();
        sourceSelectionStatus.setWrapText(true);
        Runnable updateSourceSelectionStatus = () -> {
            ProjectionOutputConfig.SourceType sourceType = sourceTypeBox.getValue();
            if (sourceType == ProjectionOutputConfig.SourceType.LOCAL_VIDEO_DEVICE) {
                qualityBox.getItems().setAll(videoInputBox.getValue() == null
                        ? List.of() : videoInputBox.getValue().modes());
                if (!qualityBox.getItems().isEmpty() && qualityBox.getValue() == null) {
                    qualityBox.setValue(qualityBox.getItems().get(Math.max(0, qualityBox.getItems().size() - 1)));
                }
                sourceFpsBox.getItems().setAll(15, 24, 30);
                videoInputRow.setVisible(true);
                videoInputRow.setManaged(true);
                sourceSelectionStatus.setText(videoInputBox.getItems().isEmpty()
                        ? "No camera or capture device was detected. Connect one and choose Refresh."
                        : videoInputBox.getValue() != null && "Saved input unavailable".equals(videoInputBox.getValue().name())
                        ? "The saved video input is not currently connected. Connect it or select another input."
                        : "Selected camera will stream to this Browser Video output. Check the viewer if the device cannot open.");
                sourceQualityRow.setVisible(true);
                sourceQualityRow.setManaged(true);
            } else if (sourceType == ProjectionOutputConfig.SourceType.COMPANION_PHONE) {
                videoInputRow.setVisible(false);
                videoInputRow.setManaged(false);
                sourceSelectionStatus.setText("Pair with the Camera Source QR, enter this projection's viewer PIN, then allow camera access in Companion.");
                sourceQualityRow.setVisible(true);
                sourceQualityRow.setManaged(true);
                sourceFpsBox.getItems().setAll(15, 24);
                qualityBox.getItems().setAll(new VideoInputDiscovery.VideoMode(854, 480),
                        new VideoInputDiscovery.VideoMode(1280, 720), new VideoInputDiscovery.VideoMode(1920, 1080));
                qualityBox.setValue(qualityBox.getItems().stream()
                        .filter(mode -> mode.width() == config.getVideoWidth() && mode.height() == config.getVideoHeight())
                        .findFirst().orElse(qualityBox.getItems().get(1)));
            } else {
                videoInputRow.setVisible(false);
                videoInputRow.setManaged(false);
                sourceSelectionStatus.setText("No video source selected. The browser projection will use the lyric-only view.");
                sourceQualityRow.setVisible(false);
                sourceQualityRow.setManaged(false);
                sourceFpsBox.getItems().setAll(15, 24, 30);
            }
        };
        sourceTypeBox.valueProperty().addListener((obs, oldValue, newValue) -> updateSourceSelectionStatus.run());
        videoInputBox.valueProperty().addListener((obs, oldValue, newValue) -> updateSourceSelectionStatus.run());
        refreshVideoInputsButton.setOnAction(event -> {
            refreshVideoInputs(videoInputBox, config.getSourceId());
            updateSourceSelectionStatus.run();
        });
        updateSourceSelectionStatus.run();
        ComboBox<Theme> themeBox = new ComboBox<>(availableThemes);
        themeBox.setValue(availableThemes.stream().filter(t -> t.getId().equals(config.getThemeId())).findFirst().orElse(currentActiveTheme));
        Spinner<Integer> portSpinner = new Spinner<>(1024, 65535, Math.max(1024, Math.min(65535, config.getBrowserPort())));
        portSpinner.setEditable(true);
        PasswordField pinField = new PasswordField();
        pinField.setPromptText(isNew ? "Generate a PIN or enter 4–12 digits" : "Leave blank to keep current PIN");
        CheckBox blankOnConnectBox = new CheckBox("Start blank (black)");
        blankOnConnectBox.setSelected(config.isBlankOnConnect());

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(9);
        form.setPadding(new Insets(10));
        addConfigRow(form, 0, "Name", nameField);
        addConfigRow(form, 1, "Output mode", modeBox);
        addConfigRow(form, 2, "Display", displayChoiceBox);
        addConfigRow(form, 3, "Video source", sourceTypeBox);
        form.add(videoInputRow, 0, 4, 2, 1);
        form.add(sourceSelectionStatus, 0, 5, 2, 1);
        form.add(new Label("Video quality / frame rate:"), 0, 6);
        form.add(sourceQualityRow, 1, 6);
        addConfigRow(form, 7, "Projection theme", themeBox);
        addConfigRow(form, 8, "Browser port", portSpinner);
        addConfigRow(form, 9, "Viewer PIN", pinField);
        form.add(blankOnConnectBox, 1, 10);
        Label info = new Label("Connect to start the browser viewer. Video and lyrics/text opacity are controlled in the Projection Controller pane.");
        info.setWrapText(true);
        form.add(info, 0, 11, 2, 1);
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().setPrefWidth(520);

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (nameField.getText().isBlank()) {
                showProjectionMessage(Alert.AlertType.WARNING, "Projection name is required.");
                event.consume();
                return;
            }
            if (projectionOutputConfigs.stream().anyMatch(existing -> existing != config && existing.getName().equalsIgnoreCase(nameField.getText().trim()))) {
                showProjectionMessage(Alert.AlertType.WARNING, "Projection names must be unique.");
                event.consume();
                return;
            }
            if (modeBox.getValue() == ProjectionOutputConfig.Mode.STAGE_EXTENSION
                    && (displayChoiceBox.getValue() == null || displayChoiceBox.getValue().screen == null)) {
                showProjectionMessage(Alert.AlertType.WARNING, "Select an available display for Stage Extension mode.");
                event.consume();
                return;
            }
            if (modeBox.getValue() == ProjectionOutputConfig.Mode.BROWSER_VIDEO && themeBox.getValue() == null) {
                showProjectionMessage(Alert.AlertType.WARNING, "Choose a theme for this browser projection.");
                event.consume();
                return;
            }
            if (sourceTypeBox.getValue() == ProjectionOutputConfig.SourceType.LOCAL_VIDEO_DEVICE
                    && (videoInputBox.getValue() == null
                    || "Saved input unavailable".equals(videoInputBox.getValue().name()))) {
                showProjectionMessage(Alert.AlertType.WARNING, "Select a detected video input or choose No video source.");
                event.consume();
                return;
            }
            if (!pinField.getText().isEmpty() && !pinField.getText().matches("\\d{4,12}")) {
                showProjectionMessage(Alert.AlertType.WARNING, "PIN must contain 4 to 12 digits.");
                event.consume();
                return;
            }
            int port = portSpinner.getValue();
            if (projectionOutputConfigs.stream().anyMatch(existing -> existing != config && existing.getBrowserPort() == port)) {
                showProjectionMessage(Alert.AlertType.WARNING, "Each browser projection must have a unique port. Choose another port.");
                event.consume();
            }
        });

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) return;

        config.setName(nameField.getText());
        config.setMode(modeBox.getValue());
        config.setDisplayId(displayChoiceBox.getValue() == null ? "" : displayChoiceBox.getValue().id);
        if (config.getSourceType() != sourceTypeBox.getValue()) config.setSourceId("");
        config.setSourceType(sourceTypeBox.getValue());
        if (config.getSourceType() == ProjectionOutputConfig.SourceType.LOCAL_VIDEO_DEVICE
                && videoInputBox.getValue() != null) config.setSourceId(videoInputBox.getValue().id());
        if (config.getSourceType() != ProjectionOutputConfig.SourceType.NONE) {
            VideoInputDiscovery.VideoMode videoMode = qualityBox.getValue();
            if (videoMode != null) {
                config.setVideoWidth(videoMode.width());
                config.setVideoHeight(videoMode.height());
            }
            config.setVideoFrameRate(sourceFpsBox.getValue() == null ? 15 : sourceFpsBox.getValue());
        }
        config.setThemeId(themeBox.getValue() == null ? "" : themeBox.getValue().getId());
        config.setBrowserPort(portSpinner.getValue());
        config.setBlankOnConnect(blankOnConnectBox.isSelected());

        char[] pin = pinField.getText().toCharArray();
        String pinToShare = null;
        try {
            if (pin.length > 0) {
                config.setViewerPin(pin);
                pinToShare = new String(pin);
            } else if (config.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO && !config.hasViewerPin()) {
                pinToShare = generateViewerPin();
                config.setViewerPin(pinToShare.toCharArray());
            }
        } catch (Exception e) {
            showProjectionMessage(Alert.AlertType.ERROR, "PIN could not be configured: " + e.getMessage());
            return;
        } finally {
            Arrays.fill(pin, '\0');
            pinField.clear();
        }

        if (isNew) projectionOutputConfigs.add(config);
        persistProjectionConfigurations();
        BrowserProjectionServer activeServer = BrowserProjectionServer.get(config.getId());
        if (activeServer != null) {
            VideoInputCaptureService.attach(config, activeServer);
            publishBrowserProjectionStates();
        }
        projectionOutputList.getSelectionModel().select(config);
        updateProjectionOutputPaneStatus();
        updateStageViewHeading();
        updateCenterPreview();
        if (pinToShare != null) {
            Alert pinNotice = new Alert(Alert.AlertType.INFORMATION);
            pinNotice.setTitle("Save Viewer PIN");
            pinNotice.setHeaderText("Copy this PIN and share it with viewers");
            pinNotice.setContentText("PIN: " + pinToShare + "\nIt is stored as a salted hash and cannot be shown again. You can set a new PIN by editing the configuration.");
            pinNotice.showAndWait();
        }
        if (config.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO
                && config.getSourceType() == ProjectionOutputConfig.SourceType.COMPANION_PHONE) {
            if (!BrowserProjectionServer.isRunning(config.getId())) connectProjectionOutput();
            if (BrowserProjectionServer.isRunning(config.getId())) pairPhoneVideoSource();
        }
    }

    private static void addConfigRow(GridPane grid, int row, String label, javafx.scene.Node control) {
        Label fieldLabel = new Label(label + ":");
        grid.add(fieldLabel, 0, row);
        grid.add(control, 1, row);
        GridPane.setHgrow(control, javafx.scene.layout.Priority.ALWAYS);
        if (control instanceof javafx.scene.control.Control c) c.setMaxWidth(Double.MAX_VALUE);
    }

    private List<DisplayChoice> getDisplayChoices() {
        List<DisplayChoice> choices = new ArrayList<>();
        int number = 1;
        for (Screen screen : Screen.getScreens()) {
            if (screen == Screen.getPrimary()) continue; // Never cover the operator's primary display.
            javafx.geometry.Rectangle2D bounds = screen.getBounds();
            String id = PraiseViewApp.screenIdentifier(screen);
            String label = String.format(Locale.ROOT, "Display %d · %.0f × %.0f · (%+.0f, %+.0f)",
                    number++, bounds.getWidth(), bounds.getHeight(), bounds.getMinX(), bounds.getMinY());
            choices.add(new DisplayChoice(id, label, screen));
        }
        return choices;
    }

    private static final class DisplayChoice {
        private final String id;
        private final String label;
        private final Screen screen;

        private DisplayChoice(String id, String label, Screen screen) {
            this.id = id;
            this.label = label;
            this.screen = screen;
        }

        @Override public String toString() { return label; }
    }

    private String generateViewerPin() {
        SecureRandom random = new SecureRandom();
        int value = 100000 + random.nextInt(900000);
        return Integer.toString(value);
    }

    @FXML
    private void manageLicense() {
        LicenseService.Status status = licenseService.status();
        if (status.permitsLicensedFeatures()) {
            ButtonType releaseButton = new ButtonType("Release this computer", ButtonBar.ButtonData.OTHER);
            Alert details = new Alert(Alert.AlertType.INFORMATION, "", releaseButton, ButtonType.CLOSE);
            details.setTitle("PraiseView License");
            details.setHeaderText("Licensed to " + status.parishName());
            details.setContentText(status.message() + (status.graceUntil() == null ? "" :
                    "\n\nOffline grace ends: " + status.graceUntil().toString()));
            if (details.showAndWait().orElse(ButtonType.CLOSE) == releaseButton) {
                Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                        "This will release this computer's installation slot. You will need a free slot to activate it again.",
                        ButtonType.CANCEL, ButtonType.OK);
                confirm.setTitle("Release License Installation");
                confirm.setHeaderText("Release this computer?");
                if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                    java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try {
                            licenseService.releaseCurrentInstallation();
                            Platform.runLater(this::refreshLicenseStatus);
                        } catch (Exception e) {
                            Platform.runLater(() -> showProjectionMessage(Alert.AlertType.ERROR, e.getMessage()));
                        }
                    });
                }
            }
            return;
        }

        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Activate PraiseView");
        dialog.setHeaderText("Enter your parish license code");
        dialog.setContentText("License code (XXXX-XXXX-XXXX-XXXX):");
        dialog.showAndWait().map(String::trim).filter(code -> !code.isBlank()).ifPresent(code -> {
            if (licenseStatusLabel != null) {
                licenseStatusLabel.setText("Not Licensed");
                licenseStatusLabel.setTooltip(new Tooltip("Checking license with PraiseView licensing service…"));
            }
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                try {
                    licenseService.activate(code);
                    Platform.runLater(() -> { refreshLicenseStatus(); librarySyncService.syncNow(); });
                } catch (Exception e) {
                    Platform.runLater(() -> {
                        refreshLicenseStatus();
                        showProjectionMessage(Alert.AlertType.ERROR, e.getMessage() == null
                                ? "PraiseView could not activate this license. Check your internet connection and try again."
                                : e.getMessage());
                    });
                }
            });
        });
    }

    private void refreshLicenseStatus() {
        if (licenseStatusLabel == null) return;
        LicenseService.Status status = licenseService.status();
        boolean licensed = status.permitsLicensedFeatures();
        if (!licensed) {
            for (ProjectionOutputConfig config : projectionOutputConfigs) {
                if (config.getMode() == ProjectionOutputConfig.Mode.BROWSER_VIDEO) {
                    BrowserProjectionServer.stop(config.getId());
                    activeProjectionConnections.remove(config.getId());
                }
            }
            if (projectionOutputList != null) projectionOutputList.refresh();
        }
        licenseStatusLabel.setText(licensed ? "Licensed" : "Not Licensed");
        licenseStatusLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: "
                + (status.state() == LicenseService.State.GRACE ? "#ffca64" : licensed ? "#7ee081" : "#ff8a80") + ";");
        licenseStatusLabel.setTooltip(new Tooltip(status.message()));
        dbService.setLibrarySyncEnabled(licensed);
        if (licensed) dbService.prepareLibrarySyncForParish(licenseService.parishId());
        if (librarySyncStatusLabel != null && !licensed) librarySyncStatusLabel.setText("Sync available with a parish license");
        if (manageLicenseButton != null) manageLicenseButton.setText(licensed ? "License Details" : "Enter License");
    }

    @FXML
    private void syncLibraryNow() { librarySyncService.syncNow(); }

    private void refreshLicenseIfDue() {
        long now = System.currentTimeMillis();
        if (!licenseService.checkIsDue() || licenseRefreshInFlight || now - lastLicenseRefreshAttemptMillis < 60 * 60 * 1000L) return;
        licenseRefreshInFlight = true;
        lastLicenseRefreshAttemptMillis = now;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try { licenseService.refreshIfDue(); }
            catch (Exception e) { AppLogger.log("License refresh deferred: " + e.getMessage()); }
            Platform.runLater(() -> {
                licenseRefreshInFlight = false;
                refreshLicenseStatus();
            });
        });
    }

    private boolean requireLicensedBrowserFeature(String featureName) {
        if (licenseService.status().permitsLicensedFeatures()) return true;
        showProjectionMessage(Alert.AlertType.INFORMATION,
                featureName + " requires a parish license. Core projection remains available.");
        manageLicense();
        return false;
    }

    private void showProjectionMessage(Alert.AlertType type, String message) {
        Alert alert = new Alert(type);
        alert.setHeaderText(null);
        Label content = new Label(message == null ? "The request could not be completed." : message);
        content.setWrapText(true);
        content.setMaxWidth(480);
        alert.getDialogPane().setContent(content);
        alert.getDialogPane().setPrefWidth(540);
        alert.setResizable(true);
        alert.showAndWait();
    }

    /**
     * Dynamically generates a visual preview image for a given theme.
     * This preview shows the theme's background color and a sample text with its font and text color.
     *
     * @param theme The theme for which to generate the preview.
     * @param width The desired width of the preview image.
     * @param height The desired height of the preview image.
     * @return A WritableImage representing the theme preview.
     */
    public Image createThemePreviewImage(Theme theme, int width, int height) {

        Canvas canvas = new Canvas(width, height);
        GraphicsContext gc = canvas.getGraphicsContext2D();

        // Background
        try {

            if (theme.getBackgroundImagePath() != null &&
                    !theme.getBackgroundImagePath().isBlank()) {

                File imageFile = new File(theme.getBackgroundImagePath());

                if (imageFile.exists()) {
                    Image bgImage = new Image(imageFile.toURI().toString());
                    gc.drawImage(bgImage, 0, 0, width, height);
                } else {
                    gc.setFill(Color.web(theme.getBackgroundColor()));
                    gc.fillRect(0, 0, width, height);
                }

            }else if (theme.getBackgroundVideoPath() != null &&
                    !theme.getBackgroundVideoPath().isBlank()) {

                gc.setFill(Color.web(theme.getBackgroundColor()));
                gc.fillRect(0, 0, width, height);

                gc.setFill(Color.RED);
                gc.fillRoundRect(width - 32, 4, 28, 12, 4, 4);

                gc.setFill(Color.WHITE);
                gc.setFont(Font.font("Arial", FontWeight.BOLD, 8));
                gc.fillText("VID", width - 28, 13);



            } else {

                gc.setFill(Color.web(theme.getBackgroundColor()));
                gc.fillRect(0, 0, width, height);

            }

        } catch (Exception e) {

            AppLogger.log("Theme preview background error: " + e.getMessage());

            gc.setFill(Color.BLACK);
            gc.fillRect(0, 0, width, height);
        }

        // Border
        gc.setStroke(Color.GRAY);
        gc.strokeRect(0, 0, width - 1, height - 1);

        // Title preview
        if (theme.isShowTitle()) {

            try {
                gc.setFill(Color.web(theme.getTitleTextColor()));
            } catch (Exception e) {
                gc.setFill(Color.GOLD);
            }

            try {
                gc.setFont(Font.font(
                        theme.getTitleFontFamily(),
                        FontWeight.BOLD,
                        11
                ));
            } catch (Exception e) {
                gc.setFont(Font.font("Arial", FontWeight.BOLD, 11));
            }

            gc.fillText("Title", 5, 15);
        }

        // Main text preview
        try {
            gc.setFill(Color.web(theme.getTextColor()));
        } catch (Exception e) {
            gc.setFill(Color.WHITE);
        }

        try {
            gc.setFont(Font.font(
                    theme.getFontFamily(),
                    FontWeight.NORMAL,
                    10
            ));
        } catch (Exception e) {
            gc.setFont(Font.font("Arial", FontWeight.NORMAL, 10));
        }

        gc.fillText("Amazing", 5, 35);
        gc.fillText("Grace", 5, 48);

        // Alignment indicator
        String align = theme.getTextAlignment();

        gc.setFill(Color.LIGHTGRAY);
        gc.setFont(Font.font("Arial", 8));

        if ("CENTER".equalsIgnoreCase(align)) {
            gc.fillText("Center", width - 35, height - 5);
        } else if ("RIGHT".equalsIgnoreCase(align)) {
            gc.fillText("Right", width - 30, height - 5);
        } else {
            gc.fillText("Left", width - 25, height - 5);
        }

        WritableImage image = new WritableImage(width, height);
        canvas.snapshot(null, image);

        return image;
    }

    // Renamed from updateVersesList to updateSubItemList
    private void updateSubItemList(Projectable item) {
        ObservableList<SubItemDisplayItem> subItems = FXCollections.observableArrayList();
        ProjectionController proj = projectionControllerForStageControls();

        if (item != null) {
            ProjectionOutputConfig selectedOutput = selectedProjectionOutput();
            Theme selectedTheme = selectedOutput == null ? currentActiveTheme : availableThemes.stream()
                    .filter(theme -> Objects.equals(theme.getId(), selectedOutput.getThemeId()))
                    .findFirst().orElse(currentActiveTheme);
            double fontSize = selectedTheme == null ? PREVIEW_FONT_SIZE : selectedTheme.getFontSize();
            boolean showTitleFirstSlide = proj != null && proj.getCurrentProjectedItem() == item
                    ? proj.isSongTitleFirstSlideEnabled(item)
                    : item instanceof Song && selectedTheme != null && selectedTheme.isShowTitleAsFirstSlide();
            List<String> paginatedContent = proj != null && proj.getCurrentProjectedItem() == item
                    ? proj.getCurrentProjectedItemPages() : null;
            if (paginatedContent == null || paginatedContent.isEmpty()) {
                try {
                    if (item instanceof Prayer prayer) {
                        paginatedContent = prayer.paginateForDimensions(fontSize, 1600, 900);
                    } else {
                        int count = item.getSubItemCount(fontSize, 1600, 900);
                        List<String> generatedPages = new java.util.ArrayList<>();
                        for (int index = 0; index < count; index++) {
                            generatedPages.add(item.getSubItemContent(index, fontSize, 1600, 900));
                        }
                        paginatedContent = generatedPages;
                    }
                } catch (Exception e) {
                    AppLogger.log("MainController: Could not create sub-item list for '" + item.getTitle() + "': " + e.getMessage());
                }
            }

            if (showTitleFirstSlide) {
                subItems.add(new SubItemDisplayItem(0, "Title", item.getTitle()));
            }

            if (paginatedContent != null && !paginatedContent.isEmpty()) {
                for (int i = 0; i < paginatedContent.size(); i++) {
                    int position = showTitleFirstSlide ? i + 1 : i;
                    String label = item.getSubItemLabel(i); // Use the item's label logic
                    String contentPreview = paginatedContent.get(i);
                    if ("__TITLE_SLIDE__".equals(contentPreview)) {
                        continue;
                    }
                    subItems.add(new SubItemDisplayItem(position, label, contentPreview));
                }
            } else if (!showTitleFirstSlide) {
                AppLogger.log("MainController: No paginated content available from ProjectionController for sub-item list.");
                // Fallback to showing a single item if no pages are generated
                subItems.add(new SubItemDisplayItem(0, item.getSubItemLabel(0), item.getFullContent()));
            } else {
                subItems.add(new SubItemDisplayItem(0, "Title", item.getTitle()));
            }
        }

        if (currentSubItemList != null) { // Added null check
            currentSubItemList.setItems(subItems);

            // Set custom cell factory to display sub-item labels with preview
            currentSubItemList.setCellFactory(lv -> new ListCell<SubItemDisplayItem>() {
                @Override
                protected void updateItem(SubItemDisplayItem displayItem, boolean empty) {
                    super.updateItem(displayItem, empty);
                    if (empty || displayItem == null) {
                        setText(null);
                    } else {
                        // For PPT items, only show the label (without path preview)
                        if (item instanceof PptItem) {
                            setText(displayItem.label);
                        } else {
                            // For other items, add null check for content before calling length()
                            String preview = (displayItem.content != null && displayItem.content.length() > 30) ?
                                    displayItem.content.substring(0, 30) + "..." : (displayItem.content != null ? displayItem.content : "");
                            setText(displayItem.label + ": " + preview);
                        }
                    }
                }
            });

            // Double-click handler to jump to sub-item
            currentSubItemList.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2) {
                    SubItemDisplayItem selected = currentSubItemList.getSelectionModel().getSelectedItem();
                    if (selected != null) {
                        setCurrentSubItemIndex(selected.position);
                        showCurrentItem();
                    }
                }
            });
        } else if (currentSubItemList == null) {
            AppLogger.log("MainController: currentSubItemList is null, cannot update sub-item list.");
        }
    }

    // Helper class to display sub-item information (generalized from VerseDisplayItem)
    private static class SubItemDisplayItem {
        int position;
        String label;
        String content;

        SubItemDisplayItem(int position, String label, String content) {
            this.position = position;
            this.label = label;
            this.content = content;
        }
    }

    private void openPrayerEditor(Prayer prayer) {
        PrayerEditorDialog dialog = new PrayerEditorDialog(prayer);
        dialog.showAndWait().ifPresent(result -> {
            dbService.savePrayer(result);           // â† Save to DB
            loadPrayers();                          // Refresh list
            AppLogger.log("Prayer saved: " + result.getTitle());
        });
    }

    private void loadPrayers() {
        allPrayers.setAll(dbService.loadAllPrayers());
        refreshPrayerCategoryFilter();
        prayerList.refresh(); // Explicitly refresh the ListView
    }

    /**
     * Updates the window title to show the currently loaded service file name.
     */
    private void updateWindowTitle() {
        if (scene != null && scene.getWindow() instanceof javafx.stage.Stage) {
            javafx.stage.Stage stage = (javafx.stage.Stage) scene.getWindow();
            if (currentServiceFile != null) {
                stage.setTitle("PraiseView - " + currentServiceFile.getName());
            } else if (currentCloudServiceName != null) {
                stage.setTitle("PraiseView - Cloud: " + currentCloudServiceName);
            } else {
                stage.setTitle("PraiseView");
            }
        }
    }

    @FXML
    private void showAbout() {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("About PraiseView");
        alert.setHeaderText("PraiseView " + com.praiseview.util.VersionUtil.getVersion());
        
        String content = """
                Modern JavaFX alternative to OpenLP for church projection.
                
                A free and open-source worship projection software built for churches and worship services.
                
                âœ¨ Current Features:
                â€¢ Multi-monitor full-screen projection
                â€¢ Song, Prayer & Announcement management
                â€¢ Service planner
                â€¢ Custom themes (colors, fonts, backgrounds, logos)
                â€¢ Media support (Images, Videos, PPT, Background videos)
                â€¢ Live preview + navigation controls
                â€¢ Mobile App Companion (remote control)
                
                ðŸ›£ï¸ Future Plans / Roadmap:
                â€¢ AI Helper for automatic slide advancement
                â€¢ Improved PowerPoint integration (thumbnails + live control)
                â€¢ Text input for Specific Languages
                
                Made by - Jason Fernandes
                For any issues to be raised, whatsapp at +919969965966
                """;
    
        alert.setContentText(content);
        alert.getDialogPane().setMinWidth(520);
        alert.getDialogPane().setMinHeight(440);
     
        ButtonType githubButton = new ButtonType("Visit GitHub");
     
        alert.showAndWait().ifPresent(response -> {
            if (response == githubButton) {
                PraiseViewApp.getStaticHostServices().showDocument("https://github.com/jasonfernandes420/PraiseView");
            }
        });
    }

    @FXML
    private void reportAnIssue() {
        Path logFile = AppLogger.getLogFilePath();
        String fullPath = logFile == null ? "The log file path is unavailable."
                : logFile.toAbsolutePath().toString();

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Report an Issue");
        dialog.setHeaderText("Save only the log entries for the dates you need");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        Label instructions = new Label("Choose a date range, save a smaller log file, then attach it to an email to fernandes.jason120@gmail.com. The default is today.");
        instructions.setWrapText(true);
        TextField pathField = new TextField(fullPath);
        pathField.setEditable(false);
        pathField.setFocusTraversable(false);
        Button copyPathButton = new Button("Copy Log Path");
        copyPathButton.setOnAction(event -> {
            ClipboardContent clipboardContent = new ClipboardContent();
            clipboardContent.putString(fullPath);
            Clipboard.getSystemClipboard().setContent(clipboardContent);
            copyPathButton.setText("Path Copied");
        });
        DatePicker fromDate = new DatePicker(LocalDate.now());
        DatePicker toDate = new DatePicker(LocalDate.now());
        Button saveRangeButton = new Button("Save Selected Log");
        Label exportStatus = new Label();
        saveRangeButton.setOnAction(event -> {
            if (logFile == null || !Files.isRegularFile(logFile)) {
                exportStatus.setText("The log file could not be found.");
                return;
            }
            LocalDate start = fromDate.getValue();
            LocalDate end = toDate.getValue();
            if (start == null || end == null || end.isBefore(start)) {
                exportStatus.setText("Choose a valid date range. The end date must be on or after the start date.");
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Save PraiseView Log for Selected Dates");
            chooser.setInitialFileName("praiseviewLog-" + start + "-" + end + ".log");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Log files", "*.log"));
            Window owner = scene == null ? null : scene.getWindow();
            File destination = owner == null ? chooser.showSaveDialog(null) : chooser.showSaveDialog(owner);
            if (destination == null) return;
            try {
                int count = exportLogRange(logFile, destination.toPath(), start, end);
                exportStatus.setText(count == 0 ? "No log entries were found for those dates. An empty file was saved."
                        : "Saved " + count + " log entries to " + destination.getAbsolutePath());
            } catch (IOException e) {
                exportStatus.setText("Could not save the selected log: " + e.getMessage());
            }
        });
        GridPane range = new GridPane();
        range.setHgap(10);
        range.setVgap(8);
        range.addRow(0, new Label("From:"), fromDate, new Label("Through:"), toDate);
        HBox actions = new HBox(8, saveRangeButton, copyPathButton);
        VBox content = new VBox(10, instructions, range, actions, exportStatus,
                new Label("Full log path (for troubleshooting):"), pathField);
        content.setPrefWidth(520);
        dialog.getDialogPane().setContent(content);
        if (scene != null && scene.getWindow() != null) dialog.initOwner(scene.getWindow());
        dialog.showAndWait();
    }

    private static int exportLogRange(Path source, Path destination, LocalDate start, LocalDate end) throws IOException {
        if (source.toAbsolutePath().normalize().equals(destination.toAbsolutePath().normalize())) {
            throw new IOException("Choose a different file name so the original log is not replaced.");
        }
        LocalDateTime from = start.atStartOfDay();
        LocalDateTime until = end.plusDays(1).atStartOfDay();
        DateTimeFormatter logTimestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        int exported = 0;
        try (var reader = Files.newBufferedReader(source, StandardCharsets.UTF_8);
             var writer = Files.newBufferedWriter(destination, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.length() < 21 || line.charAt(0) != '[' || line.charAt(20) != ']') continue;
                try {
                    LocalDateTime timestamp = LocalDateTime.parse(line.substring(1, 20), logTimestamp);
                    if (!timestamp.isBefore(from) && timestamp.isBefore(until)) {
                        writer.write(line);
                        writer.newLine();
                        exported++;
                    }
                } catch (RuntimeException malformedTimestamp) {
                    // Ignore lines that are not standard PraiseView log entries.
                }
            }
        }
        return exported;
    }
     
    @FXML
    private void showDocumentation() {
        try {
            HelpDialog helpDialog = new HelpDialog();
            helpDialog.show();
        } catch (Exception e) {
            AppLogger.log("Failed to open help documentation: " + e.getMessage());
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Error");
            alert.setHeaderText("Failed to Load Documentation");
            alert.setContentText("Could not load the documentation: " + e.getMessage());
            alert.show();
        }
    }

    @FXML
    private void checkForApplicationUpdate() {
        AppLogger.log("MainController: Checking for application updates...");
        if (updateService != null) {
            updateService.checkForUpdate(true); // Pass true to show message even if no update
        } else {
            AppLogger.log("MainController: UpdateService not initialized.");
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Update Error");
            alert.setHeaderText(null);
            alert.setContentText("Update service is not available. Please restart the application.");
            alert.showAndWait();
        }
    }

    @FXML
    private void handleConnectPhone() {
        try {
            PhoneRemoteServer remoteServer = PhoneRemoteServer.start(this);
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/praiseview/view/connect-phone-view.fxml"));
            VBox root = loader.load();
            ConnectPhoneController controller = loader.getController();

            String ipAddress = PhoneRemoteServer.findLocalIpAddress();
            int port = remoteServer.getPort();
            AppLogger.log("Remote control QR address: ws://" + ipAddress + ":" + port + PhoneRemoteServer.PATH);

            controller.setConnectionDetails(ipAddress, port);

            Stage stage = new Stage();
            stage.setTitle("Connect Phone via QR Code");
            stage.setScene(new javafx.scene.Scene(root));
            stage.initOwner(scene.getWindow());
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setResizable(true);
            Rectangle2D visualBounds = Screen.getPrimary().getVisualBounds();
            stage.setWidth(Math.min(460, visualBounds.getWidth() * 0.9));
            stage.setHeight(Math.min(560, visualBounds.getHeight() * 0.9));
            stage.setMinWidth(Math.min(360, visualBounds.getWidth() * 0.75));
            stage.setMinHeight(Math.min(420, visualBounds.getHeight() * 0.75));
            stage.setOnHidden(event -> controller.dispose());
            stage.showAndWait();

        } catch (IOException e) {
            AppLogger.log("Error opening Connect Phone dialog: " + e.getMessage());
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Error");
            alert.setHeaderText("Could not open Connect Phone dialog");
            alert.setContentText("An error occurred while loading the connection dialog: " + e.getMessage());
            alert.showAndWait();
        }
    }

    @FXML
    private void pairPhoneVideoSource() {
        ProjectionOutputConfig selected = selectedProjectionOutput();
        if (selected == null || selected.getMode() != ProjectionOutputConfig.Mode.BROWSER_VIDEO
                || selected.getSourceType() != ProjectionOutputConfig.SourceType.COMPANION_PHONE) return;
        try {
            PhoneRemoteServer remoteServer = PhoneRemoteServer.start(this);
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/praiseview/view/connect-phone-view.fxml"));
            VBox root = loader.load();
            ConnectPhoneController controller = loader.getController();
            controller.setConnectionDetails(PhoneRemoteServer.findLocalIpAddress(), remoteServer.getPort(), selected.getId());

            Stage stage = new Stage();
            stage.setTitle("Pair Phone Camera · " + selected.getName());
            stage.setScene(new javafx.scene.Scene(root));
            stage.initOwner(scene.getWindow());
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setResizable(true);
            stage.setWidth(380);
            stage.setHeight(440);
            stage.setOnHidden(event -> controller.dispose());
            stage.showAndWait();
        } catch (IOException e) {
            AppLogger.log("Could not open phone camera pairing dialog: " + e.getMessage());
            showProjectionMessage(Alert.AlertType.ERROR, "The phone camera pairing view could not be opened.");
        }
    }

    private void applyResponsiveDialogSize(Dialog<?> dialog, double preferredWidth, double preferredHeight,
                                           double minWidth, double minHeight) {
        Rectangle2D visualBounds = Screen.getPrimary().getVisualBounds();
        DialogPane pane = dialog.getDialogPane();
        pane.setPrefSize(
                Math.min(preferredWidth, visualBounds.getWidth() * 0.9),
                Math.min(preferredHeight, visualBounds.getHeight() * 0.9)
        );
        pane.setMinSize(
                Math.min(minWidth, visualBounds.getWidth() * 0.75),
                Math.min(minHeight, visualBounds.getHeight() * 0.75)
        );
    }

    private void debugBackgroundImage() {
        System.out.println("=== DEBUG BACKGROUND ===");
        System.out.println("currentActiveTheme: " + (currentActiveTheme != null ? currentActiveTheme.getName() : "null"));
        if (currentActiveTheme != null) {
            System.out.println("Background Image Path: " + currentActiveTheme.getBackgroundImagePath());
        }
        System.out.println("liveThemeBackgroundImageView visible: " + liveThemeBackgroundImageView.isVisible());
        System.out.println("liveThemeBackgroundImageView image: " + (liveThemeBackgroundImageView.getImage() != null));
        System.out.println("livePreviewPane width/height: " + livePreviewPane.getWidth() + " x " + livePreviewPane.getHeight());
        System.out.println("=========================");
    }

}
