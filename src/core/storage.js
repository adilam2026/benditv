// Stockage local : petits réglages dans localStorage, catalogues volumineux dans IndexedDB,
// identifiants de playlists chiffrés (AES-GCM, clé non exportable gardée dans IndexedDB).
const NS = 'tvp1.';
const mem = {}; // repli si localStorage est indisponible

export const prefs = {
  get(key, def) {
    try {
      const v = window.localStorage.getItem(NS + key);
      return v == null ? def : JSON.parse(v);
    } catch (e) { return key in mem ? mem[key] : def; }
  },
  set(key, val) {
    try { window.localStorage.setItem(NS + key, JSON.stringify(val)); } catch (e) { mem[key] = val; }
  },
  remove(key) { try { window.localStorage.removeItem(NS + key); } catch (e) { delete mem[key]; } },
};

let dbp = null;
function db() {
  if (dbp) return dbp;
  dbp = new Promise((resolve) => {
    if (!window.indexedDB) return resolve(null);
    let req;
    try { req = window.indexedDB.open('tvplayerone', 1); } catch (e) { return resolve(null); }
    req.onupgradeneeded = () => { req.result.createObjectStore('kv'); };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => resolve(null);
    req.onblocked = () => resolve(null);
  });
  return dbp;
}
const memBig = {};
export const big = {
  async get(key) {
    const d = await db();
    if (!d) return memBig[key];
    return new Promise((resolve) => {
      try {
        const r = d.transaction('kv', 'readonly').objectStore('kv').get(key);
        r.onsuccess = () => resolve(r.result);
        r.onerror = () => resolve(undefined);
      } catch (e) { resolve(undefined); }
    });
  },
  async set(key, val) {
    const d = await db();
    if (!d) { memBig[key] = val; return; }
    return new Promise((resolve) => {
      try {
        const tx = d.transaction('kv', 'readwrite');
        tx.objectStore('kv').put(val, key);
        tx.oncomplete = () => resolve(true);
        tx.onerror = () => { memBig[key] = val; resolve(false); };
      } catch (e) { memBig[key] = val; resolve(false); }
    });
  },
  async remove(key) {
    const d = await db(); delete memBig[key];
    if (!d) return;
    return new Promise((resolve) => {
      try { const tx = d.transaction('kv', 'readwrite'); tx.objectStore('kv').delete(key); tx.oncomplete = () => resolve(); tx.onerror = () => resolve(); } catch (e) { resolve(); }
    });
  },
};

// ---- Chiffrement des secrets ----
let keyP = null;
function subtle() { try { return window.crypto && window.crypto.subtle; } catch (e) { return null; } }
async function secretKey() {
  if (keyP) return keyP;
  keyP = (async () => {
    const s = subtle(); if (!s) return null;
    try {
      let k = await big.get('__secret_key');
      if (k && k.type === 'secret') return k;
      k = await s.generateKey({ name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
      await big.set('__secret_key', k);
      return k;
    } catch (e) { return null; }
  })();
  return keyP;
}
function b64(bytes) { let s = ''; const a = new Uint8Array(bytes); for (let i = 0; i < a.length; i++) s += String.fromCharCode(a[i]); return btoa(s); }
function unb64(str) { const s = atob(str); const a = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i); return a; }
const te = typeof TextEncoder !== 'undefined' ? new TextEncoder() : null;
const td = typeof TextDecoder !== 'undefined' ? new TextDecoder() : null;
function utf8(s) { if (te) return te.encode(s); const u = unescape(encodeURIComponent(s)); const a = new Uint8Array(u.length); for (let i = 0; i < u.length; i++) a[i] = u.charCodeAt(i); return a; }
function unutf8(a) { if (td) return td.decode(a); let s = ''; for (let i = 0; i < a.length; i++) s += String.fromCharCode(a[i]); return decodeURIComponent(escape(s)); }

/** Chiffre un texte. Préfixe « g1: » si AES-GCM, « o1: » (simple masquage) si le moteur n'a pas WebCrypto. */
export async function seal(text) {
  if (text == null || text === '') return '';
  const k = await secretKey();
  if (k) {
    const iv = window.crypto.getRandomValues(new Uint8Array(12));
    const ct = await subtle().encrypt({ name: 'AES-GCM', iv }, k, utf8(text));
    return 'g1:' + b64(iv) + ':' + b64(ct);
  }
  return 'o1:' + b64(utf8(text).map((b, i) => b ^ (0x5a + i) & 0xff));
}
export async function open(sealed) {
  if (!sealed) return '';
  try {
    if (sealed.startsWith('g1:')) {
      const parts = sealed.split(':');
      const k = await secretKey(); if (!k) return '';
      const pt = await subtle().decrypt({ name: 'AES-GCM', iv: unb64(parts[1]) }, k, unb64(parts[2]));
      return unutf8(new Uint8Array(pt));
    }
    if (sealed.startsWith('o1:')) return unutf8(unb64(sealed.slice(3)).map((b, i) => b ^ (0x5a + i) & 0xff));
  } catch (e) { /* clé perdue ou donnée corrompue */ }
  return '';
}
export async function secretMode() { return (await secretKey()) ? 'AES-GCM 256 bits (clé non exportable)' : 'masquage simple (WebCrypto indisponible sur ce moteur)'; }
