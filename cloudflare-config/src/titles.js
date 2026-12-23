// Partage « titre du catalogue → identifiant TMDB » (table title_ids, migration 0005). Chaque appareil retrouvait les
// identifiants de son côté, pas toujours les mêmes : la télé et le téléphone affichaient des notes différentes pour un
// même film. Le premier identifiant déposé gagne (INSERT OR IGNORE), tous les appareils convergent ensuite vers lui.
// Le titre est la clé exacte, sans normalisation côté serveur.

import { json, readJson } from "./http.js";

/** Lignes par page de la lecture. */
export const TITLES_PAGE = 2000;
/** Titres acceptés par envoi. */
export const TITLES_BATCH = 500;
/** Au-delà, plus rien n'est ajouté (place de la base gratuite). Lu sur MAX(id) : aucun COUNT coûteux. */
export const TITLES_MAX = 400_000;
/** 500 titres de 200 caractères, même entièrement échappés en \uXXXX. */
const MAX_BODY = 700 * 1024;
const TMDB_MAX = 2 ** 31 - 1;

/** Base en panne ou table pas encore créée : une vraie erreur, jamais une liste vide que l'appli prendrait pour vraie. */
function down(e) {
  console.error("title_ids:", e?.message);
  const missing = /no such table/i.test(String(e?.message));
  return json({ error: missing ? "titles_not_ready" : "upstream", retryAfter: 300 }, missing ? 503 : 502, { "retry-after": "300" });
}

/**
 * GET /api/titles?after=<id> → { next, last, t: [[kind, title, year, tmdb], …] }, trié par id.
 * `next` : non nul seulement si la page est pleine ; `last` : plus grand id lu ; rien de neuf : `after`, ou le
 * dernier id de la table s'il est plus petit (table recréée : l'appli repart alors du début).
 * Le tableau est assemblé par SQLite et recopié tel quel : 10 ms de calcul au plus sur l'offre gratuite.
 */
export async function listTitles(sp, env, { page = TITLES_PAGE } = {}) {
  const raw = sp.get("after") ?? "0";
  if (!/^[0-9]{1,15}$/.test(raw)) return json({ error: "invalid" }, 400);
  const after = Number(raw);
  let row;
  try {
    row = await env.DB.prepare(
      "SELECT json_group_array(json_array(kind, title, year, tmdb)) AS t, max(id) AS last, count(*) AS n, (SELECT max(id) FROM title_ids) AS top FROM (SELECT id, kind, title, year, tmdb FROM title_ids WHERE id > ? ORDER BY id LIMIT ?)",
    ).bind(after, page).first();
  } catch (e) { return down(e); }
  const last = row?.n ? row.last : Math.min(after, row?.top ?? 0);
  return new Response(`{"next":${row?.n === page ? last : "null"},"last":${last},"t":${row?.t || "[]"}}`, {
    status: 200, headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

const validEntry = (e) => Array.isArray(e) && e.length === 3
  && typeof e[0] === "string" && e[0].length >= 1 && e[0].length <= 200 && !/[\p{Cc}\p{Cs}]/u.test(e[0])
  && Number.isInteger(e[1]) && (e[1] === 0 || (e[1] >= 1870 && e[1] <= 2100))
  && Number.isInteger(e[2]) && e[2] >= 1 && e[2] <= TMDB_MAX;

/** POST /api/titles {"kind": "movie"|"tv", "t": [[title, year, tmdb], …]} → {"ok": true}. Un seul élément faux : tout est refusé. */
export async function addTitles(req, env, { max = TITLES_MAX } = {}) {
  const body = await readJson(req, MAX_BODY);
  if (body.error) return body.error;
  const { kind, t } = body.value;
  if ((kind !== "movie" && kind !== "tv") || !Array.isArray(t) || t.length < 1 || t.length > TITLES_BATCH || !t.every(validEntry)) return json({ error: "invalid" }, 400);
  try {
    const top = await env.DB.prepare("SELECT max(id) AS m FROM title_ids").first();
    if ((top?.m ?? 0) >= max) return json({ error: "titles_full" }, 507);
    // Une seule requête. Les titres déjà connus sont écartés AVANT l'insertion : AUTOINCREMENT sauterait sinon un id à
    // chaque doublon (et MAX(id) ne dirait plus la taille). GROUP BY : doublons à l'intérieur du même envoi (le 1er gagne).
    await env.DB.prepare(
      "INSERT OR IGNORE INTO title_ids (kind, title, year, tmdb) " +
      "SELECT ?1, n.title, n.year, n.tmdb FROM (SELECT json_extract(value, '$[0]') AS title, json_extract(value, '$[1]') AS year, json_extract(value, '$[2]') AS tmdb, min(key) AS pos FROM json_each(?2) GROUP BY 1, 2) AS n " +
      "WHERE NOT EXISTS (SELECT 1 FROM title_ids AS x WHERE x.kind = ?1 AND x.title = n.title AND x.year = n.year) ORDER BY n.pos",
    ).bind(kind, JSON.stringify(t)).run();
  } catch (e) { return down(e); }
  return json({ ok: true });
}
