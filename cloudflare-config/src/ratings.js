// Notes IMDb / Rotten Tomatoes / Metacritic via OMDb. La clé reste dans les secrets Wrangler (OMDB_API_KEY).
// Entrée : identifiant TMDB (film ou série), sinon titre + année (retrouvé sur TMDB). L'identifiant IMDb est lu sur
// TMDB (external_ids), puis OMDb est interrogé par cet identifiant. La note publique Trakt est lue à part.
// Chaque source est gardée dans D1 avec SA date (document « rt:<type>:<tmdb> »), partagée par tous les appareils : une source
// en panne ne fait pas relire l'autre, une ancienne valeur vaut mieux que rien, et le quota OMDb gratuit (1 000 requêtes par
// jour pour toute l'instance) n'est consommé qu'une fois par titre et par semaine.

import { timedFetch } from "./timedfetch.js";
import { resolveTmdb } from "./trakt.js";
import { docs } from "./docs.js";

const TMDB_API = "https://api.themoviedb.org/3/";
const OMDB_API = "https://www.omdbapi.com/";
export const RATINGS_TTL_S = 7 * 24 * 3600;
/** Au-delà, une source oubliée est vraiment effacée de D1. */
const KEEP_S = 90 * 24 * 3600;
/** Nouvel essai conseillé à l'appareil : panne passagère, puis quota OMDb refusé par OMDb lui-même. */
const RETRY_S = 300;
const RETRY_QUOTA_S = 3600;
/** Moins de votes que ça : la « note » Trakt est l'avis d'une ou deux personnes, pas une note. */
export const MIN_TRAKT_VOTES = 5;
const USER_AGENT = "UltraTV/1.0";
const IMDB_ID = /^tt[0-9]{5,10}$/;

/** Paramètres normalisés, ou null s'ils sont invalides. */
export function ratingsTarget(sp) {
  const kind = sp.get("kind");
  if (kind !== "movie" && kind !== "tv") return null;
  const tmdbRaw = sp.get("tmdb");
  const tmdb = tmdbRaw !== null && /^[1-9][0-9]{0,9}$/.test(tmdbRaw) ? Number(tmdbRaw) : null;
  if (tmdbRaw !== null && tmdb === null) return null;
  const title = (sp.get("title") ?? "").trim();
  const yearRaw = sp.get("year");
  const year = yearRaw && /^(19|20)[0-9]{2}$/.test(yearRaw) ? Number(yearRaw) : null;
  if (yearRaw && year === null) return null;
  if (tmdb === null && (title === "" || title.length > 120)) return null;
  return { kind, tmdb, title: tmdb === null ? title : "", year: tmdb === null ? year : null };
}

/** Réponse OMDb → { imdb: 7.8, imdbVotes, rt: 92, mc: 74 } (champ absent = inconnu). null si OMDb n'a rien. */
export function parseOmdb(o) {
  if (!o || o.Response === "False") return null;
  const out = {};
  const imdb = Number(o.imdbRating);
  if (Number.isFinite(imdb) && imdb > 0 && imdb <= 10) out.imdb = Math.round(imdb * 10) / 10;
  const votes = Number(String(o.imdbVotes ?? "").replace(/[^0-9]/g, ""));
  if (votes > 0) out.imdbVotes = votes;
  for (const r of Array.isArray(o.Ratings) ? o.Ratings : []) {
    const v = String(r?.Value ?? "");
    if (r?.Source === "Rotten Tomatoes" && /^\d{1,3}%$/.test(v)) out.rt = Number(v.slice(0, -1));
    if (r?.Source === "Metacritic" && /^\d{1,3}\/100$/.test(v)) out.mc = Number(v.split("/")[0]);
  }
  if (out.mc == null) { const m = Number(o.Metascore); if (Number.isFinite(m) && m > 0) out.mc = m; }
  return Object.keys(out).length ? out : null;
}

// Jamais de cache HTTP : la fraîcheur est tenue ici (par source) et dans l'appareil.
const jsonRes = (body, status = 200, retryAfter = 0) => new Response(JSON.stringify(body), {
  status, headers: { "content-type": "application/json", "cache-control": "no-store", ...(retryAfter ? { "retry-after": String(retryAfter) } : {}) },
});

const upstream = (retryAfter = RETRY_S, quota = false) => Object.assign(new Error("upstream"), { retryAfter, quota });

