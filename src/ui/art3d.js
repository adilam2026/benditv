// Mode Simplifié : illustrations « Objets en relief » des quatre rubriques (maquette validée le 29 décembre, Boutons3D).
// SVG en ligne, sans image téléchargée ; dégradés partagés posés une seule fois par écran.

export const ART_DEFS = `<svg width="0" height="0" style="position:absolute" aria-hidden="true"><defs>
<radialGradient id="r3spot" cx="0.5" cy="0" r="1"><stop offset="0" stop-color="#fff0e1" stop-opacity=".30"/><stop offset="0.6" stop-color="#fff0e1" stop-opacity=".04"/><stop offset="1" stop-color="#fff0e1" stop-opacity="0"/></radialGradient>
<linearGradient id="r3floor" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".10"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
<linearGradient id="r3tv" x1="0" y1="0" x2="0.3" y2="1"><stop offset="0" stop-color="#FF6B73"/><stop offset="0.45" stop-color="#D3141F"/><stop offset="1" stop-color="#6A0610"/></linearGradient>
<linearGradient id="r3scr" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#F7B267"/><stop offset="0.55" stop-color="#C8452A"/><stop offset="1" stop-color="#3A0F0A"/></linearGradient>
<radialGradient id="r3gold" cx="0.35" cy="0.3" r="0.85"><stop offset="0" stop-color="#FFF0B8"/><stop offset="0.45" stop-color="#E0A93A"/><stop offset="1" stop-color="#7A4E0A"/></radialGradient>
<linearGradient id="r3goldE" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#8A5A10"/><stop offset="0.5" stop-color="#F2C766"/><stop offset="1" stop-color="#7A4E0A"/></linearGradient>
<linearGradient id="r3plum" x1="0" y1="0" x2="0.4" y2="1"><stop offset="0" stop-color="#F59AC8"/><stop offset="0.5" stop-color="#B83A82"/><stop offset="1" stop-color="#4A0F34"/></linearGradient>
<linearGradient id="r3plumS" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#3A1030"/><stop offset="1" stop-color="#14040F"/></linearGradient>
<radialGradient id="r3heart" cx="0.32" cy="0.28" r="0.9"><stop offset="0" stop-color="#FF9AA0"/><stop offset="0.35" stop-color="#F0303C"/><stop offset="1" stop-color="#5A0410"/></radialGradient>
<linearGradient id="r3cush" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#4A4C53"/><stop offset="1" stop-color="#1A1B1F"/></linearGradient>
</defs></svg>`;

const STAGE = '<polygon points="104,0 164,0 250,260 18,260" fill="url(#r3spot)"/><ellipse cx="134" cy="262" rx="102" ry="14" fill="#000" fill-opacity=".65"/>';

