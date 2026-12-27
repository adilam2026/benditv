/* Moteurs les plus anciens visés : LG webOS 4 (Chromium 53) et Samsung 2018 (Chromium 56). Les téléviseurs
   2020-2021 (Chromium 68 à 79) ignorent « gap » dans une boîte flexible : on génère des marges de
   remplacement, actives seulement si main.js a posé la classe no-flexgap. */
export function flexGapFallback(css) {
  const extra = [];
  const re = /([^{}]+)\{([^{}]*)\}/g; let m;
  while ((m = re.exec(css))) {
    const sel = m[1].trim(), body = m[2];
    if (sel.startsWith('@') || !/display:\s*(inline-)?flex/.test(body)) continue;
    const g = /(?:^|;)\s*gap:\s*([^;]+)/.exec(body); if (!g) continue;
    const parts = g[1].trim().split(/\s+/); const rowGap = parts[0], colGap = parts[1] || parts[0];
    const column = /flex-direction:\s*column/.test(body);
    const wrap = /flex-wrap:\s*wrap/.test(body);
    const sels = sel.split(',').map((s) => '.no-flexgap ' + s.trim() + ' > * + *').join(', ');
    if (column) extra.push(sels + ' { margin-top: ' + rowGap + '; }');
    else extra.push(sels + ' { margin-left: ' + colGap + '; }' + (wrap ? ' ' + sel.split(',').map((s) => '.no-flexgap ' + s.trim() + ' > *').join(', ') + ' { margin-bottom: ' + rowGap + '; }' : ''));
  }
  return css + '\n/* Remplacement de « gap » (générés) */\n' + extra.join('\n') + '\n';
}

