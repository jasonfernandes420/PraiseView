export interface Env {
  DB: D1Database;
  GITHUB_OWNER: string;
  GITHUB_REPO: string;
  GITHUB_REGISTRY_PATH: string;
  GITHUB_APP_ID?: string;
  GITHUB_APP_INSTALLATION_ID?: string;
  GITHUB_APP_PRIVATE_KEY?: string;
  REGISTRY_READ_TOKEN?: string;
  REGISTRY_CACHE_SECONDS?: string;
  RECEIPT_ISSUER: string;
  LICENSE_SIGNING_PRIVATE_JWK: string;
}

type Parish = {
  id: string;
  name: string;
  codeHash: string;
  status: "active" | "revoked";
  installationLimit: number;
  features?: string[];
};

type Registry = { schemaVersion: number; parishes: Parish[] };
type ServiceImage = { sha256: string; name: string; size: number; contentType: string };
type CloudServiceRow = {
  parish_id: string;
  service_id: string;
  name: string;
  revision: number;
  revision_id: string;
  snapshot_json: string;
  manifest_json: string;
  created_at: string;
  updated_at: string;
  expires_at: string;
};
type ReceiptPayload = {
  iss: string;
  sub: string;
  parishId: string;
  parishName: string;
  installationId: string;
  features: string[];
  status: "active";
  checkedAt: string;
  nextCheckAt: string;
  graceUntil: string;
};

const encoder = new TextEncoder();
const CHECK_INTERVAL_MS = 30 * 24 * 60 * 60 * 1000;
const GRACE_PERIOD_MS = 30 * 24 * 60 * 60 * 1000;
const DEFAULT_FEATURES = ["browser-video-projection", "streaming"];
const SERVICE_RETENTION_DAYS = 45;
const MAX_SERVICE_IMAGES = 64;
const MAX_IMAGE_BYTES = 20 * 1024 * 1024;
const IMAGE_CHUNK_BYTES = 1_000_000;
const MAX_SERVICE_IMAGE_BYTES = 25 * 1024 * 1024;
const MAX_SERVICE_SNAPSHOT_BYTES = 1_500_000;

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") return json({ ok: true });
    if (request.method === "OPTIONS") return json({ ok: true });
    if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);

    try {
      if (url.pathname === "/v1/license/activate") return await activate(request, env);
      if (url.pathname === "/v1/license/check") return await check(request, env);
      if (url.pathname === "/v1/license/release") return await release(request, env);
      if (url.pathname === "/v1/library/push") return await pushLibraryChange(request, env);
      if (url.pathname === "/v1/library/pull") return await pullLibraryChanges(request, env);
      if (url.pathname === "/v1/services/list") return await listCloudServices(request, env);
      if (url.pathname === "/v1/services/save") return await saveCloudService(request, env);
      if (url.pathname === "/v1/services/get") return await getCloudService(request, env);
      if (url.pathname === "/v1/services/image/download") return await downloadServiceImage(request, env);
      if (url.pathname.startsWith("/v1/services/image/upload/")) return await uploadServiceImage(request, env, url);
      return json({ error: "not_found" }, 404);
    } catch (error) {
      const message = error instanceof Error ? error.message : "unknown error";
      const diagnostic = failureCategory(message);
      console.error("License request failed", diagnostic, message);
      return json({ error: "service_unavailable", diagnostic }, 503);
    }
  },
  async scheduled(_controller: ScheduledController, env: Env): Promise<void> {
    await purgeExpiredCloudServices(env);
  },
};

async function activate(request: Request, env: Env): Promise<Response> {
  const body = await readBody(request);
  if (!body) return json({ error: "invalid_request" }, 400);
  const { licenseCode, installationId, installationName = "" } = body;
  if (!validCode(licenseCode) || !validId(installationId) || !validName(installationName)) {
    return json({ error: "invalid_request" }, 400);
  }
  const parish = await findParish(env, licenseCode);
  if (!parish || parish.status !== "active") return json({ error: "invalid_license" }, 403);
  const now = new Date().toISOString();
  const existing = await env.DB.prepare(
    "SELECT released_at FROM installations WHERE parish_id = ? AND installation_id = ?",
  ).bind(parish.id, installationId).first<{ released_at: string | null }>();
  if (existing?.released_at) return json({ error: "installation_released" }, 409);
  if (!existing) {
    const result = await env.DB.prepare(
      "INSERT INTO installations (parish_id, installation_id, installation_name, activated_at, last_checked_at) " +
      "SELECT ?, ?, ?, ?, ? WHERE (SELECT COUNT(*) FROM installations WHERE parish_id = ? AND released_at IS NULL) < ? " +
      "ON CONFLICT(parish_id, installation_id) DO NOTHING",
    ).bind(parish.id, installationId, installationName, now, now, parish.id, parish.installationLimit).run();
    if ((result.meta.changes ?? 0) === 0) {
      const afterRace = await env.DB.prepare(
        "SELECT released_at FROM installations WHERE parish_id = ? AND installation_id = ?",
      ).bind(parish.id, installationId).first<{ released_at: string | null }>();
      if (afterRace?.released_at) return json({ error: "installation_released" }, 409);
      if (!afterRace) return json({ error: "installation_limit_reached", installationLimit: parish.installationLimit }, 409);
    }
  } else {
    await env.DB.prepare(
      "UPDATE installations SET installation_name = ?, last_checked_at = ? WHERE parish_id = ? AND installation_id = ?",
    ).bind(installationName, now, parish.id, installationId).run();
  }
  return json({ receipt: await issueReceipt(env, parish, installationId, now) });
}