const ART = {
  live: STAGE + `<rect x="0" y="262" width="268" height="38" fill="url(#r3floor)" opacity=".5"/>
<path d="M108 74l18 26M160 70l-16 30" stroke="#E6E6EA" stroke-width="4" stroke-linecap="round"/>
<circle cx="106" cy="72" r="5" fill="#fff"/><circle cx="162" cy="68" r="5" fill="#fff"/>
<rect x="44" y="96" width="180" height="140" rx="34" fill="url(#r3tv)"/>
<rect x="44" y="96" width="180" height="140" rx="34" fill="none" stroke="#fff" stroke-opacity=".25" stroke-width="2"/>
<rect x="60" y="112" width="120" height="108" rx="20" fill="#14040A"/>
<rect x="64" y="116" width="112" height="100" rx="17" fill="url(#r3scr)"/>
<circle cx="96" cy="156" r="16" fill="#FFD9A8" opacity=".85"/><path d="M68 216c14-30 34-36 52-36s32 8 52 36z" fill="#2A0A08" opacity=".7"/>
<rect x="72" y="124" width="40" height="15" rx="4" fill="#E5202E"/><circle cx="79" cy="131.5" r="3" fill="#fff"/><text x="85" y="135.5" fill="#fff" font-weight="800" font-size="9.5">LIVE</text>
<path d="M70 124c20-8 60-10 96-4" stroke="#fff" stroke-opacity=".35" stroke-width="5" fill="none" stroke-linecap="round"/>
<circle cx="202" cy="132" r="9" fill="#2A0407"/><circle cx="202" cy="132" r="5" fill="#FFD6D9"/>
<circle cx="202" cy="160" r="9" fill="#2A0407"/><rect x="194" y="182" width="16" height="4" rx="2" fill="#2A0407"/><rect x="194" y="192" width="16" height="4" rx="2" fill="#2A0407"/>
<path d="M58 108c20-12 90-16 150-8" stroke="#fff" stroke-opacity=".55" stroke-width="5" fill="none" stroke-linecap="round"/>
<path d="M80 236l-10 24M188 236l10 24" stroke="#5A0A12" stroke-width="8" stroke-linecap="round"/>`,
  movie: STAGE + `<path d="M36 240c30-6 60-30 70-70" stroke="#2A1A06" stroke-width="22" fill="none"/>
<path d="M36 240c30-6 60-30 70-70" stroke="#C9A04A" stroke-width="22" fill="none" stroke-dasharray="6 8" opacity=".5"/>
<circle cx="116" cy="150" r="78" fill="url(#r3gold)"/>
<circle cx="116" cy="150" r="78" fill="none" stroke="url(#r3goldE)" stroke-width="6"/>
<g fill="#3A2404"><circle cx="116" cy="106" r="17"/><circle cx="116" cy="194" r="17"/><circle cx="72" cy="150" r="17"/><circle cx="160" cy="150" r="17"/><circle cx="85" cy="119" r="11"/><circle cx="147" cy="181" r="11"/></g>
<circle cx="116" cy="150" r="10" fill="#7A4E0A"/><circle cx="116" cy="150" r="4" fill="#FFF0B8"/>
<path d="M70 102c18-20 50-28 78-16" stroke="#fff" stroke-opacity=".6" stroke-width="6" fill="none" stroke-linecap="round"/>
<path d="M178 160h66l-10 96h-46z" fill="#fff"/>
<path d="M188 160h12l-3 96h-8zM214 160h12l-2 96h-9zM238 160h6l-6 50z" fill="#E5202E"/>
<path d="M178 160h66" stroke="#D9D9DE" stroke-width="3"/>
<g fill="#FFF3D8"><circle cx="188" cy="152" r="11"/><circle cx="204" cy="144" r="12"/><circle cx="222" cy="148" r="12"/><circle cx="238" cy="154" r="10"/><circle cx="212" cy="134" r="10"/></g>
<g fill="#F2C766" opacity=".7"><circle cx="196" cy="150" r="4"/><circle cx="226" cy="142" r="4"/></g>`,
  series: STAGE + `<g transform="rotate(-10 134 150)"><rect x="70" y="70" width="150" height="96" rx="16" fill="#5A1A42"/><rect x="70" y="70" width="150" height="96" rx="16" fill="none" stroke="#fff" stroke-opacity=".25" stroke-width="2"/></g>
<g transform="rotate(-4 134 160)"><rect x="56" y="98" width="156" height="100" rx="16" fill="#7A2A5E"/><rect x="62" y="104" width="144" height="88" rx="11" fill="#2A0A20"/></g>
<rect x="40" y="126" width="170" height="112" rx="18" fill="url(#r3plum)"/>
<rect x="48" y="134" width="154" height="96" rx="12" fill="url(#r3plumS)"/>
<path d="M112 160l30 18-30 18z" fill="#fff"/>
<text x="60" y="152" fill="#F7C6DE" font-weight="800" font-size="12">S2 · É4</text>
<rect x="60" y="214" width="130" height="5" rx="2.5" fill="#fff" fill-opacity=".25"/><rect x="60" y="214" width="56" height="5" rx="2.5" fill="#E5202E"/>
<path d="M50 136c30-8 100-10 150-2" stroke="#fff" stroke-opacity=".45" stroke-width="4" fill="none" stroke-linecap="round"/>
<g transform="rotate(18 222 222)"><rect x="208" y="176" width="30" height="86" rx="14" fill="#1C1C20"/><rect x="208" y="176" width="30" height="86" rx="14" fill="none" stroke="#fff" stroke-opacity=".25" stroke-width="1.5"/><circle cx="223" cy="194" r="7" fill="#E5202E"/><circle cx="223" cy="216" r="4" fill="#6A6C72"/><circle cx="223" cy="230" r="4" fill="#6A6C72"/><circle cx="223" cy="244" r="4" fill="#6A6C72"/></g>`,
  fav: STAGE + `<path d="M46 232c0-16 40-26 88-26s88 10 88 26-40 26-88 26-88-10-88-26z" fill="url(#r3cush)"/>
<path d="M60 226c20-10 128-10 148 0" stroke="#fff" stroke-opacity=".18" stroke-width="3" fill="none"/>
<path d="M134 222C90.8 192.96 62 162.6 62 129.6 62 100.56 79.28 90 99.44 90 119.6 90 131.12 103.2 134 116.4 136.88 103.2 148.4 90 168.56 90 188.72 90 206 100.56 206 129.6 206 162.6 177.2 192.96 134 222Z" fill="url(#r3heart)"/>
<ellipse cx="98" cy="112" rx="18" ry="10" fill="#fff" fill-opacity=".55" transform="rotate(-35 98 112)"/>
<path d="M206 58l7 16 16 7-16 7-7 16-7-16-16-7 16-7z" fill="url(#r3gold)"/>
<path d="M62 64l4 9 9 4-9 4-4 9-4-9-9-4 9-4z" fill="url(#r3gold)"/>
<path d="M222 124l3 6 6 3-6 3-3 6-3-6-6-3 6-3z" fill="#FFF0B8"/>`,
};

/** Illustration d'une rubrique (live, movie, series, fav), à poser dans une carte .r3d. */
export function art3d(id) {
  return `<svg class="r3art" viewBox="0 0 268 300" aria-hidden="true">${ART[id] || ''}</svg>`;
}
