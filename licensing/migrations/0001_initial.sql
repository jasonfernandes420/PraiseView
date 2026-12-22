CREATE TABLE IF NOT EXISTS installations (
  parish_id TEXT NOT NULL,
  installation_id TEXT NOT NULL,
  installation_name TEXT NOT NULL DEFAULT '',
  activated_at TEXT NOT NULL,
  last_checked_at TEXT NOT NULL,
  released_at TEXT,
  PRIMARY KEY (parish_id, installation_id)
);

CREATE INDEX IF NOT EXISTS idx_installations_active
  ON installations (parish_id, released_at);

CREATE TABLE IF NOT EXISTS library_items (
  parish_id TEXT NOT NULL,
  item_type TEXT NOT NULL CHECK (item_type IN ('song', 'prayer')),
  item_id TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  revision INTEGER NOT NULL DEFAULT 1,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  updated_by_installation TEXT NOT NULL,
  PRIMARY KEY (parish_id, item_type, item_id)
);

CREATE INDEX IF NOT EXISTS idx_library_changes
  ON library_items (parish_id, updated_at);