function failureCategory(message: string): string {
  const lower = message.toLowerCase();
  if (lower.includes("github app configuration missing")) return "github_app_config_missing";
  if (lower.includes("not a complete pem key")) return "github_app_pem_missing_header_or_footer";
  if (lower.includes("pem body is not valid base64") || lower.includes("atob() called with invalid base64")) return "github_app_pem_invalid_base64";
  if (lower.includes("unsupported github app private key pem type")) return "github_app_pem_unsupported_type";
  if (lower.includes("github app pem could not be imported")) return "github_app_pem_invalid_der";
  if (lower.includes("private key") || lower.includes("pem")) return "github_app_private_key_invalid";
  if (lower.includes("github token request returned")) return "github_app_auth_failed";
  if (lower.includes("registry read returned") || lower.includes("invalid registry document") || lower.includes("invalid parish registry record")) return "registry_read_failed";
  if (lower.includes("registry configuration missing")) return "registry_config_missing";
  if (lower.includes("no such table") || lower.includes("no table named")) return "remote_database_migration_missing";
  if (lower.includes("license_signing_private_jwk") || lower.includes("ed25519") || lower.includes("signing")) return "license_signing_key_invalid";
  return "worker_internal_error";
}

async function check(request: Request, env: Env): Promise<Response> {
  const body = await readBody(request);
  if (!body) return json({ error: "invalid_request" }, 400);
  const prior = await verifyReceipt(env, body.receipt);
  if (!prior) return json({ error: "invalid_receipt" }, 403);
  const installationId = prior.installationId;
  const registry = await loadRegistry(env);
  const parish = registry.parishes.find((candidate) => candidate.id === prior.parishId);
  if (!parish || parish.status !== "active") return json({ error: "invalid_license" }, 403);
  const now = new Date().toISOString();
  const result = await env.DB.prepare(
    "UPDATE installations SET last_checked_at = ? WHERE parish_id = ? AND installation_id = ? AND released_at IS NULL",
  ).bind(now, parish.id, installationId).run();
  if ((result.meta.changes ?? 0) === 0) return json({ error: "installation_not_active" }, 403);
  return json({ receipt: await issueReceipt(env, parish, installationId, now) });
}

async function release(request: Request, env: Env): Promise<Response> {
  const body = await readBody(request);
  if (!body) return json({ error: "invalid_request" }, 400);
  const prior = await verifyReceipt(env, body.receipt);
  if (!prior) return json({ error: "invalid_receipt" }, 403);
  const installationId = prior.installationId;
  const registry = await loadRegistry(env);
  const parish = registry.parishes.find((candidate) => candidate.id === prior.parishId);
  if (!parish || parish.status !== "active") return json({ error: "invalid_license" }, 403);
  const now = new Date().toISOString();
  const result = await env.DB.prepare(
    "UPDATE installations SET released_at = ? WHERE parish_id = ? AND installation_id = ? AND released_at IS NULL",
  ).bind(now, parish.id, installationId).run();
  if ((result.meta.changes ?? 0) === 0) return json({ error: "installation_not_active" }, 404);
  return json({ released: true, parishId: parish.id, remainingSlots: await remainingSlots(env, parish) });
}

async function activeReceipt(token: unknown, env: Env): Promise<ReceiptPayload | Response> {
  if (typeof token !== "string") return json({ error: "invalid_request" }, 400);
  const receipt = await verifyReceipt(env, token);
  if (!receipt) return json({ error: "invalid_receipt" }, 403);
  if (!receipt.graceUntil || Date.parse(receipt.graceUntil) < Date.now()) return json({ error: "invalid_receipt" }, 403);
  const installation = await env.DB.prepare(
    "SELECT released_at FROM installations WHERE parish_id = ? AND installation_id = ?",
  ).bind(receipt.parishId, receipt.installationId).first<{ released_at: string | null }>();
  if (!installation || installation.released_at) return json({ error: "installation_not_active" }, 403);
  return receipt;
}

