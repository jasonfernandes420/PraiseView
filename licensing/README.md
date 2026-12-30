# PraiseView Licensing Service

This guide is for setting up the licensing service for the first time. It assumes you have never used Cloudflare Workers or GitHub Apps. Complete the steps in order. Do not put real license codes, private keys, or access tokens in this public PraiseView repository.

The service has three parts:

1. A **private GitHub repository** holds parish license records.
2. A **Cloudflare Worker** receives activation/check requests and reads the private registry.
3. A **Cloudflare D1 database** remembers which computers occupy each parish's installation slots.

The Worker source and the Java application are separate. Nothing in this guide deploys the Java app.

## Before you start

You need:

- A GitHub account that can create private repositories.
- A Cloudflare account. The free plan is sufficient for initial setup.
- A computer with Node.js 20 or newer installed. Node.js includes npm.
- A terminal opened in this `licensing` folder.

If using PowerShell from the project root, enter:

```powershell
cd licensing
```

Check that Node.js and npm are available:

```powershell
node --version
npm --version
```

## Part A: Create the private GitHub registry

1. In GitHub, click **New repository**.
2. Name it something like `praiseview-license-registry`.
3. Select **Private**, then create the repository. Do not make this repository public: its license records are confidential.
4. In the new repository, choose **Add file → Create new file**.
5. Name the file `licenses.json` and paste this starter content:

```json
{
  "schemaVersion": 1,
  "parishes": []
}
```

6. Commit the file to the repository's default branch.
7. Record the repository owner and repository name. For `https://github.com/acme/praiseview-license-registry`, the owner is `acme` and the repository name is `praiseview-license-registry`.

### Add a parish record later

Each parish gets a unique 16-character code shown as four groups, for example `ABCD-EFGH-JKLM-NPQR`. Codes use a cryptographically secure random generator and omit easily confused characters (`0`, `1`, `I`, and `O`). This gives 80 bits of randomness. Only the normalized SHA-256 hash goes in the registry; the original code is shown once and given privately to the parish.

Generate a code and its exact registry hash from this folder:

```powershell
node .\scripts\generate-license.mjs
```

The output has two lines: give the **License code** privately to the parish and copy only **Registry codeHash** into that parish's record. The hash is calculated after removing the hyphens and uppercasing the code. PraiseView accepts the grouped code and normalizes it the same way.

Add a record inside the `parishes` array, separated from neighboring records by commas:

```json
{
  "id": "parish-001",
  "name": "Example Parish",
  "codeHash": "64_LOWERCASE_OR_UPPERCASE_HEX_CHARACTERS",
  "status": "active",
  "installationLimit": 5,
  "features": ["browser-video-projection", "streaming"],
  "createdAt": "2026-12-22T00:00:00Z"
}
```

`id` must be unique and stable. Set `installationLimit` to 5 initially; increase that number for a parish that buys more installations. Use `status: "revoked"` to stop future activations and check-ins for a code. The example hash is only a placeholder and must be replaced.

## Part B: Give the Worker read-only access to GitHub

The Worker needs a GitHub App identity so it can read `licenses.json` from the private repository. Do not create a personal access token for the app and do not paste credentials into source files.

1. In GitHub, open **Settings → Developer settings → GitHub Apps → New GitHub App**.
2. Enter a name such as `PraiseView License Reader` and a homepage URL for the PraiseView project.
3. For **Webhook**, clear **Active**. The Worker does not need incoming webhooks.
4. Under **Repository permissions**, set **Contents** to **Read-only**. Leave other repository permissions at **No access**.
5. Create the app. On its settings page, copy the **App ID**.
6. Under **Private keys**, choose **Generate a private key**. GitHub downloads a `.pem` file. Keep it private; do not commit or send it in chat.
7. Under **Install App**, install the app on your account and select **Only select repositories**. Select only the private license-registry repository.
8. Open the installation page URL. Its final number is the **Installation ID**. Record that number.

You now have three values for Cloudflare secrets: App ID, Installation ID, and the contents of the downloaded PEM file.

## Part C: Create the Cloudflare Worker and D1 database

1. Sign in to the Cloudflare dashboard.
2. Open **Workers & Pages** and create a Worker named `praiseview-licensing`. You can deploy the source from Wrangler in Part D; creating it now ensures the account is ready.
3. Open **Storage & databases → D1 SQL Database** and create a database named `praiseview-licensing`.
4. Copy the D1 **Database ID** shown in its details.
5. In this project, copy `wrangler.toml` to `wrangler.toml`.
6. Edit `wrangler.toml`:
   - Replace `REPLACE_WITH_OWNER` with the GitHub registry owner.
   - Replace `REPLACE_WITH_PRIVATE_REGISTRY_REPO` with the registry repository name.
   - Replace `REPLACE_AFTER_DATABASE_CREATE` with the D1 Database ID.
   - Keep the registry path as `licenses.json` unless you chose a different file name.

