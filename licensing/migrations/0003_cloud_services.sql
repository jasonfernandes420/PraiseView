CREATE TABLE IF NOT EXISTS cloud_services (
  parish_id TEXT NOT NULL,
  service_id TEXT NOT NULL,
  name TEXT NOT NULL,
  revision INTEGER NOT NULL,
  revision_id TEXT NOT NULL,
  snapshot_json TEXT NOT NULL,
  manifest_json TEXT NOT NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  updated_by_installation TEXT NOT NULL,
  PRIMARY KEY (parish_id, service_id)
);

CREATE INDEX IF NOT EXISTS idx_cloud_services_parish_updated
  ON cloud_services (parish_id, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_cloud_services_expiry
  ON cloud_services (expires_at);

CREATE TABLE IF NOT EXISTS cloud_service_image_chunks (
  parish_id TEXT NOT NULL,
  service_id TEXT NOT NULL,
  revision_id TEXT NOT NULL,
  image_sha256 TEXT NOT NULL,
  chunk_index INTEGER NOT NULL,
  chunk_count INTEGER NOT NULL,
  chunk_data BLOB NOT NULL,
  uploaded_at TEXT NOT NULL,
  PRIMARY KEY (parish_id, service_id, revision_id, image_sha256, chunk_index)
);

CREATE INDEX IF NOT EXISTS idx_cloud_service_image_chunks_uploaded
  ON cloud_service_image_chunks (uploaded_at);