async function pushLibraryChange(request: Request, env: Env): Promise<Response> {
  const body = await request.json().catch(() => null) as Record<string, unknown> | null;
  if (!body || typeof body.receipt !== "string" || !body.change || typeof body.change !== "object") return json({ error: "invalid_request" }, 400);
  const auth = await activeReceipt(body.receipt, env);
  if (auth instanceof Response) return auth;
  const change = body.change as Record<string, unknown>;
  const { itemType, itemId, payload, deleted, baseRevision, mutationId } = change;
  if ((itemType !== "song" && itemType !== "prayer") || typeof itemId !== "string" || itemId.length > 160
    || typeof deleted !== "boolean" || !Number.isInteger(baseRevision) || (baseRevision as number) < 0
    || typeof mutationId !== "string" || !/^[\w-]{16,80}$/.test(mutationId)
    || (!deleted && (typeof payload !== "string" || payload.length > 200_000))) return json({ error: "invalid_change" }, 400);
  const priorMutation = await env.DB.prepare("SELECT revision, seq FROM library_changes WHERE parish_id = ? AND mutation_id = ?")
    .bind(auth.parishId, mutationId).first<{ revision: number; seq: number }>();
  if (priorMutation) return json({ accepted: true, revision: priorMutation.revision, cursor: priorMutation.seq });
  const current = await env.DB.prepare("SELECT revision FROM library_items WHERE parish_id = ? AND item_type = ? AND item_id = ?")
    .bind(auth.parishId, itemType, itemId).first<{ revision: number }>();
  const currentRevision = current?.revision ?? 0;
  if (currentRevision !== baseRevision) {
    const remote = await env.DB.prepare("SELECT payload_json, revision, deleted_at FROM library_items WHERE parish_id = ? AND item_type = ? AND item_id = ?")
      .bind(auth.parishId, itemType, itemId).first<{ payload_json: string; revision: number; deleted_at: string | null }>();
    return json({ error: "library_conflict", current: remote ? { payload: remote.payload_json, revision: remote.revision, deleted: !!remote.deleted_at } : null }, 409);
  }
  const revision = currentRevision + 1;
  const now = new Date().toISOString();
  const payloadJson = deleted ? "{}" : payload as string;
  const batch = await env.DB.batch([
    env.DB.prepare("INSERT INTO library_items (parish_id,item_type,item_id,payload_json,revision,updated_at,deleted_at,updated_by_installation,last_mutation_id) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT(parish_id,item_type,item_id) DO UPDATE SET payload_json=excluded.payload_json,revision=excluded.revision,updated_at=excluded.updated_at,deleted_at=excluded.deleted_at,updated_by_installation=excluded.updated_by_installation,last_mutation_id=excluded.last_mutation_id WHERE library_items.revision = ?")
      .bind(auth.parishId,itemType,itemId,payloadJson,revision,now,deleted ? now : null,auth.installationId,mutationId,baseRevision),
    env.DB.prepare("INSERT INTO library_changes (parish_id,item_type,item_id,payload_json,revision,deleted,updated_at,updated_by_installation,mutation_id) SELECT ?,?,?,?,?,?,?,?,? WHERE EXISTS (SELECT 1 FROM library_items WHERE parish_id=? AND item_type=? AND item_id=? AND last_mutation_id=? AND revision=?)")
      .bind(auth.parishId,itemType,itemId,payloadJson,revision,deleted ? 1 : 0,now,auth.installationId,mutationId,auth.parishId,itemType,itemId,mutationId,revision),
  ]);
  if ((batch[0]?.meta.changes ?? 0) !== 1) return json({ error: "library_conflict" }, 409);
  const stored = await env.DB.prepare("SELECT seq FROM library_changes WHERE parish_id = ? AND mutation_id = ?").bind(auth.parishId, mutationId).first<{ seq: number }>();
  return json({ accepted: true, revision, cursor: stored?.seq ?? 0 });
}

async function pullLibraryChanges(request: Request, env: Env): Promise<Response> {
  const body = await request.json().catch(() => null) as Record<string, unknown> | null;
  if (!body || typeof body.receipt !== "string" || !Number.isInteger(body.cursor) || (body.cursor as number) < 0) return json({ error: "invalid_request" }, 400);
  const auth = await activeReceipt(body.receipt, env);
  if (auth instanceof Response) return auth;
  const cursor = body.cursor as number;
  const rows = await env.DB.prepare("SELECT seq,item_type,item_id,payload_json,revision,deleted,updated_at FROM library_changes WHERE parish_id = ? AND seq > ? ORDER BY seq LIMIT 100")
    .bind(auth.parishId, cursor).all<{ seq: number; item_type: string; item_id: string; payload_json: string; revision: number; deleted: number; updated_at: string }>();
  const changes = rows.results ?? [];
  const nextCursor = changes.length ? changes[changes.length - 1].seq : cursor;
  return json({ changes: changes.map((row) => ({ cursor: row.seq, itemType: row.item_type, itemId: row.item_id, payload: row.payload_json, revision: row.revision, deleted: row.deleted === 1, updatedAt: row.updated_at })), nextCursor, hasMore: changes.length === 100 });
}

async function listCloudServices(request: Request, env: Env): Promise<Response> {
  const body = await request.json().catch(() => null) as Record<string, unknown> | null;
  if (!body || typeof body.receipt !== "string") return json({ error: "invalid_request" }, 400);
  const auth = await activeReceipt(body.receipt, env);
  if (auth instanceof Response) return auth;
  const rows = await env.DB.prepare(
    "SELECT service_id,name,revision,created_at,updated_at,expires_at FROM cloud_services WHERE parish_id = ? AND expires_at > ? ORDER BY updated_at DESC",
  ).bind(auth.parishId, new Date().toISOString()).all<Pick<CloudServiceRow, "service_id" | "name" | "revision" | "created_at" | "updated_at" | "expires_at">>();
  return json({ services: rows.results ?? [] });
}

