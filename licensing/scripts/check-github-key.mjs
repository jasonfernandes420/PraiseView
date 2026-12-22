import { readFileSync } from "node:fs";
import { createPrivateKey } from "node:crypto";

const file = process.argv[2];
if (!file) {
  console.error("Usage: node .\\scripts\\check-github-key.mjs <path-to-downloaded-pem>");
  process.exit(2);
}

try {
  const key = createPrivateKey({ key: readFileSync(file, "utf8"), format: "pem" });
  if (key.type !== "private" || key.asymmetricKeyType !== "rsa") {
    console.error(`This file is a ${key.asymmetricKeyType ?? "unknown"} ${key.type} key; a GitHub App RSA private PEM is expected.`);
    process.exit(1);
  }
  console.log(`PEM file parsed successfully as an RSA private key (${key.asymmetricKeyDetails?.modulusLength ?? "unknown"}-bit).`);
  console.log("This validates the downloaded file locally. It does not inspect the secret stored in Cloudflare.");
} catch {
  console.error("Node.js could not parse this file as a PEM private key. Check that it is the complete original GitHub App .pem file.");
  process.exit(1);
}