`wrangler.toml` is local configuration. Do not add secrets to it. It is ignored by Git if you add it to `.gitignore`; until then, do not commit it.

## Part D: Install tools and create the D1 tables

From the `licensing` folder, run:

```powershell
npm install
npx wrangler login
npm run db:migrate:local
```

If you already ran `npm install` and it stopped with an `ETARGET` error for `@cloudflare/workers-types`, the version pin has been corrected in this project. Run `npm install` again from the `licensing` folder.

## Test the Worker locally

Local testing uses Wrangler's local D1 database. It does **not** use or consume installation slots in the live Cloudflare D1 database. The Worker still reads the private GitHub registry, so use a dedicated test parish and test license code if possible.

1. In the `licensing` folder, create a file named `.dev.vars`. This file is ignored by Git. Add your local values in this format, replacing each placeholder with the value you already configured as a Cloudflare secret:

```dotenv
GITHUB_APP_ID="your GitHub App ID"
GITHUB_APP_INSTALLATION_ID="your GitHub App installation ID"
GITHUB_APP_PRIVATE_KEY="-----BEGIN RSA PRIVATE KEY-----
paste the rest of the PEM here, keeping its original line breaks
-----END RSA PRIVATE KEY-----"
LICENSE_SIGNING_PRIVATE_JWK='{"kty":"OKP","crv":"Ed25519","x":"...","d":"..."}'
```

Use the exact complete PEM and private JWK. Keep `.dev.vars` on your computer; never commit or share it. If the PEM uses a different BEGIN/END label, preserve the labels from your file.

2. Create the tables in the local D1 database:

```powershell
npm run db:migrate:local
```

3. Start the local Worker:

```powershell
npm run dev
```

Leave that terminal open. Wrangler normally shows a local address such as `http://localhost:8787`.

4. Open a second PowerShell window and check the health endpoint:

```powershell
Invoke-RestMethod http://localhost:8787/health
```

It should show `ok: true`.

5. Activate a test installation. Use the test parish's code from the private registry. This request writes only to local D1:

```powershell
$licenseCode = Read-Host "Enter the test license code"
$installationId = [guid]::NewGuid().ToString()
$body = @{ licenseCode = $licenseCode; installationId = $installationId; installationName = "Local test" } | ConvertTo-Json -Compress
$activation = Invoke-RestMethod -Method Post -Uri http://localhost:8787/v1/license/activate -ContentType "application/json" -Body $body
$receipt = $activation.receipt
$activation
```

The response should include a `receipt` string. Don’t share that response; it is a signed license receipt.

6. Check the same installation:

```powershell
$body = @{ receipt = $receipt } | ConvertTo-Json -Compress
Invoke-RestMethod -Method Post -Uri http://localhost:8787/v1/license/check -ContentType "application/json" -Body $body
```

7. Release the local test slot when finished:

```powershell
$body = @{ receipt = $receipt } | ConvertTo-Json -Compress
Invoke-RestMethod -Method Post -Uri http://localhost:8787/v1/license/release -ContentType "application/json" -Body $body
```

For an invalid-code check, repeat activation with a deliberately incorrect code; it should return HTTP 403. Do not use `npm run db:migrate:remote` for these tests, because that changes the live Cloudflare database.

The browser sign-in connects Wrangler to your Cloudflare account. The local migration creates tables only in Wrangler's local development database. **Before testing activation in the deployed app**, create the tables in the real Cloudflare database:

```powershell
npm run db:migrate:remote
```

This migration only creates tables and indexes using `CREATE TABLE IF NOT EXISTS`; it is safe to rerun. It does not erase parish records. Then redeploy the Worker if its source has changed:

```powershell
npm run deploy
```

## Part E: Create the signing key

The Worker signs license receipts with an Ed25519 private key. PraiseView verifies those receipts with the matching public key. Generate the pair on your computer; do not use a website or share the private half.

1. Open PowerShell in the `licensing` folder.
2. Check Node.js is available:

```powershell
node --version
```

3. Run this command. It creates a fresh pair and prints the two JWK values:

