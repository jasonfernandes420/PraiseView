import { describe, expect, it } from "vitest";
import { createPrivateKey, generateKeyPairSync } from "node:crypto";
import { githubPrivateKeyDer } from "../src/index";

describe("GitHub App PEM parsing", () => {
  it("converts a normal RSA PRIVATE KEY PEM to importable PKCS#8", () => {
    const pair = generateKeyPairSync("rsa", { modulusLength: 2048 });
    const pem = pair.privateKey.export({ format: "pem", type: "pkcs1" }).toString();
    const der = githubPrivateKeyDer(pem);
    const imported = createPrivateKey({ key: Buffer.from(der), format: "der", type: "pkcs8" });
    expect(imported.asymmetricKeyType).toBe("rsa");
  });

  it("accepts PEM whose line breaks were stored as literal backslash-n", () => {
    const pair = generateKeyPairSync("rsa", { modulusLength: 2048 });
    const pem = pair.privateKey.export({ format: "pem", type: "pkcs1" }).toString();
    const escapedNewlines = pem.replace(/\r?\n/g, "\\n");
    const der = githubPrivateKeyDer(escapedNewlines);
    expect(createPrivateKey({ key: Buffer.from(der), format: "der", type: "pkcs8" }).asymmetricKeyType).toBe("rsa");
  });

  it("accepts PKCS#8 PRIVATE KEY PEM unchanged", () => {
    const pair = generateKeyPairSync("rsa", { modulusLength: 2048 });
    const pem = pair.privateKey.export({ format: "pem", type: "pkcs8" }).toString();
    const der = githubPrivateKeyDer(pem);
    expect(createPrivateKey({ key: Buffer.from(der), format: "der", type: "pkcs8" }).asymmetricKeyType).toBe("rsa");
  });
});
