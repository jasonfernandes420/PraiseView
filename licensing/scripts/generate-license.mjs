import { randomInt, createHash } from "node:crypto";

// 32 symbols avoid commonly confused characters while retaining 80 random bits.
const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const raw = Array.from({ length: 16 }, () => alphabet[randomInt(alphabet.length)]).join("");
const code = raw.match(/.{4}/g).join("-");
const codeHash = createHash("sha256").update(raw, "utf8").digest("hex");

console.log(`License code (give privately to parish): ${code}`);
console.log(`Registry codeHash (put in private licenses.json): ${codeHash}`);
