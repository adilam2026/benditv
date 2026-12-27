// Constantes de construction (remplacées par tools/build.mjs).
export const APP_VERSION = typeof __APP_VERSION__ !== 'undefined' ? __APP_VERSION__ : '4.0.1';
export const BUILD = typeof __BUILD__ !== 'undefined' ? __BUILD__ : 'dev';
export const PORTAL_BASE = 'https://tvplayerone.laplateforme.ma';
// Le portail commun n'est pas encore en ligne : l'association à distance reste désactivée tant que
// ce drapeau est faux. Aucune requête n'est envoyée au portail dans ce cas.
export const PORTAL_ENABLED = typeof __PORTAL__ !== 'undefined' ? __PORTAL__ : false;
export const DEMO = typeof __DEMO__ !== 'undefined' ? __DEMO__ : false;
// Variante soumise à licence (circuit privé). Les builds Store Samsung et LG sont construits sans licence.
export const LICENSED = typeof __LICENSED__ !== 'undefined' ? __LICENSED__ : false;