/** Identifiant IMDb du titre, null si TMDB n'en a pas ; une panne de TMDB lève (jamais prise pour « pas d'identifiant »). */
async function imdbIdOf(env, kind, tmdb, fetchFn) {
  const up = new URL(`${TMDB_API}${kind}/${tmdb}/external_ids`);
  const headers = { accept: "application/json" };
  if (env.TMDB_READ_TOKEN) headers.authorization = `Bearer ${env.TMDB_READ_TOKEN}`;
  else up.searchParams.set("api_key", env.TMDB_API_KEY);
  const r = await fetchFn(up.toString(), { headers, redirect: "manual" });
  if (r.status === 404) return null;
  if (r.status !== 200) throw upstream();
  const id = (await r.json())?.imdb_id;
  return typeof id === "string" && IMDB_ID.test(id) ? id : null;
}

/** Note publique Trakt (sur 10), null si Trakt n'en a pas. */
async function traktRating(env, kind, tmdb, fetchFn) {
  const type = kind === "movie" ? "movie" : "show";
  const r = await fetchFn(`https://api.trakt.tv/search/tmdb/${tmdb}?type=${type}&extended=full`, {
    headers: { accept: "application/json", "user-agent": USER_AGENT, "trakt-api-version": "2", "trakt-api-key": env.TRAKT_CLIENT_ID }, redirect: "manual",
  });
  if (r.status !== 200) throw upstream();
  const o = (await r.json())?.[0]?.[type];
  const value = Number(o?.rating);
  if (!Number.isFinite(value) || value <= 0 || value > 10) return null;
  if (Number.isFinite(o.votes) && o.votes < MIN_TRAKT_VOTES) return null;
  return Math.round(value * 100) / 100;
}

/** Notes OMDb par identifiant IMDb, null si OMDb ne connaît pas le titre. */
async function omdbRatings(env, imdbId, fetchFn, allowOmdb) {
  const budget = await allowOmdb();
  const ok = typeof budget === "object" ? budget?.ok : budget;
  if (!ok) throw upstream(Math.max(RETRY_S, budget?.retryAfter || RETRY_QUOTA_S), true);
  const up = new URL(OMDB_API);
  up.searchParams.set("i", imdbId);
  up.searchParams.set("apikey", env.OMDB_API_KEY);
  const r = await fetchFn(up.toString(), { headers: { accept: "application/json" }, redirect: "manual" });
  if (r.status === 401) throw upstream(RETRY_QUOTA_S, true);     // quota du jour dépassé (ou clé refusée)
  if (r.status !== 200) throw upstream();
  const o = await r.json();
  if (o?.Response === "False" && /limit|api key/i.test(String(o.Error ?? ""))) throw upstream(RETRY_QUOTA_S, true);
  return parseOmdb(o);
}

/** Budget OMDb du jour (quota gratuit : 1 000), tous appareils et cron confondus : [clé du compteur, plafond]. */
const OMDB_BACKGROUND = ["omdb:background-budget", 700];
const OMDB_DAILY = ["omdb:daily-budget", 900];

/**
 * Réserve jusqu'à `n` lectures OMDb : { ok, granted, retryAfter }. `guard(clé)` rend le Durable Object du compteur.
 * La tâche de fond ne prend que 700 des 900 lectures du jour : le reste est gardé pour les titres qu'on ouvre.
 */
export async function omdbBudget(guard, { background = false, n = 1 } = {}) {
  try {
    let granted = n, retryAfter = 0;
    for (const [name, limit] of background ? [OMDB_BACKGROUND, OMDB_DAILY] : [OMDB_DAILY]) {
      ({ granted, retryAfter } = await guard(name).take(granted, limit, 86400));
      if (!granted) break;
    }
    return { ok: granted > 0, granted, retryAfter };
  } catch { return { ok: false, granted: 0, retryAfter: 3600 }; }
}

const docStore = (env) => ({
  async get(k) { const v = await docs.get(env, k); try { return v ? JSON.parse(v) : null; } catch { return null; } },
  put: (k, v) => docs.put(env, k, JSON.stringify(v), { expirationTtl: KEEP_S }),
});

/**
 * GET /api/ratings?kind=movie|tv&tmdb=… (ou &title=…&year=…)
 * → { ratings: { trakt?, imdb?, imdbVotes?, rt?, mc?, imdbId? } | null, partial?, quota?, retryAfter? }
 * `partial` : une source n'a pas pu être lue (ou seulement une valeur ancienne) ; redemander après `retryAfter` secondes.
 * Aucune note à donner ET une source en échec : 429 (quota) ou 502, jamais un « pas de note » trompeur.
 */