async function uploadServiceImage(request: Request, env: Env, url: URL): Promise<Response> {
  const parts = url.pathname.split("/");
  const serviceId = parts[5] ?? "";
  const revisionId = parts[6] ?? "";
  const hash = parts[7] ?? "";
  const chunkIndex = Number(parts[8]);
  const chunkCount = Number(parts[9]);
  if (parts.length !== 10 || !validUuid(serviceId) || !validUuid(revisionId) || !/^[a-f0-9]{64}$/i.test(hash)
    || !Number.isInteger(chunkIndex) || !Number.isInteger(chunkCount) || chunkCount < 1 || chunkCount > 21
    || chunkIndex < 0 || chunkIndex >= chunkCount) {
    return json({ error: "invalid_request" }, 400);
  }
  const receipt = request.headers.get("X-PraiseView-Receipt");
  const auth = await activeReceipt(receipt, env);
  if (auth instanceof Response) return auth;
  const size = Number(request.headers.get("Content-Length") ?? "0");
  if (!request.body || !Number.isSafeInteger(size) || size < 1 || size > IMAGE_CHUNK_BYTES) return json({ error: "invalid_image_chunk" }, 400);
  const bytes = await request.arrayBuffer();
  if (bytes.byteLength !== size) return json({ error: "invalid_image_chunk" }, 400);
  await env.DB.prepare(
    "INSERT INTO cloud_service_image_chunks (parish_id,service_id,revision_id,image_sha256,chunk_index,chunk_count,chunk_data,uploaded_at) VALUES (?,?,?,?,?,?,?,?) " +
    "ON CONFLICT(parish_id,service_id,revision_id,image_sha256,chunk_index) DO UPDATE SET chunk_count=excluded.chunk_count,chunk_data=excluded.chunk_data,uploaded_at=excluded.uploaded_at",
  ).bind(auth.parishId, serviceId.toLowerCase(), revisionId.toLowerCase(), hash.toLowerCase(), chunkIndex, chunkCount,
    bytes, new Date().toISOString()).run();
  return json({ accepted: true, sha256: hash.toLowerCase(), chunkIndex, chunkCount, size });
}

