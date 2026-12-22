ALTER TABLE library_items ADD COLUMN last_mutation_id TEXT;

CREATE TABLE IF NOT EXISTS library_changes (
  seq INTEGER PRIMARY KEY AUTOINCREMENT,
  parish_id TEXT NOT NULL,
  item_type TEXT NOT NULL CHECK (item_type IN ('song', 'prayer')),
  item_id TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  revision INTEGER NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL,
  updated_by_installation TEXT NOT NULL,
  mutation_id TEXT NOT NULL,
  UNIQUE (parish_id, mutation_id)
);

CREATE INDEX IF NOT EXISTS idx_library_changes_parish_seq
  ON library_changes (parish_id, seq);