export async function ratingsProxy(sp, env, { fetchFn = timedFetch, cache = globalThis.caches?.default, allowOmdb = async () => true, store = docStore(env), now = Date.now() } = {}) {
  const t = ratingsTarget(sp);
  if (!t) return jsonRes({ error: "invalid" }, 400);
  if ((!env.OMDB_API_KEY && !env.TRAKT_CLIENT_ID) || (!env.TMDB_READ_TOKEN && !env.TMDB_API_KEY)) return jsonRes({ error: "ratings_not_configured" }, 503);
  let tmdb = t.tmdb;
  if (!tmdb) {
    try { tmdb = await resolveTmdb(env, t.kind, t.title, t.year, { fetchFn, cache, strict: true }); }
    catch { return jsonRes({ error: "upstream", retryAfter: RETRY_S }, 502, RETRY_S); }
    if (!tmdb) return jsonRes({ ratings: null });
  }
  const key = `rt:${t.kind}:${tmdb}`;
  const doc = (await Promise.resolve(store.get(key)).catch(() => null)) || {};
  const fresh = (x) => x && now - x.at >= 0 && now - x.at < RATINGS_TTL_S * 1000;
  const failures = [];
  let changed = false;
  const read = async (name, fn) => {
    if (fresh(doc[name])) return;
    try { doc[name] = { at: now, v: await fn() }; changed = true; }
    catch (e) { failures.push(e?.retryAfter ? e : upstream()); }
  };
  await Promise.all([
    env.TRAKT_CLIENT_ID ? read("t", () => traktRating(env, t.kind, tmdb, fetchFn)) : null,
    env.OMDB_API_KEY ? read("o", async () => {
      // Un identifiant IMDb connu ne change pas : pas de seconde lecture TMDB après un refus de quota.
      if (!doc.i) { doc.i = await imdbIdOf(env, t.kind, tmdb, fetchFn); if (doc.i) changed = true; }
      return doc.i ? omdbRatings(env, doc.i, fetchFn, allowOmdb) : null;
    }) : null,
  ]);
  if (changed) await Promise.resolve(store.put(key, doc)).catch(() => {});
  const ratings = { ...(doc.t?.v ? { trakt: doc.t.v } : {}), ...(doc.o?.v || {}) };
  const empty = Object.keys(ratings).length === 0;
  if (!empty && doc.i) ratings.imdbId = doc.i;
  if (!failures.length) return jsonRes({ ratings: empty ? null : ratings });
  const quota = failures.some((f) => f.quota);
  // Une panne passagère se retente vite ; le quota seul attend sa remise à zéro.
  const retryAfter = Math.min(...failures.map((f) => f.retryAfter));
  if (empty) return jsonRes({ error: quota ? "ratings_quota" : "upstream", retryAfter }, quota ? 429 : 502, retryAfter);
  return jsonRes({ ratings, partial: true, ...(quota ? { quota: true } : {}), retryAfter });
}

/** Nombre de notes par page de [knownRatings]. */
export const KNOWN_PAGE = 2500;

/**
 * GET /api/ratings/all?since=<ms>&after=<clé> : toutes les notes déjà gardées, page par page, écrites depuis `since`.
 * → { now, src: "to", next: clé | null, r: { "movie:27205": { t?: {at, v}, o?: {at, v}, i? }, … } }
 * Chaque appareil lisait ces mêmes notes une à une (4 s par titre) : la télé et le téléphone classaient donc les films avec
 * des notes différentes pendant des semaines. Aucune source externe n'est interrogée ici. `src` = sources configurées
 * (t = Trakt, o = OMDb) : une source configurée mais absente d'un titre reste à lire. Les documents sont recopiés tels quels
 * (sans les analyser) : 10 ms de calcul par appel au plus sur l'offre gratuite.
 */