async function saveCloudService(request: Request, env: Env): Promise<Response> {
  const body = await request.json().catch(() => null) as Record<string, unknown> | null;
  if (!body || typeof body.receipt !== "string" || !validUuid(body.serviceId) || !validUuid(body.revisionId)
    || typeof body.name !== "string" || !validServiceName(body.name)
    || !Number.isInteger(body.expectedRevision) || (body.expectedRevision as number) < 0
    || typeof body.snapshot !== "string" || encoder.encode(body.snapshot).byteLength > MAX_SERVICE_SNAPSHOT_BYTES
    || !Array.isArray(body.images) || body.images.length > MAX_SERVICE_IMAGES) return json({ error: "invalid_service" }, 400);
  const auth = await activeReceipt(body.receipt, env);
  if (auth instanceof Response) return auth;
  let snapshotItems: unknown;
  try { snapshotItems = JSON.parse(body.snapshot); } catch { return json({ error: "invalid_service_snapshot" }, 400); }
  if (!Array.isArray(snapshotItems)) return json({ error: "invalid_service_snapshot" }, 400);

  const images: ServiceImage[] = [];
  const seenHashes = new Set<string>();
  let totalImageBytes = 0;
  for (const candidate of body.images) {
    if (!candidate || typeof candidate !== "object") return json({ error: "invalid_image_manifest" }, 400);
    const image = candidate as Record<string, unknown>;
    if (typeof image.sha256 !== "string" || !/^[a-f0-9]{64}$/i.test(image.sha256)
      || typeof image.name !== "string" || !validImageName(image.name)
      || !Number.isSafeInteger(image.size) || (image.size as number) < 1 || (image.size as number) > MAX_IMAGE_BYTES
      || typeof image.contentType !== "string" || !image.contentType.toLowerCase().startsWith("image/")) {
      return json({ error: "invalid_image_manifest" }, 400);
    }
    const hash = image.sha256.toLowerCase();
    if (seenHashes.has(hash)) return json({ error: "invalid_image_manifest" }, 400);
    seenHashes.add(hash);
    totalImageBytes += image.size as number;
    images.push({ sha256: hash, name: image.name, size: image.size as number, contentType: image.contentType });
  }
  if (totalImageBytes > MAX_SERVICE_IMAGE_BYTES) return json({ error: "service_images_too_large" }, 413);
  const referencedHashes = new Set<string>();
  for (const item of snapshotItems) {
    if (!item || typeof item !== "object") continue;
    const content = (item as Record<string, unknown>).content;
    if (!content || typeof content !== "object") continue;
    const contentRecord = content as Record<string, unknown>;
    const filePath = contentRecord.filePath;
    if (typeof filePath !== "string" || !filePath.startsWith("praiseview-cloud-image:")) continue;
    const hash = filePath.substring("praiseview-cloud-image:".length).toLowerCase();
    if (contentRecord.mediaType !== "IMAGE" || !/^[a-f0-9]{64}$/.test(hash) || !seenHashes.has(hash)) {
      return json({ error: "invalid_service_snapshot" }, 400);
    }
    referencedHashes.add(hash);
  }
  if (referencedHashes.size !== seenHashes.size) return json({ error: "invalid_service_snapshot" }, 400);

  const serviceId = body.serviceId.toLowerCase();
  const revisionId = body.revisionId.toLowerCase();
  const expectedRevision = body.expectedRevision as number;
  const current = await env.DB.prepare(
    "SELECT parish_id,service_id,name,revision,revision_id,snapshot_json,manifest_json,created_at,updated_at,expires_at FROM cloud_services WHERE parish_id = ? AND service_id = ?",
  ).bind(auth.parishId, serviceId).first<CloudServiceRow>();
  if ((current?.revision ?? 0) !== expectedRevision) return json({ error: "service_conflict", currentRevision: current?.revision ?? 0 }, 409);

  for (const image of images) {
    const bytes = await readServiceImageChunks(env, auth.parishId, serviceId, revisionId, image);
    if (!bytes || await sha256HexBytes(bytes) !== image.sha256) {
      return json({ error: "service_image_missing", sha256: image.sha256 }, 400);
    }
  }

  const createdAt = current?.created_at ?? new Date().toISOString();
  const updatedAt = new Date().toISOString();
  const expiresAtDate = new Date(updatedAt);
  expiresAtDate.setUTCDate(expiresAtDate.getUTCDate() + SERVICE_RETENTION_DAYS);
  const expiresAt = expiresAtDate.toISOString();
  const nextRevision = expectedRevision + 1;
  const result = await env.DB.prepare(
    "INSERT INTO cloud_services (parish_id,service_id,name,revision,revision_id,snapshot_json,manifest_json,created_at,updated_at,expires_at,updated_by_installation) VALUES (?,?,?,?,?,?,?,?,?,?,?) " +
    "ON CONFLICT(parish_id,service_id) DO UPDATE SET name=excluded.name,revision=excluded.revision,revision_id=excluded.revision_id,snapshot_json=excluded.snapshot_json,manifest_json=excluded.manifest_json,updated_at=excluded.updated_at,expires_at=excluded.expires_at,updated_by_installation=excluded.updated_by_installation WHERE cloud_services.revision = ?",
  ).bind(auth.parishId, serviceId, body.name, nextRevision, revisionId, body.snapshot, JSON.stringify(images), createdAt,
    updatedAt, expiresAt, auth.installationId, expectedRevision).run();
  if ((result.meta.changes ?? 0) !== 1) {
    await deleteServiceRevision(env, auth.parishId, serviceId, revisionId);
    return json({ error: "service_conflict" }, 409);
  }

  if (current) await deleteServiceRevision(env, auth.parishId, serviceId, current.revision_id);
  return json({ serviceId, name: body.name, revision: nextRevision, createdAt, updatedAt, expiresAt });
}

async function getCloudService(request: Request, env: Env): Promise<Response> {
  const body = await request.json().catch(() => null) as Record<string, unknown> | null;
  if (!body || typeof body.receipt !== "string" || !validUuid(body.serviceId)) return json({ error: "invalid_request" }, 400);
  const auth = await activeReceipt(body.receipt, env);
  if (auth instanceof Response) return auth;
  const row = await env.DB.prepare(
    "SELECT parish_id,service_id,name,revision,revision_id,snapshot_json,manifest_json,created_at,updated_at,expires_at FROM cloud_services WHERE parish_id = ? AND service_id = ? AND expires_at > ?",
  ).bind(auth.parishId, body.serviceId.toLowerCase(), new Date().toISOString()).first<CloudServiceRow>();
  if (!row) return json({ error: "service_not_found" }, 404);
  return json({ serviceId: row.service_id, name: row.name, revision: row.revision, createdAt: row.created_at,
    updatedAt: row.updated_at, expiresAt: row.expires_at, snapshot: row.snapshot_json, images: parseImageManifest(row.manifest_json) });
}