```powershell
node -e "const {generateKeyPairSync}=require('node:crypto'); const k=generateKeyPairSync('ed25519'); console.log('PRIVATE JWK (keep secret; paste into Cloudflare in Part F):'); console.log(JSON.stringify(k.privateKey.export({format:'jwk'}))); console.log('PUBLIC JWK (save for the PraiseView app later):'); console.log(JSON.stringify(k.publicKey.export({format:'jwk'})));"
```

4. The **private JWK** is the JSON line with both `x` and `d` fields. Copy it into a password manager or another secure place temporarily; you will paste it into the Wrangler prompt in Part F. Never add it to a project file or commit it.
5. The **public JWK** is the JSON line with only the `x` field (plus `kty` and `crv`). It is embedded in PraiseView to verify receipts; it is okay to share the public JWK with app code because it cannot sign receipts.
6. Do not reuse a key that has been pasted into chat, an issue, or a public repository. Generate a fresh one if that happens.

## Part F: Add secrets and deploy

Run each command from the `licensing` folder. Wrangler prompts for the secret value; paste it into the prompt. The value is not written in the command itself.

```powershell
npx wrangler secret put GITHUB_APP_ID
npx wrangler secret put GITHUB_APP_INSTALLATION_ID
npx wrangler secret put GITHUB_APP_PRIVATE_KEY
npx wrangler secret put LICENSE_SIGNING_PRIVATE_JWK
```

For `GITHUB_APP_PRIVATE_KEY`, prefer piping the original file into Wrangler. This avoids multiline paste problems in PowerShell. Replace the path with the actual downloaded filename:

```powershell
$pemPath = Join-Path $env:USERPROFILE "Downloads\your-github-app-key.pem"
Get-Content -Raw -LiteralPath $pemPath | .\node_modules\.bin\wrangler.cmd secret put GITHUB_APP_PRIVATE_KEY
```

Wrangler should report `Success! Uploaded secret GITHUB_APP_PRIVATE_KEY`. The original file must end with its PEM `END` line; don’t add characters. For `LICENSE_SIGNING_PRIVATE_JWK`, paste the complete private JWK JSON on one line when Wrangler prompts.

To check the downloaded PEM file locally before entering it, run this command with the path to the `.pem` file:

```powershell
node .\scripts\check-github-key.mjs "$env:USERPROFILE\Downloads\your-github-app-key.pem"
```

It reports only whether Node can parse the file as an RSA private key; it never prints key contents. This checks the downloaded file, not the secret already stored in Cloudflare.

Then deploy:

```powershell
npm run deploy
```

Wrangler prints the Worker URL, usually ending in `.workers.dev`. Record it. PraiseView uses this Worker for license checks and parish library sync.

## Part G: Check the deployment

1. Open `<your-worker-url>/health` in a browser. It should return `{"ok":true}`.
2. Do not test activation until at least one parish record with a real code hash has been added to the private registry.
3. Confirm the Worker can read the registry by testing activation with a temporary test parish and test code. The expected successful response contains a signed `receipt` value.
4. Try an incorrect code in `XXXX-XXXX-XXXX-XXXX` format; it should return an `invalid_license` error.
5. Activate five different installation IDs for a parish limited to five. A sixth should return `installation_limit_reached`.
6. Release one test installation and confirm another can activate.
7. Remove test records and release test installations after the check.

Do not paste real license codes or receipts into public issues, source code, or logs.

## Changing a parish's installation allowance

1. Open `licenses.json` in the private GitHub registry.
2. Find the parish record.
3. Change only that record's `installationLimit`, for example from `5` to `8`.
4. Commit the change.
5. The next Worker request reads the latest registry, and newly activated computers can use the added slots. Existing installation records remain active.

## Deploy library sync and parish cloud services

Library sync and parish cloud services use the existing D1 database; no R2 bucket or R2 subscription is required. From the `licensing` folder, apply all D1 migrations and deploy the Worker:

```powershell
npm run db:migrate:remote
npm run deploy
```

The D1 migrations add a parish change log, cloud service metadata, and chunked image storage while keeping existing tables and records. The Worker runs a daily cleanup that deletes cloud services and their images 45 days after the most recent save. On Cloudflare's Workers Free plan, D1 has a 500 MB per-database limit and a 2,000,000-byte maximum row size. PraiseView stores images in 1 MB chunks to stay below the row limit, caps each service at 25 MiB of images, each image at 20 MiB, and the service snapshot at 1.5 MB. Free-tier requests stop if daily D1 limits are exceeded; the service does not require upgrading to R2 or a paid storage product.