export async function knownRatings(sp, env, { now = Date.now(), page = KNOWN_PAGE } = {}) {
  const since = Number(sp.get("since") ?? 0);
  const after = sp.get("after") ?? "";
  if (!Number.isSafeInteger(since) || since < 0 || (after && !/^(movie|tv):[0-9]{1,10}$/.test(after))) return jsonRes({ error: "invalid" }, 400);
  // Écrit à la date d ⇒ expire à d + KEEP_S : la date d'écriture se lit donc dans `exp`.
  const minExp = Math.max(now, since + KEEP_S * 1000);
  let rows;
  try {
    rows = (await env.DB.prepare("SELECT k, v FROM kv_docs WHERE k > ? AND k < 'rt;' AND exp >= ? ORDER BY k LIMIT ?").bind(`rt:${after}`, minExp, page).all()).results || [];
  } catch { return jsonRes({ error: "upstream", retryAfter: RETRY_S }, 502, RETRY_S); }
  const src = (env.TRAKT_CLIENT_ID ? "t" : "") + (env.OMDB_API_KEY ? "o" : "");
  const next = rows.length === page ? rows[rows.length - 1].k.slice(3) : null;
  const body = rows.filter((r) => /^rt:(movie|tv):[0-9]+$/.test(r.k) && r.v.startsWith("{")).map((r) => `"${r.k.slice(3)}":${r.v}`).join(",");
  return new Response(`{"now":${now},"src":"${src}","next":${JSON.stringify(next)},"r":{${body}}}`, {
    status: 200, headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

/** Cron du remplissage (le même texte que dans wrangler.toml). */
export const RATINGS_CRON = "43 * * * *";
/** Titres complétés par passage : 1 lecture D1 + 20 TMDB + 2 compteurs + 20 OMDb + 1 écriture groupée = 44 sous-requêtes (< 50). */
export const FILL_BATCH = 20;
/** Titre dont la lecture a échoué (hors quota) : pas réessayé avant ce délai. */
const FAIL_WAIT_MS = 86400_000;

/**
 * Remplissage horaire : les notes OMDb des titres qui ne les ont jamais eues (document sans `o`), meilleure note Trakt
 * d'abord. Sans lui, le quota n'était entamé que lorsqu'une appli était ouverte. Même budget que la tâche de fond des
 * appareils, réservé en une fois pour tout le lot. Arrêt au premier refus pour quota.
 */
export async function fillOmdb(env, { guard, fetchFn = timedFetch, now = Date.now(), batch = FILL_BATCH } = {}) {
  if (!env.OMDB_API_KEY) return 0;
  const rows = (await env.DB.prepare(
    "SELECT k, v FROM kv_docs WHERE k > 'rt:' AND k < 'rt;' AND exp >= ? AND CASE WHEN json_valid(v) THEN json_type(v, '$.o') IS NULL AND COALESCE(json_extract(v, '$.f'), 0) < ? ELSE 0 END " +
    "ORDER BY CASE WHEN json_valid(v) THEN json_extract(v, '$.t.v') END DESC, k LIMIT ?",
  ).bind(now, now - FAIL_WAIT_MS, batch).all()).results || [];
  const todo = [];
  for (const { k, v } of rows) {
    const m = /^rt:(movie|tv):([0-9]+)$/.exec(k);
    if (!m) continue;
    const known = JSON.parse(v).i;
    if (known) { todo.push({ k, i: known }); continue; }
    if (!env.TMDB_READ_TOKEN && !env.TMDB_API_KEY) continue;
    // Une panne laisse le titre pour le lendemain (date dans `f`) : vingt titres toujours en panne bloqueraient les suivants.
    try { todo.push({ k, i: await imdbIdOf(env, m[1], Number(m[2]), fetchFn), found: true }); } catch (e) { todo.push({ k, failed: true }); }
  }
  const wanted = todo.filter((x) => x.i).length;
  let left = wanted ? (await omdbBudget(guard, { background: true, n: wanted })).granted : 0;
  for (const x of todo) {
    // Sans identifiant IMDb : « aucune note », gardé comme le fait ratingsProxy, sans toucher au budget.
    if (x.failed) continue;
    if (!x.i) { x.o = { at: now, v: null }; continue; }
    if (left <= 0) break;
    left--;
    try { x.o = { at: now, v: await omdbRatings(env, x.i, fetchFn, async () => true) }; }
    catch (e) { if (e?.quota) break; x.failed = true; }
  }
  // Seuls `o` et `i` sont ajoutés (une note Trakt écrite entre-temps par un appareil n'est pas écrasée). Nouvelle
  // expiration à KEEP_S : c'est elle qui fait ressortir le document dans /api/ratings/all?since=…
  // Un identifiant trouvé sur TMDB est gardé même sans budget : pas de seconde lecture au passage suivant.
  const writes = todo.filter((x) => x.o || (x.found && x.i)).map((x) => env.DB.prepare(
    `UPDATE kv_docs SET v = json_set(v, '$.i', ?${x.o ? ", '$.o', json(?)" : ""}), exp = ? WHERE k = ?`,
  ).bind(x.i, ...(x.o ? [JSON.stringify(x.o)] : []), now + KEEP_S * 1000, x.k));
  // En panne : ni note ni nouvelle expiration, les appareils n'ont rien à relire.
  for (const x of todo) if (x.failed) writes.push(env.DB.prepare("UPDATE kv_docs SET v = json_set(v, '$.f', ?) WHERE k = ?").bind(now, x.k));
  if (writes.length) await env.DB.batch(writes);
  return todo.filter((x) => x.o).length;
}