async function downloadServiceImage(request: Request, env: Env): Promise<Response> {
  const body = await request.json().catch(() => null) as Record<string, unknown> | null;
  if (!body || typeof body.receipt !== "string" || !validUuid(body.serviceId)
    || typeof body.sha256 !== "string" || !/^[a-f0-9]{64}$/i.test(body.sha256)) return json({ error: "invalid_request" }, 400);
  const auth = await activeReceipt(body.receipt, env);
  if (auth instanceof Response) return auth;
  const requestedHash = body.sha256.toLowerCase();
  const row = await env.DB.prepare(
    "SELECT parish_id,service_id,name,revision,revision_id,snapshot_json,manifest_json,created_at,updated_at,expires_at FROM cloud_services WHERE parish_id = ? AND service_id = ? AND expires_at > ?",
  ).bind(auth.parishId, body.serviceId.toLowerCase(), new Date().toISOString()).first<CloudServiceRow>();
  if (!row) return json({ error: "service_not_found" }, 404);
  const image = parseImageManifest(row.manifest_json).find((entry) => entry.sha256 === requestedHash);
  if (!image) return json({ error: "service_image_not_found" }, 404);
  const bytes = await readServiceImageChunks(env, auth.parishId, row.service_id, row.revision_id, image);
  if (!bytes || await sha256HexBytes(bytes) !== image.sha256) return json({ error: "service_image_missing" }, 503);
  return new Response(bytes, { headers: {
    "Content-Type": image.contentType,
    "Content-Length": String(bytes.byteLength),
    "Cache-Control": "no-store",
    "X-PraiseView-SHA256": image.sha256,
    "X-PraiseView-Image-Name": encodeURIComponent(image.name),
  } });
}

async function purgeExpiredCloudServices(env: Env): Promise<void> {
  const now = new Date().toISOString();
  const rows = await env.DB.prepare(
    "SELECT parish_id,service_id,revision,revision_id FROM cloud_services WHERE expires_at <= ? ORDER BY expires_at LIMIT 200",
  ).bind(now).all<Pick<CloudServiceRow, "parish_id" | "service_id" | "revision" | "revision_id">>();
  for (const row of rows.results ?? []) {
    const result = await env.DB.prepare(
      "DELETE FROM cloud_services WHERE parish_id = ? AND service_id = ? AND revision = ? AND expires_at <= ?",
    ).bind(row.parish_id, row.service_id, row.revision, now).run();
    if ((result.meta.changes ?? 0) === 1) {
      await deleteServiceRevision(env, row.parish_id, row.service_id, row.revision_id);
    }
  }
  await env.DB.prepare(
    "DELETE FROM cloud_service_image_chunks WHERE uploaded_at < ? AND NOT EXISTS (SELECT 1 FROM cloud_services s WHERE s.parish_id = cloud_service_image_chunks.parish_id AND s.service_id = cloud_service_image_chunks.service_id AND s.revision_id = cloud_service_image_chunks.revision_id)",
  ).bind(new Date(Date.now() - 48 * 60 * 60 * 1000).toISOString()).run();
}

async function readServiceImageChunks(env: Env, parishId: string, serviceId: string, revisionId: string,
                                     image: ServiceImage): Promise<Uint8Array | null> {
  const expectedChunkCount = Math.ceil(image.size / IMAGE_CHUNK_BYTES);
  const result = await env.DB.prepare(
    "SELECT chunk_index,chunk_count,chunk_data FROM cloud_service_image_chunks WHERE parish_id = ? AND service_id = ? AND revision_id = ? AND image_sha256 = ? ORDER BY chunk_index",
  ).bind(parishId, serviceId, revisionId, image.sha256).all<{
    chunk_index: number;
    chunk_count: number;
    chunk_data: ArrayBuffer | Uint8Array;
  }>();
  const rows = result.results ?? [];
  if (rows.length !== expectedChunkCount) return null;
  const bytes = new Uint8Array(image.size);
  let offset = 0;
  for (let index = 0; index < rows.length; index++) {
    const row = rows[index];
    const chunk = row.chunk_data instanceof ArrayBuffer ? new Uint8Array(row.chunk_data) : new Uint8Array(row.chunk_data);
    const expectedLength = index === rows.length - 1 ? image.size - offset : IMAGE_CHUNK_BYTES;
    if (row.chunk_index !== index || row.chunk_count !== expectedChunkCount || chunk.length !== expectedLength) return null;
    bytes.set(chunk, offset);
    offset += chunk.length;
  }
  return offset === image.size ? bytes : null;
}

async function deleteServiceRevision(env: Env, parishId: string, serviceId: string, revisionId: string): Promise<void> {
  await env.DB.prepare("DELETE FROM cloud_service_image_chunks WHERE parish_id = ? AND service_id = ? AND revision_id = ?")
    .bind(parishId, serviceId, revisionId).run();
}

function parseImageManifest(value: string): ServiceImage[] {
  try {
    const parsed = JSON.parse(value) as unknown;
    return Array.isArray(parsed) ? parsed.filter((item): item is ServiceImage => !!item && typeof item === "object"
      && typeof (item as ServiceImage).sha256 === "string" && /^[a-f0-9]{64}$/i.test((item as ServiceImage).sha256)) : [];
  } catch { return []; }
}

