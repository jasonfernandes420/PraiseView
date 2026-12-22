package com.praiseview.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.praiseview.db.DatabaseService;
import com.praiseview.util.AppLogger;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Offline-first parish library sync. Local database writes are never dependent on this service. */
public final class LibrarySyncService {
    private static final long WEEK_MS = 7L * 24 * 60 * 60 * 1000;
    private static final long RETRY_INTERVAL_MS = 30L * 60 * 1000;
    private final DatabaseService database;
    private final LicenseService license;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> { Thread t=new Thread(r,"praiseview-library-sync"); t.setDaemon(true); return t; });
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile long lastAutomaticAttemptMillis;
    private volatile Consumer<String> statusListener = ignored -> {};

    public LibrarySyncService(DatabaseService database, LicenseService license) { this.database=database; this.license=license; }
    public void setStatusListener(Consumer<String> listener) { statusListener=listener==null?ignored->{}:listener; }
    public void onLocalChange() { database.setLibrarySyncEnabled(license.status().permitsLicensedFeatures()); if(database.pendingLibraryChangeCount()>0) uploadPending(); }
    public void syncIfWeeklyDue() {
        database.setLibrarySyncEnabled(license.status().permitsLicensedFeatures());
        if(!license.status().permitsLicensedFeatures()) { status("Sync available with a parish license"); return; }
        if(System.currentTimeMillis()-database.librarySyncLastPullMillis() >= WEEK_MS) syncNow();
        else if(database.pendingLibraryChangeCount()>0 && System.currentTimeMillis()-lastAutomaticAttemptMillis>=RETRY_INTERVAL_MS) uploadPending();
    }
    public void syncNow() {
        if(!license.status().permitsLicensedFeatures()) { status("Sync available with a parish license"); return; }
        database.setLibrarySyncEnabled(true);
        submit(true);
    }
    private void uploadPending() { if(license.status().permitsLicensedFeatures()) submit(false); }
    private void submit(boolean pull) {
        if(!running.compareAndSet(false,true)) return;
        lastAutomaticAttemptMillis=System.currentTimeMillis();
        status("Syncing library…");
        CompletableFuture.runAsync(() -> {
            try {
                if(pull) pullPages();
                database.queueUnsyncedLibraryItems();
                Set<String> blockedItems=new HashSet<>();
                boolean conflict=false;
                while(true) {
                    java.util.LinkedHashMap<String,DatabaseService.PendingLibraryChange> batch=new java.util.LinkedHashMap<>();
                    for(DatabaseService.PendingLibraryChange item:database.pendingLibraryChanges(500)) {
                        String key=item.itemType()+":"+item.itemId();
                        if(!blockedItems.contains(key)) batch.putIfAbsent(key,item);
                    }
                    if(batch.isEmpty()) break;
                    for(var entry:batch.entrySet()) {
                        DatabaseService.PendingLibraryChange change=entry.getValue();
                        try {
                            JsonNode response=license.pushLibraryChange(change.itemType(),change.itemId(),change.payload(),change.deleted(),change.baseRevision(),change.mutationId());
                            database.acknowledgeLibraryChange(change,response.path("revision").asInt(change.baseRevision()+1));
                        } catch(Exception e) {
                            if(e.getMessage()!=null && e.getMessage().contains("Another computer has a newer version")) { blockedItems.add(entry.getKey()); conflict=true; }
                            else throw e;
                        }
                    }
                }
                int pending=database.pendingLibraryChangeCount();
                status(conflict?"Some items changed on another computer · local copies kept":pending==0?"Library synced":"Saved locally · "+pending+" change(s) waiting to sync");
            } catch(Exception e) {
                AppLogger.log("Library sync deferred; local library remains available: "+e.getMessage());
                status("Saved locally · sync will retry when connected");
            } finally { running.set(false); }
        },executor);
    }
    private void pullPages() throws Exception {
        boolean more=true;
        boolean conflictSeen=false;
        while(more) {
            JsonNode page=license.pullLibraryChanges(database.librarySyncCursor());
            JsonNode changes=page.path("changes");
            for(JsonNode change:changes) {
                String type=change.path("itemType").asText(), id=change.path("itemId").asText();
                if(database.hasPendingLibraryChange(type,id)) {
                    conflictSeen=true;
                    database.setLibrarySyncCursor(change.path("cursor").asLong());
                    continue;
                }
                database.applyRemoteChange(type,id,change.path("payload").asText("{}"),change.path("deleted").asBoolean(),change.path("revision").asInt());
                database.setLibrarySyncCursor(change.path("cursor").asLong());
            }
            more=page.path("hasMore").asBoolean(false);
            if(changes.isEmpty()) { database.setLibrarySyncCursor(page.path("nextCursor").asLong(database.librarySyncCursor())); break; }
        }
        if(conflictSeen) status("Some items changed on another computer · local copies kept");
    }
    private void status(String message) { statusListener.accept(message); }
}
