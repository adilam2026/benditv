import { prefs } from '../core/storage.js';
import { pullConfig, checkLicense } from './portal.js';
// Licence et écran d'expiration, uniquement pour une variante soumise à licence (drapeau LICENSED).
// Les variantes Store Samsung et LG sont construites sans licence : aucun prix, aucun lien d'achat,
// aucun blocage. À expiration, la navigation et la lecture sont bloquées ; playlists, favoris,
// historique et réglages restent intacts sur le téléviseur.
// Le portail ne change que des textes et un lien prédéfinis : aucun code n'est téléchargé.

export const DEFAULT_EXPIRY = {
  fr: { title: 'Votre licence TVPlayer One a expiré', message: 'Vos playlists, favoris et réglages sont conservés sur ce téléviseur. Renouvelez votre licence auprès de votre revendeur, puis appuyez sur « Vérifier ma licence ».', check: 'Vérifier ma licence', link: 'Ouvrir le site', support: 'Contacter le support' },
  en: { title: 'Your TVPlayer One licence has expired', message: 'Your playlists, favourites and settings are kept on this TV. Renew your licence with your reseller, then press “Check my licence”.', check: 'Check my licence', link: 'Open the website', support: 'Contact support' },
  ar: { title: 'انتهت صلاحية ترخيص TVPlayer One', message: 'قوائم التشغيل والمفضلة والإعدادات محفوظة على هذا التلفاز. جدّد ترخيصك لدى البائع، ثم اضغط على «التحقق من الترخيص».', check: 'التحقق من الترخيص', link: 'فتح الموقع', support: 'الاتصال بالدعم' },
};
// Liens acceptés : https uniquement, domaines de LaPlateforme.ma. Tout autre lien reçu est ignoré.
const ALLOWED_HOSTS = /^(?:[a-z0-9-]+\.)*laplateforme\.ma$/i; // l'expression exclut aussi « user:pass@ » et les ports
export function safeUrl(u) {
  const m = /^https:\/\/([^/?#:@\s]+)(?:[/?#][^\s]*)?$/i.exec(String(u || '').trim());
  return m && ALLOWED_HOSTS.test(m[1]) ? m[0] : null;
}
export function licenseState() {
  if (!__LICENSED__) return { status: 'none' };
  return prefs.get('license', { status: 'trial', expiresAt: 0 });
}
export function isExpired() {
  if (!__LICENSED__) return false;
  const l = licenseState();
  return l.status === 'expired' || (l.expiresAt > 0 && l.expiresAt < Date.now());
}
/** Applique la licence et l'écran d'expiration reçus du portail (champs ignorés sans licence). */
export function applyRemote(cfg) {
  if (!__LICENSED__ || !cfg) return;
  if (cfg.license) prefs.set('license', { status: cfg.license.status, expiresAt: Date.parse(cfg.license.expiresAt) || 0, at: Date.now() });
  if (cfg.expiryScreen && !(prefs.get('expiryScreen', {}).version > cfg.expiryScreen.version)) prefs.set('expiryScreen', cfg.expiryScreen);
}
/** Textes à afficher, dans la langue du téléviseur, avec repli sur le message par défaut. */
export function expiryTexts() {
  const lang = (navigator.language || 'fr').slice(0, 2).toLowerCase();
  const remote = prefs.get('expiryScreen', null) || {};
  const tr = (remote.texts && (remote.texts[lang] || remote.texts.fr)) || {};
  const def = DEFAULT_EXPIRY[lang] || DEFAULT_EXPIRY.fr;
  const MAX = { title: 60, message: 400, check: 30, link: 30, support: 30 };
  const pick = (k) => (typeof tr[k] === 'string' && tr[k].trim() ? tr[k].trim().slice(0, MAX[k]) : def[k]);
  return { title: pick('title'), message: pick('message'), check: pick('check'), link: pick('link'), support: pick('support'), rtl: lang === 'ar',
    url: remote.showLink ? safeUrl(remote.url) : null,
    contact: remote.support ? { phone: str(remote.support.phone, 40), email: str(remote.support.email, 80), hours: str(remote.support.hours, 80) } : null };
}
const str = (v, n) => (typeof v === 'string' ? v.trim().slice(0, n) : '');
/** « Vérifier ma licence » : relit la configuration puis la licence auprès du portail. */
export async function refreshLicense(platformInfo) {
  if (!__LICENSED__) return false;
  try { applyRemote(await pullConfig(platformInfo, { force: true })); } catch (e) { /* texte par défaut */ }
  try { const l = await checkLicense(platformInfo); if (l) applyRemote({ license: l }); } catch (e) { /* portail injoignable */ }
  return !isExpired();
}