function validUuid(value: unknown): value is string {
  return typeof value === "string" && /^[a-f0-9]{8}-[a-f0-9]{4}-[1-8][a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/i.test(value);
}

function validServiceName(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0 && value.length <= 160 && !/[\r\n\0]/.test(value);
}

function validImageName(value: unknown): value is string {
  return typeof value === "string" && value.length > 0 && value.length <= 240
    && !/[\\/\r\n\0]/.test(value) && value !== "." && value !== "..";
}

async function remainingSlots(env: Env, parish: Parish): Promise<number> {
  const result = await env.DB.prepare(
    "SELECT COUNT(*) AS count FROM installations WHERE parish_id = ? AND released_at IS NULL",
  ).bind(parish.id).first<{ count: number }>();
  return Math.max(0, parish.installationLimit - (result?.count ?? 0));
}

async function findParish(env: Env, code: string): Promise<Parish | null> {
  const registry = await loadRegistry(env);
  const wanted = await sha256Hex(normalizeLicenseCode(code));
  return registry.parishes.find((p) => constantTimeEqual(p.codeHash.toLowerCase(), wanted)) ?? null;
}

async function loadRegistry(env: Env): Promise<Registry> {
  const owner = env.GITHUB_OWNER;
  const repo = env.GITHUB_REPO;
  const path = env.GITHUB_REGISTRY_PATH || "licenses.json";
  if (!owner || !repo || !path) throw new Error("registry configuration missing");
  const token = env.REGISTRY_READ_TOKEN || await githubAppToken(env);
  const response = await fetch(`https://api.github.com/repos/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/contents/${path.split("/").map(encodeURIComponent).join("/")}`, {
    headers: { Authorization: `Bearer ${token}`, Accept: "application/vnd.github.raw+json", "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "PraiseView-Licensing-Worker" },
  });
  if (!response.ok) throw new Error(`registry read returned ${response.status}`);
  const registry = await response.json() as Registry;
  if (registry.schemaVersion !== 1 || !Array.isArray(registry.parishes)) throw new Error("invalid registry document");
  for (const parish of registry.parishes) {
    if (!parish.id || !parish.name || !/^[a-f0-9]{64}$/i.test(parish.codeHash) || !Number.isInteger(parish.installationLimit) || parish.installationLimit < 1 || !["active", "revoked"].includes(parish.status)) {
      throw new Error("invalid parish registry record");
    }
  }
  return registry;
}

async function githubAppToken(env: Env): Promise<string> {
  if (!env.GITHUB_APP_ID || !env.GITHUB_APP_INSTALLATION_ID || !env.GITHUB_APP_PRIVATE_KEY) throw new Error("GitHub App configuration missing");
  const now = Math.floor(Date.now() / 1000);
  const header = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const payload = b64url(JSON.stringify({ iat: now - 30, exp: now + 8 * 60, iss: env.GITHUB_APP_ID }));
  const signingInput = `${header}.${payload}`;
  const keyBytes = githubPrivateKeyDer(env.GITHUB_APP_PRIVATE_KEY);
  let key: CryptoKey;
  try {
    key = await crypto.subtle.importKey("pkcs8", keyBytes, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  } catch {
    throw new Error("GitHub App PEM could not be imported as an RSA private key");
  }
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, encoder.encode(signingInput));
  const response = await fetch(`https://api.github.com/app/installations/${encodeURIComponent(env.GITHUB_APP_INSTALLATION_ID)}/access_tokens`, {
    method: "POST", headers: { Authorization: `Bearer ${signingInput}.${b64urlBytes(new Uint8Array(signature))}`, Accept: "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28", "Content-Type": "application/json", "User-Agent": "PraiseView-Licensing-Worker" }, body: "{}",
  });
  if (!response.ok) throw new Error(`GitHub token request returned ${response.status}`);
  const result = await response.json() as { token?: string };
  if (!result.token) throw new Error("GitHub token response missing token");
  return result.token;
}

export function githubPrivateKeyDer(secret: string): Uint8Array {
  // Wrangler/dashboard secrets may preserve newlines literally as backslash-n.
  const normalized = secret.replace(/\\r\\n/g, "\n").replace(/\\n/g, "\n").replace(/\\r/g, "\n").trim();
  const match = normalized.match(/-----BEGIN ([A-Z0-9 ]+)-----([\s\S]*?)-----END \1-----/);
  if (!match) throw new Error("GitHub App private key is not a complete PEM key");
  const encoded = match[2].replace(/\s/g, "");
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(encoded) || encoded.length % 4 !== 0) {
    throw new Error("GitHub App private key PEM body is not valid base64; replace the secret with the complete downloaded PEM file");
  }
  const der = Uint8Array.from(atob(encoded), (c) => c.charCodeAt(0));
  const label = match[1];
  if (label === "PRIVATE KEY") return der; // PKCS#8
  if (label === "RSA PRIVATE KEY") return wrapPkcs1RsaAsPkcs8(der);
  throw new Error(`Unsupported GitHub App private key PEM type: ${label}`);
}

function wrapPkcs1RsaAsPkcs8(pkcs1: Uint8Array): Uint8Array {
  const algorithm = new Uint8Array([0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00]);
  const version = new Uint8Array([0x02, 0x01, 0x00]);
  const privateKey = derElement(0x04, pkcs1);
  const body = concatBytes(version, algorithm, privateKey);
  return derElement(0x30, body);
}

function derElement(tag: number, value: Uint8Array): Uint8Array {
  let length: number[];
  if (value.length < 128) length = [value.length];
  else {
    const bytes: number[] = [];
    let remaining = value.length;
    while (remaining > 0) { bytes.unshift(remaining & 0xff); remaining >>>= 8; }
    length = [0x80 | bytes.length, ...bytes];
  }
  return concatBytes(new Uint8Array([tag, ...length]), value);
}

function concatBytes(...arrays: Uint8Array[]): Uint8Array {
  const output = new Uint8Array(arrays.reduce((total, array) => total + array.length, 0));
  let offset = 0;
  for (const array of arrays) { output.set(array, offset); offset += array.length; }
  return output;
}

async function issueReceipt(env: Env, parish: Parish, installationId: string, checkedAt: string): Promise<string> {
  const checkedMs = Date.parse(checkedAt);
  const payload: ReceiptPayload = {
    iss: env.RECEIPT_ISSUER || "praiseview-licensing",
    sub: parish.id,
    parishId: parish.id,
    parishName: parish.name,
    installationId,
    features: parish.features ?? DEFAULT_FEATURES,
    status: "active",
    checkedAt,
    nextCheckAt: new Date(checkedMs + CHECK_INTERVAL_MS).toISOString(),
    graceUntil: new Date(checkedMs + CHECK_INTERVAL_MS + GRACE_PERIOD_MS).toISOString(),
  };
  const jwk = JSON.parse(env.LICENSE_SIGNING_PRIVATE_JWK) as JsonWebKey;
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "Ed25519" }, false, ["sign"]);
  const signingInput = `${b64url(JSON.stringify({ alg: "EdDSA", typ: "JWT" }))}.${b64url(JSON.stringify(payload))}`;
  const signature = await crypto.subtle.sign("Ed25519", key, encoder.encode(signingInput));
  return `${signingInput}.${b64urlBytes(new Uint8Array(signature))}`;
}

