// Proxy TMDB : les identifiants restent dans les secrets Wrangler, jamais dans l'application.
//   TMDB_READ_TOKEN  jeton v4, envoyé en « Authorization: Bearer » (à privilégier) ;
//   TMDB_API_KEY     clé v3 (?api_key=), en repli seulement si le jeton est absent.
// Seuls les chemins de la liste blanche sont relayés ; les paramètres sont filtrés.

import { timedFetch } from "./timedfetch.js";

const API = "https://api.themoviedb.org/3/";
const ID = "[1-9][0-9]{0,9}";
const ALLOWED_PATHS = [
  /^search\/(movie|tv|person)$/,
  new RegExp(`^(movie|tv)/${ID}$`),
  new RegExp(`^(movie|tv)/${ID}/(images|videos|credits)$`),
  // Titres, résumés et images des épisodes d'une saison (quand la source n'a que « Episode 1, 2… »).
  new RegExp(`^tv/${ID}/season/(0|[1-9][0-9]{0,2})$`),
  // « Parce que vous avez regardé » : titres recommandés / proches d'un film ou d'une série (première page).
  new RegExp(`^(movie|tv)/${ID}/(recommendations|similar)$`),
  // Pages acteurs / réalisateurs : filmographie, rapprochée ensuite de la playlist par l'application.
  new RegExp(`^person/${ID}/combined_credits$`),
  // Fiche d'une personne (photo, naissance, biographie) pour l'en-tête de ces pages.
  new RegExp(`^person/${ID}$`),
];
// keywords : thèmes (Noël, super-héros, histoire vraie…) des catégories Ultra TV de l'application.
// release_dates / content_ratings : âge conseillé ; watch/providers : plateformes d'abonnement (« Aussi sur Netflix »).
const APPEND_OK = new Set(["credits", "videos", "images", "external_ids", "keywords", "release_dates", "content_ratings", "watch/providers"]);
// slim=1 (fiches lues en masse par les catégories Ultra TV) : réponse allégée côté serveur, voir slimDetails.
const SLIM_REGIONS = new Set(["CA", "US", "FR"]);
const LANG = /^[a-z]{2}(-[A-Z]{2})?$/;
const YEAR = /^(19|20)[0-9]{2}$/;
const IMG_LANG = /^[a-z]{2}(,[a-z]{2}|,null)*$/;

export const CACHE_TTL_S = 24 * 3600;

/** Renvoie { path, params } normalisés, ou null si la requête sort de la liste blanche. */
export function tmdbTarget(rest, searchParams) {
  const path = rest.replace(/^\/+/, "");
  if (!ALLOWED_PATHS.some((re) => re.test(path))) return null;
  const params = new URLSearchParams();
  const q = searchParams.get("query");
  if (q !== null) {
    if (!path.startsWith("search/") || q.trim() === "" || q.length > 120) return null;
    params.set("query", q.trim());
  } else if (path.startsWith("search/")) return null;
  for (const [k, re] of [["year", YEAR], ["first_air_date_year", YEAR], ["language", LANG], ["include_image_language", IMG_LANG], ["include_video_language", IMG_LANG]]) {
    const v = searchParams.get(k);
    if (v === null) continue;
    if (!re.test(v)) return null;
    params.set(k, v);
  }
  const app = searchParams.get("append_to_response");
  if (app !== null) {
    const parts = app.split(",");
    if (!parts.every((p) => APPEND_OK.has(p))) return null;
    params.set("append_to_response", [...new Set(parts)].sort().join(","));
  }
  const slim = searchParams.get("slim");
  if (slim !== null) {
    if (slim !== "1" || !/^(movie|tv)\/[0-9]+$/.test(path)) return null;
    params.set("slim", "1");
  }
  params.sort();
  return { path, params };
}

/**
 * Fiche allégée (slim=1) : distribution réduite aux 8 premiers rôles, équipe aux seuls réalisateurs, plateformes, âges et
 * dates de sortie limités au Canada, aux États-Unis et à la France ; images, vidéos et textes longs retirés. Une fiche de
 * film passe d'environ 100 Ko à quelques Ko : la télé en lit des milliers par jour.
 */
