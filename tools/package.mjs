// Empaquetage : IPK LG (ares-package, sans signature, accepté en mode développeur) et WGT Samsung NON SIGNÉ.
// Un WGT doit être signé avec le certificat Samsung du développeur (lié à son compte et aux téléviseurs autorisés)
// avant de pouvoir être installé : voir docs/installation-mode-developpeur.md et tools/sign-tizen.sh.
import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, readdirSync, statSync, writeFileSync, existsSync } from 'node:fs';
import { join, relative } from 'node:path';
import { deflateRawSync } from 'node:zlib';

const root = new URL('..', import.meta.url).pathname;
const version = JSON.parse(readFileSync(join(root, 'package.json'), 'utf8')).version;
const out = join(root, 'out/pkg'); mkdirSync(out, { recursive: true });

// IPK
const ares = process.env.ARES_PACKAGE || 'ares-package';
try { execFileSync(ares, [join(root, 'dist/webos'), '-o', out], { stdio: 'inherit' }); } catch (e) { console.error('ares-package introuvable : npm i -g @webos-tools/cli'); process.exitCode = 1; }

const NOW = new Date(); const DOS = (((NOW.getFullYear() - 1980) << 9 | (NOW.getMonth() + 1) << 5 | NOW.getDate()) << 16 | NOW.getHours() << 11 | NOW.getMinutes() << 5 | (NOW.getSeconds() >> 1)) >>> 0;
// WGT non signé : simple archive zip du dossier dist/tizen (config.xml à la racine).
const files = []; (function walk(d) { for (const f of readdirSync(d)) { const p = join(d, f); if (statSync(p).isDirectory()) walk(p); else files.push(p); } })(join(root, 'dist/tizen'));
const crcT = new Int32Array(256).map((_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xEDB88320 ^ (c >>> 1) : c >>> 1; return c; });
const crc32 = (b) => { let c = -1; for (const x of b) c = crcT[(c ^ x) & 255] ^ (c >>> 8); return (c ^ -1) >>> 0; };
const parts = [], central = []; let off = 0;
for (const f of files) {
  const name = Buffer.from(relative(join(root, 'dist/tizen'), f).split('\\').join('/')); const data = readFileSync(f); const z = deflateRawSync(data); const crc = crc32(data);
  const h = Buffer.alloc(30); h.writeUInt32LE(0x04034b50, 0); h.writeUInt16LE(20, 4); h.writeUInt16LE(0x0800, 6); h.writeUInt16LE(8, 8); h.writeUInt32LE(DOS, 10); h.writeUInt32LE(crc, 14); h.writeUInt32LE(z.length, 18); h.writeUInt32LE(data.length, 22); h.writeUInt16LE(name.length, 26);
  parts.push(h, name, z);
  const c = Buffer.alloc(46); c.writeUInt32LE(0x02014b50, 0); c.writeUInt16LE(20, 4); c.writeUInt16LE(20, 6); c.writeUInt16LE(0x0800, 8); c.writeUInt16LE(8, 10); c.writeUInt32LE(DOS, 12); c.writeUInt32LE(crc, 16); c.writeUInt32LE(z.length, 20); c.writeUInt32LE(data.length, 24); c.writeUInt16LE(name.length, 28); c.writeUInt32LE(off, 42);
  central.push(c, name); off += 30 + name.length + z.length;
}
const cd = Buffer.concat(central); const e = Buffer.alloc(22); e.writeUInt32LE(0x06054b50, 0); e.writeUInt16LE(files.length, 8); e.writeUInt16LE(files.length, 10); e.writeUInt32LE(cd.length, 12); e.writeUInt32LE(off, 16);
const variant = /TVPOneLpDr/.test(readFileSync(join(root, 'dist/tizen/config.xml'), 'utf8')) ? '-hors-store' : '-store';
const wgt = join(out, 'TVPlayerOne-' + version + variant + '-NON-SIGNE.wgt'); writeFileSync(wgt, Buffer.concat([...parts, cd, e]));
console.log('WGT non signé : ' + wgt + ' (' + files.length + ' fichiers) — à signer avec le certificat Samsung avant installation.');