async function verifyReceipt(env: Env, token?: string): Promise<ReceiptPayload | null> {
  if (!token || token.length > 8192) return null;
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  try {
    const header = JSON.parse(new TextDecoder().decode(unb64url(parts[0]))) as { alg?: string; typ?: string };
    const payload = JSON.parse(new TextDecoder().decode(unb64url(parts[1]))) as ReceiptPayload;
    if (header.alg !== "EdDSA" || header.typ !== "JWT" || payload.iss !== (env.RECEIPT_ISSUER || "praiseview-licensing")
      || !payload.parishId || !validId(payload.installationId) || payload.status !== "active") return null;
    const privateJwk = JSON.parse(env.LICENSE_SIGNING_PRIVATE_JWK) as JsonWebKey;
    const publicJwk: JsonWebKey = { kty: privateJwk.kty, crv: privateJwk.crv, x: privateJwk.x };
    const key = await crypto.subtle.importKey("jwk", publicJwk, { name: "Ed25519" }, false, ["verify"]);
    const signature = new Uint8Array(unb64url(parts[2])).buffer as ArrayBuffer;
    const valid = await crypto.subtle.verify("Ed25519", key, signature, encoder.encode(`${parts[0]}.${parts[1]}`));
    return valid ? payload : null;
  } catch {
    return null;
  }
}

function readBody(request: Request): Promise<Record<string, string> | null> {
  return request.json().then((body: unknown) => {
    if (!body || typeof body !== "object" || Array.isArray(body)) return null;
    const value = body as Record<string, unknown>;
    if (Object.keys(value).some((key) => !["licenseCode", "installationId", "installationName", "receipt"].includes(key))) return null;
    if (Object.values(value).some((item) => typeof item !== "string")) return null;
    return value as Record<string, string>;
  }).catch(() => null);
}

function normalizeLicenseCode(value: string): string { return value.toUpperCase().replace(/[\s-]/g, ""); }
function validCode(value?: string): value is string {
  return typeof value === "string" && /^[A-Z2-9]{4}(?:-[A-Z2-9]{4}){3}$/i.test(value.trim());
}
function validId(value?: string): value is string { return typeof value === "string" && /^[a-zA-Z0-9-]{16,80}$/.test(value); }
function validName(value: string): boolean { return value.length <= 120 && !/[\r\n\0]/.test(value); }
async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(value));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
async function sha256HexBytes(value: ArrayBuffer | Uint8Array): Promise<string> {
  const bytes = value instanceof ArrayBuffer ? value : value.slice().buffer as ArrayBuffer;
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}
function b64url(value: string): string { return btoa(unescape(encodeURIComponent(value))).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_"); }
function b64urlBytes(bytes: Uint8Array): string { return btoa(String.fromCharCode(...bytes)).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_"); }
function unb64url(value: string): Uint8Array { const binary = atob(value.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(value.length / 4) * 4, "=")); return Uint8Array.from(binary, (c) => c.charCodeAt(0)); }
function json(value: unknown, status = 200): Response { return new Response(JSON.stringify(value), { status, headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "Content-Type,X-PraiseView-Receipt", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } }); }