export function slimDetails(o) {
  const out = {};
  for (const k of ["id", "imdb_id", "genres", "release_date", "first_air_date", "vote_average", "vote_count", "popularity",
    "original_language", "origin_country", "production_countries", "belongs_to_collection", "created_by", "keywords", "external_ids"]) {
    if (o[k] !== undefined) out[k] = o[k];
  }
  if (out.belongs_to_collection) out.belongs_to_collection = { id: out.belongs_to_collection.id, name: out.belongs_to_collection.name };
  if (Array.isArray(out.created_by)) out.created_by = out.created_by.map((p) => ({ id: p.id, name: p.name }));
  if (out.external_ids) out.external_ids = { imdb_id: out.external_ids.imdb_id ?? null };
  if (o.credits) {
    out.credits = {
      cast: (o.credits.cast || []).slice(0, 8).map((p) => ({ id: p.id, name: p.name, order: p.order })),
      crew: (o.credits.crew || []).filter((p) => p.job === "Director").map((p) => ({ id: p.id, name: p.name, job: p.job })),
    };
  }
  const regions = (arr) => (arr || []).filter((r) => SLIM_REGIONS.has(r.iso_3166_1));
  if (o.release_dates) out.release_dates = { results: regions(o.release_dates.results) };
  if (o.content_ratings) out.content_ratings = { results: regions(o.content_ratings.results) };
  const wp = o["watch/providers"];
  if (wp && wp.results) {
    const res = {};
    for (const c of SLIM_REGIONS) if (wp.results[c]) res[c] = { flatrate: (wp.results[c].flatrate || []).map((p) => ({ provider_id: p.provider_id, provider_name: p.provider_name })) };
    out["watch/providers"] = { results: res };
  }
  return out;
}

/** Clé de cache : ne contient jamais la clé d'API. */
export function cacheKey(t) {
  return new Request(`https://tmdb-cache.invalid/${t.path}?${t.params}`);
}

/**
 * @param rest chemin après /api/tmdb/
 * @param fetchFn / cache injectables pour les tests
 */
export async function tmdbProxy(rest, searchParams, env, { fetchFn = timedFetch, cache = globalThis.caches?.default } = {}) {
  const t = tmdbTarget(rest, searchParams);
  if (!t) return new Response(JSON.stringify({ error: "not_allowed" }), { status: 404, headers: { "content-type": "application/json" } });
  if (!env.TMDB_READ_TOKEN && !env.TMDB_API_KEY) return new Response(JSON.stringify({ error: "tmdb_not_configured" }), { status: 503, headers: { "content-type": "application/json" } });
  const key = cacheKey(t);
  const hit = cache ? await cache.match(key) : undefined;
  if (hit) return hit;
  const up = new URL(API + t.path);
  for (const [k, v] of t.params) if (k !== "slim") up.searchParams.set(k, v);
  const headers = { accept: "application/json" };
  if (env.TMDB_READ_TOKEN) headers.authorization = `Bearer ${env.TMDB_READ_TOKEN}`;
  else up.searchParams.set("api_key", env.TMDB_API_KEY);
  let r; let body;
  try {
    r = await fetchFn(up.toString(), { headers, redirect: "manual" });
    body = await r.text();
  } catch {
    // Réseau coupé ou délai dépassé : 502 (l'appli réessaie), pas une erreur interne.
    return new Response(JSON.stringify({ error: "upstream" }), { status: 502, headers: { "content-type": "application/json", "cache-control": "no-store" } });
  }
  const ok = r.status === 200;
  if (ok && t.params.get("slim") === "1") {
    try { body = JSON.stringify(slimDetails(JSON.parse(body))); } catch { /* réponse TMDB illisible : relayée telle quelle */ }
  }
  const res = new Response(ok ? body : JSON.stringify({ error: r.status === 404 ? "not_found" : "upstream" }), {
    status: ok ? 200 : r.status === 404 ? 404 : 502,
    headers: { "content-type": "application/json", "cache-control": ok ? `public, max-age=${CACHE_TTL_S}` : "no-store" },
  });
  if (ok && cache) await cache.put(key, res.clone());
  return res;
}
