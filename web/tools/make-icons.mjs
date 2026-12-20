// Generates icons/icon-192.png, icon-512.png and icon-maskable-512.png (a cream cooking pot on #C8553D) with no dependencies.
// Usage: node tools/make-icons.mjs
import { deflateSync } from "node:zlib";
import { writeFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";

const BG = [0xc8, 0x55, 0x3d], FG = [0xff, 0xf1, 0xe6];
const sdBox = (x, y, cx, cy, hw, hh, r) => { const dx = Math.abs(x - cx) - hw + r, dy = Math.abs(y - cy) - hh + r; return Math.hypot(Math.max(dx, 0), Math.max(dy, 0)) + Math.min(Math.max(dx, dy), 0) - r; };
const sdCircle = (x, y, cx, cy, r) => Math.hypot(x - cx, y - cy) - r;
const sdSeg = (x, y, ax, ay, bx, by, r) => { const px = x - ax, py = y - ay, qx = bx - ax, qy = by - ay; const t = Math.max(0, Math.min(1, (px * qx + py * qy) / (qx * qx + qy * qy))); return Math.hypot(px - qx * t, py - qy * t) - r; };
// glyph in a 512 box
const glyph = (x, y) => Math.min(
  sdBox(x, y, 256, 314, 124, 78, 44),            // pot body
  sdBox(x, y, 256, 221, 142, 15, 14),            // lid
  sdCircle(x, y, 256, 190, 15),                  // knob
  sdBox(x, y, 108, 284, 28, 14, 14), sdBox(x, y, 404, 284, 28, 14, 14), // handles
  sdSeg(x, y, 214, 152, 228, 108, 7), sdSeg(x, y, 256, 140, 270, 96, 7), sdSeg(x, y, 298, 152, 312, 108, 7), // steam
);
function render(size) {
  const raw = Buffer.alloc((size * 4 + 1) * size);
  const SS = 3;
  for (let py = 0; py < size; py++) {
    raw[py * (size * 4 + 1)] = 0;
    for (let px = 0; px < size; px++) {
      let cov = 0;
      for (let sy = 0; sy < SS; sy++) for (let sx = 0; sx < SS; sx++) {
        const x = ((px + (sx + 0.5) / SS) / size) * 512, y = ((py + (sy + 0.5) / SS) / size) * 512;
        if (glyph(x, y) < 0) cov++;
      }
      const a = cov / (SS * SS);
      const o = py * (size * 4 + 1) + 1 + px * 4;
      for (let c = 0; c < 3; c++) raw[o + c] = Math.round(BG[c] * (1 - a) + FG[c] * a);
      raw[o + 3] = 255;
    }
  }
  return raw;
}
const crcTable = Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
const crc = (buf) => { let c = 0xffffffff; for (const b of buf) c = crcTable[(c ^ b) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
function chunk(type, data) { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]); }
function png(size) {
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(size, 0); ihdr.writeUInt32BE(size, 4); ihdr[8] = 8; ihdr[9] = 6;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", ihdr), chunk("IDAT", deflateSync(render(size), { level: 9 })), chunk("IEND", Buffer.alloc(0))]);
}
const out = resolve(dirname(fileURLToPath(import.meta.url)), "../icons");
mkdirSync(out, { recursive: true });
for (const [name, size] of [["icon-192.png", 192], ["icon-512.png", 512], ["icon-maskable-512.png", 512]]) writeFileSync(resolve(out, name), png(size));
console.log("icons written to", out);