With a valid parish license, PraiseView saves Songs and Prayers locally first, then tries to upload each change immediately. On the first sync for a parish, it pulls the parish library and queues any remaining local Songs and Prayers for upload. If the computer is offline or the Worker is unavailable, the local change stays saved and queued for retry. The app retries queued changes periodically and pulls parish changes at launch when a week has passed; **Sync Library** requests an immediate upload and download. Unlicensed computers can still edit their local libraries; cloud sync stays disabled.

Simultaneous edits to one item are detected by revision. The local copy is kept and that item is not overwritten silently. A conflict resolution screen is not yet available; contact the administrator to reconcile that item before continuing. Other library edits remain usable locally.

### Share a service between licensed computers

Use **File > Save to Parish Cloud...** to create a parish-shared copy. When the current service was opened from the cloud, this command updates that cloud copy. **File > Open Parish Cloud Service...** lists unexpired services for the parish on the current license. A service can contain up to 64 image files, with a 20 MiB per-image limit and 25 MiB total image limit; its service snapshot can be up to 1.5 MB. Images are backed up and restored into the local PraiseView data folder. Video, audio, and PowerPoint files remain local file references and are not backed up.

Cloud service revisions prevent one computer from silently overwriting a service that another computer has changed. Reload the latest cloud copy before editing and saving after a conflict. The phone remote remains a local connection to the presenting computer; it receives the current service list from that host.

## API reference

### Push local library changes

`POST /v1/library/push` accepts a signed receipt and one versioned Song or Prayer change, including deletion tombstones. Repeated mutation IDs are idempotent.

### Pull parish library changes

`POST /v1/library/pull` accepts a signed receipt and a numeric change cursor. The Worker returns up to 100 changes per page.

### Parish cloud services

`POST /v1/services/list` lists unexpired services for the receipt's parish. `POST /v1/services/get` returns a service snapshot and image manifest. Image uploads and downloads are authenticated against the same receipt. `POST /v1/services/save` commits a snapshot using an expected revision; image files must be uploaded first. Service records expire 45 days after their last save.

### Activate a computer

`POST /v1/license/activate`

```json
{"licenseCode":"PV-...","installationId":"random-stable-install-id","installationName":"Choir laptop"}
```

The app generates one random UUID per installation and keeps it locally. It must not use a hardware fingerprint.

### Check an existing computer

`POST /v1/license/check`

```json
{"receipt":"eyJ...signed-receipt..."}
```

### Release a replaced computer

`POST /v1/license/release`

```json
{"receipt":"eyJ...signed-receipt..."}
```

The signed receipt identifies the parish and installation, so PraiseView does not need to save the original license code after activation.

## What is implemented

The service implements activation, check-in, slot release, signed receipts, parish library push/pull, and local offline queueing. GitHub registry content is fetched for license activation/check requests so changes take effect on the next license request.

## Customer library sync test

Use two computers activated with the same test parish. Apply the remote migration and deploy the updated Worker first.

1. On computer A, add a test Song and a test Prayer. Confirm they appear locally immediately. PraiseView attempts to upload each one.
2. On computer B, click **Sync Library**. Confirm the new Song and Prayer appear locally.
3. Disconnect computer A from the internet, add another test Song, and confirm it is still available locally.
4. Reconnect computer A and save another library item or click **Sync Library**. Confirm the pending offline item uploads. On computer B, click **Sync Library** and confirm it arrives.
5. On an unlicensed computer, add and delete a local test item. Confirm local editing works and the header says sync requires a parish license.
6. Edit the same item on both licensed computers before syncing either copy. Confirm local content remains available and PraiseView reports that the versions need review.
7. On computer A, add an image to a test service and choose **File > Save to Parish Cloud...**. On computer B, choose **File > Open Parish Cloud Service...** and confirm the service and image load. Confirm video, audio, and PowerPoint entries are not uploaded.

The current app detects concurrent edits and keeps local data, but does not yet provide a screen to choose which version wins. Use separate test item IDs for ordinary sync checks and reserve the final conflict step for a test parish.

## PraiseView customer test

After deploying the updated Worker and building/running the updated PraiseView app, choose **Enter License** in the main window's upper-right menu row and enter the parish code. PraiseView creates a stable installation ID, activates online, verifies the signed receipt with its embedded public key, and stores only that receipt locally. The header changes to **Licensed** after activation. Reopen the app to confirm the status persists. To test another computer, use a different test installation; the sixth activation should be rejected when the parish allowance is five. Do not use production slots for a sixth-installation test.
