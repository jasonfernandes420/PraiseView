package com.praiseview.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.praiseview.model.Prayer;
import com.praiseview.model.Song;
import com.praiseview.model.TextSlide;
import com.praiseview.model.Verse;
import com.praiseview.util.AppLogger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class DatabaseService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private volatile Runnable libraryChangeListener = () -> {};
    private volatile boolean librarySyncEnabled;

    public record PendingLibraryChange(long id, String itemType, String itemId, String payload, boolean deleted,
                                       int baseRevision, String mutationId) {}

    private static final String DB_FILE_NAME = "praiseview.db";
    private static String DB_URL;
    private final ConnectionProvider connectionProvider;

    public DatabaseService() {
        initializeDbPath();
        connectionProvider = () -> DriverManager.getConnection(DB_URL);
        createTables();
    }

    /** Constructor for isolated tests and alternative database providers. */
    DatabaseService(ConnectionProvider connectionProvider) {
        this.connectionProvider = connectionProvider;
        createTables();
    }

    @FunctionalInterface
    interface ConnectionProvider {
        Connection getConnection() throws SQLException;
    }

    private Connection getConnection() throws SQLException {
        return connectionProvider.getConnection();
    }

    private void initializeDbPath() {
        try {
            // Get user's home directory
            String userHome = System.getProperty("user.home");
            // Construct path to AppData/Local (Windows specific, but generally works cross-platform for app data)
            Path appDataDir = Paths.get(userHome, "AppData", "Local", "PraiseView");

            // Create the directory if it doesn't exist
            if (!Files.exists(appDataDir)) {
                Files.createDirectories(appDataDir);
                AppLogger.log("Created application data directory: " + appDataDir.toAbsolutePath());
            }

            // Construct the full database URL
            Path dbPath = appDataDir.resolve(DB_FILE_NAME);
            DB_URL = "jdbc:sqlite:" + dbPath.toAbsolutePath().toString();
            AppLogger.log("Database URL: " + DB_URL);

        } catch (Exception e) {
            AppLogger.log("Error initializing database path: " + e.getMessage());
            e.printStackTrace();
            // Fallback to current directory if app data path fails
            DB_URL = "jdbc:sqlite:" + DB_FILE_NAME;
            AppLogger.log("Falling back to current directory for database: " + DB_URL);
        }
    }

    private void createTables() {
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            // Updated songs table with all columns
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS songs (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    language TEXT,
                    category TEXT,
                    author TEXT,
                    composer TEXT,
                    copyright TEXT,
                    verse_order TEXT
                )""");

            stmt.execute("""
                CREATE TABLE IF NOT EXISTS verses (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    song_id TEXT,
                    label TEXT,
                    content TEXT,
                    type TEXT,
                    position INTEGER,
                    FOREIGN KEY(song_id) REFERENCES songs(id) ON DELETE CASCADE
                )"""); // Added ON DELETE CASCADE

            stmt.execute("""
            CREATE TABLE IF NOT EXISTS prayers (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                content TEXT,
                category TEXT
            )""");

            // New table for texts
            stmt.execute("""
            CREATE TABLE IF NOT EXISTS texts (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                body TEXT
            )""");

            stmt.execute("CREATE TABLE IF NOT EXISTS library_sync_state (item_type TEXT NOT NULL, item_id TEXT NOT NULL, remote_revision INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(item_type,item_id))");
            stmt.execute("CREATE TABLE IF NOT EXISTS library_sync_outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, item_type TEXT NOT NULL, item_id TEXT NOT NULL, payload_json TEXT NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, base_revision INTEGER NOT NULL, mutation_id TEXT NOT NULL UNIQUE, created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            stmt.execute("CREATE TABLE IF NOT EXISTS library_sync_cursor (id INTEGER PRIMARY KEY CHECK(id=1), cursor INTEGER NOT NULL DEFAULT 0, last_pull_at TEXT, parish_id TEXT)");
            try { stmt.execute("ALTER TABLE library_sync_cursor ADD COLUMN parish_id TEXT"); } catch (SQLException alreadyAdded) { /* Existing database already has this column. */ }
            stmt.execute("INSERT OR IGNORE INTO library_sync_cursor (id,cursor) VALUES (1,0)");

            AppLogger.log("Database tables created or already exist.");

        } catch (Exception e) {
            AppLogger.log("Error creating database tables: " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void saveSong(Song song) {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false); // Start transaction

            // Convert verseOrder to comma-separated string
            String verseOrderStr = song.getVerseOrder().isEmpty() ? "" : 
                String.join(",", song.getVerseOrder().stream().map(String::valueOf).toArray(String[]::new));
            AppLogger.log("Saving song: " + song.getTitle() + " with verse order: " + verseOrderStr +"song category:"+song.getCategory());
            // Save song
            String songSql = """
                INSERT OR REPLACE INTO songs (id, title, language, category, author, composer, copyright, verse_order)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""";

            try (PreparedStatement pstmt = conn.prepareStatement(songSql)) {
                pstmt.setString(1, song.getId());
                pstmt.setString(2, song.getTitle());
                pstmt.setString(3, song.getLanguage());
                pstmt.setString(4, song.getCategory());
                pstmt.setString(5, song.getAuthor());
                pstmt.setString(6, song.getComposer());
                pstmt.setString(7, song.getCopyright() != null ? song.getCopyright() : "");
                pstmt.setString(8, verseOrderStr);
                pstmt.executeUpdate();
            }

            // Delete existing verses for this song before inserting new ones
            try (PreparedStatement pstmt = conn.prepareStatement("DELETE FROM verses WHERE song_id = ?")) {
                pstmt.setString(1, song.getId());
                pstmt.executeUpdate();
            }

            // Save new verses
            String verseSql = "INSERT INTO verses (song_id, label, content, type, position) VALUES (?, ?, ?, ?, ?)";
            try (PreparedStatement pstmt = conn.prepareStatement(verseSql)) {
                for (int i = 0; i < song.getVerses().size(); i++) {
                    Verse v = song.getVerses().get(i);
                    pstmt.setString(1, song.getId());
                    pstmt.setString(2, v.getLabel());
                    pstmt.setString(3, v.getContent());
                    pstmt.setString(4, v.getType().name());
                    pstmt.setInt(5, i);
                    pstmt.executeUpdate();
                }
            }
            conn.commit(); // Commit transaction
            AppLogger.log("Song saved: " + song.getTitle());
            queueLibraryChange("song", song.getId(), JSON.writeValueAsString(song), false);

        } catch (Exception e) {
            AppLogger.log("Error saving song " + song.getTitle() + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    public List<Song> loadAllSongs() {
        List<Song> songs = new ArrayList<>();
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            ResultSet rs = stmt.executeQuery("SELECT * FROM songs ORDER BY title");
            while (rs.next()) {
                Song song = new Song();
                song.setId(rs.getString("id"));
                song.setTitle(rs.getString("title"));
                song.setLanguage(rs.getString("language"));
                song.setCategory(rs.getString("category"));
                song.setAuthor(rs.getString("author"));
                song.setComposer(rs.getString("composer"));
                song.setCopyright(rs.getString("copyright")); // Ensure copyright is loaded
                
                // Load verses for this song
                List<Verse> verses = new ArrayList<>();
                try (Statement verseStmt = conn.createStatement()) {
                    ResultSet verseRs = verseStmt.executeQuery(
                        "SELECT label, content, type, position FROM verses WHERE song_id = '" + song.getId() + "' ORDER BY position");
                    while (verseRs.next()) {
                        Verse verse = new Verse(
                            verseRs.getString("label"),
                            verseRs.getString("content"),
                            Verse.VerseType.valueOf(verseRs.getString("type"))
                        );
                        verses.add(verse);
                    }
                }
                song.setVerses(verses);
                
                // Load verse order
                String verseOrderStr = rs.getString("verse_order");
                if (verseOrderStr != null && !verseOrderStr.isEmpty()) {
                    List<Integer> verseOrder = new ArrayList<>();
                    for (String num : verseOrderStr.split(",")) {
                        try {
                            verseOrder.add(Integer.parseInt(num));
                        } catch (NumberFormatException e) {
                            AppLogger.log("Invalid number in verse_order for song " + song.getTitle() + ": " + num);
                        }
                    }
                    song.getVerseOrder().clear();
                    song.getVerseOrder().addAll(verseOrder);
                }
                
                songs.add(song);
            }
            AppLogger.log("Loaded " + songs.size() + " songs from database.");
        } catch (Exception e) {
            AppLogger.log("Error loading all songs: " + e.getMessage());
            e.printStackTrace();
        }
        return songs;
    }

    public void savePrayer(Prayer prayer) {
        try (Connection conn = getConnection()) {
            String sql = """
            INSERT OR REPLACE INTO prayers (id, title, content, category)
            VALUES (?, ?, ?, ?)""";

            try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, prayer.getId());
                pstmt.setString(2, prayer.getTitle());
                pstmt.setString(3, prayer.getContent());
                pstmt.setString(4, prayer.getCategory());
                pstmt.executeUpdate();
            }
            AppLogger.log("Prayer saved: " + prayer.getTitle());
            queueLibraryChange("prayer", prayer.getId(), JSON.writeValueAsString(prayer), false);
        } catch (Exception e) {
            AppLogger.log("Error saving prayer " + prayer.getTitle() + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    public List<Prayer> loadAllPrayers() {
        List<Prayer> prayers = new ArrayList<>();
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            ResultSet rs = stmt.executeQuery("SELECT * FROM prayers ORDER BY title");
            while (rs.next()) {
                Prayer p = new Prayer();
                p.setId(rs.getString("id"));
                p.setTitle(rs.getString("title"));
                p.setContent(rs.getString("content"));
                p.setCategory(rs.getString("category"));
                prayers.add(p);
            }
            AppLogger.log("Loaded " + prayers.size() + " prayers from database.");
        } catch (Exception e) {
            AppLogger.log("Error loading all prayers: " + e.getMessage());
            e.printStackTrace();
        }
        return prayers;
    }

    public void saveText(TextSlide text) {
        try (Connection conn = getConnection()) {
            String sql = """
            INSERT OR REPLACE INTO texts (id, title, body)
            VALUES (?, ?, ?)""";

            try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, text.getId());
                pstmt.setString(2, text.getTitle());
                pstmt.setString(3, text.getContent());
                pstmt.executeUpdate();
            }
            AppLogger.log("Text saved: " + text.getTitle());
        } catch (Exception e) {
            AppLogger.log("Error saving text " + text.getTitle() + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    public List<TextSlide> loadAllTexts() {
        List<TextSlide> texts = new ArrayList<>();
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            ResultSet rs = stmt.executeQuery("SELECT * FROM texts ORDER BY title");
            while (rs.next()) {
                TextSlide t = new TextSlide();
                t.setId(rs.getString("id"));
                t.setTitle(rs.getString("title"));
                t.setContent(rs.getString("body"));
                texts.add(t);
            }
            AppLogger.log("Loaded " + texts.size() + " texts from database.");
        } catch (Exception e) {
            AppLogger.log("Error loading all texts: " + e.getMessage());
            e.printStackTrace();
        }
        return texts;
    }

    public void deleteSong(String songId) {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false); // Start transaction

            // Delete associated verses (ON DELETE CASCADE in table definition handles this automatically)
            // try (PreparedStatement pstmt = conn.prepareStatement("DELETE FROM verses WHERE song_id = ?")) {
            //     pstmt.setString(1, songId);
            //     pstmt.executeUpdate();
            // }

            // Delete the song
            try (PreparedStatement pstmt = conn.prepareStatement("DELETE FROM songs WHERE id = ?")) {
                pstmt.setString(1, songId);
                pstmt.executeUpdate();
            }
            conn.commit(); // Commit transaction
            queueLibraryChange("song", songId, "{}", true);
            AppLogger.log("Song deleted: " + songId);
        } catch (Exception e) {
            AppLogger.log("Error deleting song " + songId + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void deletePrayer(String prayerId) {
        try (Connection conn = getConnection()) {
            try (PreparedStatement pstmt = conn.prepareStatement("DELETE FROM prayers WHERE id = ?")) {
                pstmt.setString(1, prayerId);
                pstmt.executeUpdate();
            }
            queueLibraryChange("prayer", prayerId, "{}", true);
            AppLogger.log("Prayer deleted: " + prayerId);
        } catch (Exception e) {
            AppLogger.log("Error deleting prayer " + prayerId + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void deleteText(String textId) {
        try (Connection conn = getConnection()) {
            try (PreparedStatement pstmt = conn.prepareStatement("DELETE FROM texts WHERE id = ?")) {
                pstmt.setString(1, textId);
                pstmt.executeUpdate();
            }
            AppLogger.log("Text deleted: " + textId);
        } catch (Exception e) {
            AppLogger.log("Error deleting text " + textId + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void setLibraryChangeListener(Runnable listener) { libraryChangeListener = listener == null ? () -> {} : listener; }

    private void queueLibraryChange(String type, String id, String payload, boolean deleted) {
        if (!librarySyncEnabled || librarySyncSuppressed.get()) return;
        try (Connection conn = getConnection()) {
            int base;
            try (PreparedStatement q = conn.prepareStatement("SELECT COALESCE((SELECT remote_revision FROM library_sync_state WHERE item_type=? AND item_id=?),0) + (SELECT COUNT(*) FROM library_sync_outbox WHERE item_type=? AND item_id=?)")) {
                q.setString(1,type); q.setString(2,id); q.setString(3,type); q.setString(4,id);
                try (ResultSet rs=q.executeQuery()) { base=rs.next()?rs.getInt(1):0; }
            }
            try (PreparedStatement p=conn.prepareStatement("INSERT INTO library_sync_outbox(item_type,item_id,payload_json,deleted,base_revision,mutation_id) VALUES(?,?,?,?,?,?)")) {
                p.setString(1,type); p.setString(2,id); p.setString(3,payload); p.setInt(4,deleted?1:0); p.setInt(5,base); p.setString(6,UUID.randomUUID().toString()); p.executeUpdate();
            }
            libraryChangeListener.run();
        } catch (Exception e) { AppLogger.log("Library sync queueing failed; local save was kept: " + e.getMessage()); }
    }

    public List<PendingLibraryChange> pendingLibraryChanges(int limit) {
        List<PendingLibraryChange> result=new ArrayList<>();
        try (Connection c=getConnection(); PreparedStatement p=c.prepareStatement("SELECT id,item_type,item_id,payload_json,deleted,base_revision,mutation_id FROM library_sync_outbox ORDER BY id LIMIT ?")) {
            p.setInt(1,limit); try(ResultSet rs=p.executeQuery()){ while(rs.next()) result.add(new PendingLibraryChange(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getInt(5)!=0,rs.getInt(6),rs.getString(7))); }
        } catch(Exception e){AppLogger.log("Could not read library sync queue: "+e.getMessage());}
        return result;
    }

    public int pendingLibraryChangeCount() { return pendingLibraryChanges(Integer.MAX_VALUE).size(); }

    public void acknowledgeLibraryChange(PendingLibraryChange change, int revision) {
        try(Connection c=getConnection()) {
            c.setAutoCommit(false);
            try(PreparedStatement p=c.prepareStatement("INSERT INTO library_sync_state(item_type,item_id,remote_revision) VALUES(?,?,?) ON CONFLICT(item_type,item_id) DO UPDATE SET remote_revision=excluded.remote_revision")) {p.setString(1,change.itemType());p.setString(2,change.itemId());p.setInt(3,revision);p.executeUpdate();}
            try(PreparedStatement p=c.prepareStatement("DELETE FROM library_sync_outbox WHERE id=?")){p.setLong(1,change.id());p.executeUpdate();}
            try(PreparedStatement p=c.prepareStatement("UPDATE library_sync_outbox SET base_revision=? WHERE item_type=? AND item_id=? AND id=(SELECT MIN(id) FROM library_sync_outbox WHERE item_type=? AND item_id=?)")){p.setInt(1,revision);p.setString(2,change.itemType());p.setString(3,change.itemId());p.setString(4,change.itemType());p.setString(5,change.itemId());p.executeUpdate();}
            c.commit();
        }catch(Exception e){AppLogger.log("Could not acknowledge library sync: "+e.getMessage());}
    }

    public long librarySyncCursor() { try(Connection c=getConnection();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT cursor FROM library_sync_cursor WHERE id=1")){return r.next()?r.getLong(1):0;}catch(Exception e){return 0;} }
    public void prepareLibrarySyncForParish(String parishId) {
        if(parishId==null||parishId.isBlank()) return;
        try(Connection c=getConnection()) {
            c.setAutoCommit(false);
            String current=null;
            try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT parish_id FROM library_sync_cursor WHERE id=1")){if(r.next())current=r.getString(1);}
            if(current!=null&&!current.equals(parishId)) {
                try(Statement s=c.createStatement()){s.executeUpdate("DELETE FROM library_sync_outbox");s.executeUpdate("DELETE FROM library_sync_state");}
            }
            try(PreparedStatement p=c.prepareStatement("UPDATE library_sync_cursor SET parish_id=?,cursor=CASE WHEN parish_id IS NULL OR parish_id=? THEN cursor ELSE 0 END,last_pull_at=CASE WHEN parish_id IS NULL OR parish_id=? THEN last_pull_at ELSE NULL END WHERE id=1")){p.setString(1,parishId);p.setString(2,parishId);p.setString(3,parishId);p.executeUpdate();}
            c.commit();
        }catch(Exception e){AppLogger.log("Could not prepare library sync for parish: "+e.getMessage());}
    }
    public long librarySyncLastPullMillis() { try(Connection c=getConnection();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT last_pull_at FROM library_sync_cursor WHERE id=1")){if(!r.next()||r.getString(1)==null)return 0;return java.sql.Timestamp.valueOf(r.getString(1)).getTime();}catch(Exception e){return 0;} }
    public void setLibrarySyncCursor(long cursor) { try(Connection c=getConnection();PreparedStatement p=c.prepareStatement("UPDATE library_sync_cursor SET cursor=?,last_pull_at=CURRENT_TIMESTAMP WHERE id=1")){p.setLong(1,cursor);p.executeUpdate();}catch(Exception e){AppLogger.log("Could not save library sync cursor: "+e.getMessage());} }

    public void applyRemoteChange(String type,String id,String payload,boolean deleted,int revision) throws Exception {
        if(deleted) { if("song".equals(type)) deleteSongLocally(id); else deletePrayerLocally(id); }
        else if("song".equals(type)) saveSongLocally(JSON.readValue(payload,Song.class));
        else if("prayer".equals(type)) savePrayerLocally(JSON.readValue(payload,Prayer.class));
        try(Connection c=getConnection();PreparedStatement p=c.prepareStatement("INSERT INTO library_sync_state(item_type,item_id,remote_revision) VALUES(?,?,?) ON CONFLICT(item_type,item_id) DO UPDATE SET remote_revision=excluded.remote_revision")){p.setString(1,type);p.setString(2,id);p.setInt(3,revision);p.executeUpdate();}
    }

    public void setLibrarySyncEnabled(boolean enabled) { librarySyncEnabled=enabled; }
    public boolean hasPendingLibraryChange(String type,String id) { try(Connection c=getConnection();PreparedStatement p=c.prepareStatement("SELECT 1 FROM library_sync_outbox WHERE item_type=? AND item_id=? LIMIT 1")){p.setString(1,type);p.setString(2,id);try(ResultSet r=p.executeQuery()){return r.next();}}catch(Exception e){return false;} }
    public boolean hasLibrarySyncState(String type,String id) { try(Connection c=getConnection();PreparedStatement p=c.prepareStatement("SELECT 1 FROM library_sync_state WHERE item_type=? AND item_id=? LIMIT 1")){p.setString(1,type);p.setString(2,id);try(ResultSet r=p.executeQuery()){return r.next();}}catch(Exception e){return false;} }
    public void queueUnsyncedLibraryItems() {
        if(!librarySyncEnabled) return;
        try {
            for(Song song:loadAllSongs()) if(!hasLibrarySyncState("song",song.getId())&&!hasPendingLibraryChange("song",song.getId())) queueLibraryChange("song",song.getId(),JSON.writeValueAsString(song),false);
            for(Prayer prayer:loadAllPrayers()) if(!hasLibrarySyncState("prayer",prayer.getId())&&!hasPendingLibraryChange("prayer",prayer.getId())) queueLibraryChange("prayer",prayer.getId(),JSON.writeValueAsString(prayer),false);
        } catch(Exception e) { AppLogger.log("Could not queue existing parish library items: "+e.getMessage()); }
    }
    private void saveSongLocally(Song song) throws Exception { boolean old=librarySyncSuppressed.get(); librarySyncSuppressed.set(true); try { saveSong(song); } finally {librarySyncSuppressed.set(old);} }
    private void savePrayerLocally(Prayer prayer) throws Exception { boolean old=librarySyncSuppressed.get(); librarySyncSuppressed.set(true); try { savePrayer(prayer); } finally {librarySyncSuppressed.set(old);} }
    private void deleteSongLocally(String id) throws Exception { boolean old=librarySyncSuppressed.get(); librarySyncSuppressed.set(true); try { deleteSong(id); } finally {librarySyncSuppressed.set(old);} }
    private void deletePrayerLocally(String id) throws Exception { boolean old=librarySyncSuppressed.get(); librarySyncSuppressed.set(true); try { deletePrayer(id); } finally {librarySyncSuppressed.set(old);} }
    private final ThreadLocal<Boolean> librarySyncSuppressed = ThreadLocal.withInitial(() -> false);
}
