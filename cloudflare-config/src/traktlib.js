// Bibliothèque Trakt d'un compte, préparée pour les appareils : watchlist, recommandations, tendances, populaires,
// films et épisodes vus, notes, listes personnelles et lectures en pause (reprise).
//   GET /api/device/trakt/library?lang=fr
//     → { linked, updatedAt, watchlist[], recommendations[], trending[], popular[], watched{movies[], shows[]},
//         ratings{movies[], shows[]}, lists[{id, name, items[]}], playback[] }
//   watched.shows[] : { …, episodes["SxE"], lastWatchedAt } ; ratings : { …, rating 1..10 } ;
//   playback[] : { type movie|show, …, progress %, pausedAt (ms), runtime (min) | null, season?, episode? }
// Chaque titre porte ses clés de rapprochement (`keys`, voir matchKey) : titre Trakt (anglais), titre localisé et
// titre original TMDB. L'appareil n'affiche que ce que SA playlist contient (rapprochement titre + année).

import { timedFetch } from "./timedfetch.js";

const TRAKT_API = "https://api.trakt.tv";
const TMDB_API = "https://api.themoviedb.org/3/";
const USER_AGENT = "UltraTV/1.0";

export const LIB_TTL_S = 15 * 60;
const MAX_WATCHLIST = 200;
const MAX_RECS = 20; // par type
const MAX_PUBLIC = 40; // tendances / populaires, par type
const MAX_WEEKLY_MOVIES = 100; // films les plus regardés de la semaine : carrousel de l'accueil
const MAX_WATCHED_MOVIES = 1500;
const MAX_WATCHED_SHOWS = 400;
const MAX_RATINGS = 1000; // par type
const MAX_PLAYBACK = 50;
const MAX_SMART = 30; // titres par rangée intelligente
const CALENDAR_DAYS = 14; // « vient de sortir » : fenêtre passée
const IN_PROGRESS_DAYS = 180; // série « en cours » : vue il y a moins de 180 jours
const GENRE_ROWS = 2; // genres préférés mis en rangée
const GENRE_LABELS = {
  action: "Action", adventure: "Aventure", animation: "Animation", anime: "Anime", comedy: "Comédie", crime: "Policier",
  documentary: "Documentaire", drama: "Drame", family: "Famille", fantasy: "Fantastique", history: "Histoire", horror: "Horreur",
  music: "Musique", mystery: "Mystère", romance: "Romance", "science-fiction": "Science-fiction", thriller: "Thriller", war: "Guerre",
  western: "Western", superhero: "Super-héros", suspense: "Suspense", reality: "Téléréalité", "mini-series": "Mini-séries",
  "sporting-event": "Sport", crimes: "Policier",
};
const genreLabel = (g) => GENRE_LABELS[g] ?? (g.charAt(0).toUpperCase() + g.slice(1).replace(/-/g, " "));
/** Listes personnelles lues (une sous-requête chacune) et éléments gardés par liste. */
export const MAX_LISTS = 6;
export const MAX_LIST_ITEMS = 100;
/** Titres TMDB complétés par rafraîchissement (borne de sous-requêtes ; le reste suit au rafraîchissement suivant). */
// Offre gratuite : 50 sous-requêtes par appel. Au pire 21 lectures + 6 « similaires / genres » + 6 listes + 15 titres
// + 1 renouvellement de jeton = 49.
export const TMDB_PER_REFRESH = 15;
export const LANGS = new Set(["fr", "en", "es", "ar"]);

const QUALITY = new RegExp(String.raw`(?<![\p{L}\p{N}])(4k|uhd|fhd|hd|sd|hevc|h26[45]|x26[45]|multi|vostfr|vost|vff|vf|vo|truefrench|subfrench|french)(?![\p{L}\p{N}])`, "giu");

/**
 * Clé de rapprochement d'un titre : sans préfixe de catégorie (« FR - », « |FR| », « [VOD] »), sans mention de
 * qualité ni année, sans accents, « & » → « and », ponctuation → espace, sans article initial. Règle partagée avec
 * les applications : vecteurs dans test/fixtures/trakt-match-vectors.json.
 */
export function matchKey(raw) {
  let s = String(raw ?? "");
  // Préfixe en MAJUSCULES seulement (« FR - », « 4K - », « AR: ») : « Dune: Part Two » garde « Dune ».
  s = s.replace(/^\s*(\|[^|]{1,12}\||\[[^\]]{1,12}\]|[A-Z0-9]{2,4}\s*[-:|]\s*)/u, "");
  s = s.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();
  s = s.replace(QUALITY, " ");
  s = s.replace(/\(\s*(19|20)\d{2}\s*\)/g, " ");
  s = s.replace(/&/g, " and ");
  s = s.replace(/[^\p{L}\p{N}]+/gu, " ").replace(/\s+/g, " ").trim();
  const noYear = s.replace(/\s(19|20)\d{2}$/, "");
  if (noYear) s = noYear;
  s = s.replace(/^(the|le|la|les|l|el|los|las|a|an)\s+(?=\S)/, "");
  return s;
}

/** Vrai si un titre du catalogue correspond à un élément Trakt (une clé commune, années à ±1 an quand connues). */
export function titleMatches(catalogTitle, catalogYear, titles, year) {
  const k = matchKey(catalogTitle);
  if (!k) return false;
  if (catalogYear && year && Math.abs(catalogYear - year) > 1) return false;
  return titles.some((t) => matchKey(t) === k);
}

const apiHeaders = (clientId, access) => ({
  accept: "application/json", "user-agent": USER_AGENT, "trakt-api-version": "2", "trakt-api-key": clientId, authorization: `Bearer ${access}`,
});

async function traktGet(clientId, access, path, fetchFn) {
  const r = await fetchFn(`${TRAKT_API}${path}`, { headers: apiHeaders(clientId, access), redirect: "manual" });
  if (r.status === 401) throw Object.assign(new Error("unauthorized"), { unauthorized: true });
  if (r.status !== 200) throw Object.assign(new Error(`trakt ${r.status}`), { status: r.status });
  const d = await r.json();
  return Array.isArray(d) ? d : [];
}

const yearOf = (v) => (Number.isInteger(v) && v >= 1900 && v <= 2100 ? v : null);
const tmdbOf = (o) => (Number.isInteger(o?.ids?.tmdb) && o.ids.tmdb > 0 ? o.ids.tmdb : null);
const titleOf = (o) => String(o?.title ?? "").slice(0, 200);

/** Élément normalisé { type, tmdb, year, title } (tmdb peut manquer : rapprochement par titre seul). */
const item = (type, o) => ({ type, tmdb: tmdbOf(o), year: yearOf(o?.year), title: titleOf(o) });

/** Date ISO → millisecondes (0 si absente ou illisible). */
const msOf = (v) => { const t = Date.parse(typeof v === "string" ? v : ""); return Number.isFinite(t) ? t : 0; };

/** Lecture en pause (/sync/playback) normalisée, ou null. Épisode : l'élément porte le titre de la SÉRIE. */
function playbackOf(x) {
  const progress = Number(x?.progress);
  if (!Number.isFinite(progress) || progress <= 0 || progress >= 100) return null;
  const pausedAt = msOf(x.paused_at);
  const rt = (o) => (Number.isInteger(o?.runtime) && o.runtime > 0 && o.runtime < 1000 ? o.runtime : null);
  if (x.type === "movie" && x.movie) return { ...item("movie", x.movie), progress: Math.round(progress * 100) / 100, pausedAt, runtime: rt(x.movie) };
  if (x.type === "episode" && x.show && x.episode && Number.isInteger(x.episode.season) && Number.isInteger(x.episode.number)) {
    return { ...item("show", x.show), progress: Math.round(progress * 100) / 100, pausedAt, runtime: rt(x.episode), season: x.episode.season, episode: x.episode.number };
  }
  return null;
}

/** Élément d'une liste personnelle (/users/me/lists/{id}/items) : films et séries seulement. */
const listItemOf = (x) => (x?.type === "movie" && x.movie ? item("movie", x.movie) : x?.type === "show" && x.show ? item("show", x.show) : null);

/**
 * Lit Trakt (20 appels en parallèle, puis les éléments des listes personnelles) → données brutes normalisées.
 * Un appel en échec (autre qu'un refus d'accès) laisse simplement sa liste vide.
 */
export async function fetchTraktLibrary(clientId, access, fetchFn = timedFetch) {
  // Une liste en échec reste vide ; TOUTES en échec : erreur (sinon une panne de Trakt passerait pour un compte vide,
  // et ce vide serait gardé 15 min en cache).
  let failed = 0;
  const get = (p) => traktGet(clientId, access, p, fetchFn).catch((e) => {
    if (e.unauthorized) throw e;
    failed++;
    console.log(JSON.stringify({ trakt: "library", path: p.split("?")[0], status: e.status ?? "network" }));
    return [];
  });
  const first = [
    "/sync/watchlist/movies", "/sync/watchlist/shows",
    `/recommendations/movies?limit=${MAX_RECS}&ignore_collected=true&ignore_watchlisted=true`,
    `/recommendations/shows?limit=${MAX_RECS}&ignore_collected=true&ignore_watchlisted=true`,
    "/sync/watched/movies", "/sync/watched/shows?extended=full",
    `/movies/trending?limit=${MAX_PUBLIC}`, `/shows/trending?limit=${MAX_PUBLIC}`,
    `/movies/popular?limit=${MAX_PUBLIC}`, `/shows/popular?limit=${MAX_PUBLIC}`,
    "/sync/ratings/movies", "/sync/ratings/shows",
    `/sync/playback?extended=full&limit=${MAX_PLAYBACK}`,
    "/users/me/lists",
    `/movies/watched/weekly?limit=${MAX_WEEKLY_MOVIES}`, `/shows/watched/weekly?limit=${MAX_PUBLIC}`,
    `/movies/anticipated?limit=${MAX_PUBLIC}`, `/shows/anticipated?limit=${MAX_PUBLIC}`,
    `/calendars/my/shows/${new Date(Date.now() - CALENDAR_DAYS * 864e5).toISOString().slice(0, 10)}/${CALENDAR_DAYS + 1}`,
    "/sync/history/movies?limit=40&extended=full",
  ];
  const [wm, ws, rm, rs, hm, hs, tm, ts, pm, ps, qm, qs, pb, ul, watchedMovies, watchedShows, anticipatedMovies, anticipatedShows, calendar, historyMovies] = await Promise.all(first.map(get));
  if (failed === first.length) throw Object.assign(new Error("trakt indisponible"), { upstream: true });
  const watchlist = [...wm.map((x) => item("movie", x.movie)), ...ws.map((x) => item("show", x.show))]
    .filter((x) => x.title).slice(0, MAX_WATCHLIST);
  const recommendations = [...rm.map((x) => item("movie", x)), ...rs.map((x) => item("show", x))].filter((x) => x.title);
  const movies = hm.map((x) => item("movie", x.movie)).filter((x) => x.title).slice(0, MAX_WATCHED_MOVIES);
  const shows = hs.map((x) => {
    const episodes = [];
    for (const se of Array.isArray(x.seasons) ? x.seasons : []) {
      for (const ep of Array.isArray(se.episodes) ? se.episodes : []) {
        if (Number.isInteger(se.number) && Number.isInteger(ep.number)) episodes.push(`${se.number}x${ep.number}`);
      }
    }
    return { ...item("show", x.show), episodes, lastWatchedAt: msOf(x.last_watched_at) };
  }).filter((x) => x.title).slice(0, MAX_WATCHED_SHOWS);
  // Tendances (regardés en ce moment) et populaires : listes publiques, films et séries entrelacés.
  const mix = (a, b) => { const out = []; for (let i = 0; i < Math.max(a.length, b.length); i++) { if (a[i]) out.push(a[i]); if (b[i]) out.push(b[i]); } return out.filter((x) => x.title); };
  const trending = mix(tm.map((x) => item("movie", x.movie)), ts.map((x) => item("show", x.show)));
  const popular = mix(pm.map((x) => item("movie", x)), ps.map((x) => item("show", x)));
  const rated = (arr, type, key) => arr
    .map((x) => ({ ...item(type, x[key]), rating: Number.isInteger(x.rating) && x.rating >= 1 && x.rating <= 10 ? x.rating : null }))
    .filter((x) => x.title && x.rating).slice(0, MAX_RATINGS);
  const ratings = { movies: rated(qm, "movie", "movie"), shows: rated(qs, "show", "show") };
  const playback = pb.map(playbackOf).filter((x) => x && x.title)
    .sort((a, b) => b.pausedAt - a.pausedAt).slice(0, MAX_PLAYBACK);
  // Listes personnelles : les MAX_LISTS premières (ordre de Trakt), une sous-requête chacune ; une liste en échec reste vide.
  const metas = ul.map((l) => ({ id: Number.isInteger(l?.ids?.trakt) ? String(l.ids.trakt) : "", name: String(l?.name ?? "").slice(0, 100) }))
    .filter((l) => l.id && l.name).slice(0, MAX_LISTS);
  const listItems = await Promise.all(metas.map((l) =>
    traktGet(clientId, access, `/users/me/lists/${l.id}/items/movie,show?limit=${MAX_LIST_ITEMS}`, fetchFn).catch((e) => {
      if (e.unauthorized) throw e;
      return [];
    })));
  const lists = metas.map((l, i) => ({ ...l, items: listItems[i].map(listItemOf).filter((x) => x && x.title).slice(0, MAX_LIST_ITEMS) }));
  // Rangées intelligentes (selon les goûts du compte) : en cours, nouveaux épisodes, « parce que vous avez aimé », genres préférés.
  const watchedTmdb = new Set([...movies, ...shows].map((x) => x.tmdb).filter(Boolean));
  const watchedShowKeys = new Set(shows.map((x) => x.tmdb || matchKey(x.title)));
  const now = Date.now();
  const rawShows = hs.filter((x) => x?.show);
  const inProgress = rawShows.map((x) => {
    const seen = (Array.isArray(x.seasons) ? x.seasons : []).filter((se) => se.number > 0)
      .reduce((n, se) => n + (Array.isArray(se.episodes) ? se.episodes.length : 0), 0);
    const aired = x.show.aired_episodes;
    return { x, seen, aired, last: msOf(x.last_watched_at) };
  }).filter((r) => r.seen > 0 && Number.isInteger(r.aired) && r.aired > r.seen && now - r.last < IN_PROGRESS_DAYS * 864e5)
    .sort((a, b) => b.last - a.last).slice(0, MAX_SMART).map((r) => item("show", r.x.show));
  const fresh = new Map();
  for (const c of [...calendar].sort((a, b) => msOf(b.first_aired) - msOf(a.first_aired))) {
    const t = msOf(c?.first_aired);
    if (!c?.show || !t || t > now) continue;
    const it = item("show", c.show);
    const k = it.tmdb || matchKey(it.title);
    if (it.title && watchedShowKeys.has(k) && !fresh.has(k)) fresh.set(k, it);
  }
  // Genres préférés : ceux des séries vues et des 40 derniers films vus (les plus fréquents d'abord).
  const genreCount = new Map();
  for (const o of [...rawShows.map((x) => x.show), ...historyMovies.map((x) => x?.movie)]) {
    for (const g of Array.isArray(o?.genres) ? o.genres : []) if (typeof g === "string" && g !== "none") genreCount.set(g, (genreCount.get(g) || 0) + 1);
  }
  const topGenres = [...genreCount].sort((a, b) => b[1] - a[1]).slice(0, GENRE_ROWS).map(([g]) => g);
  // Titre de référence : le mieux noté (récent d'abord), à défaut le dernier vu.
  const seedOf = (rated, key, fallback) => {
    const best = rated.filter((x) => x?.[key]?.ids?.trakt && x.rating >= 8)
      .sort((a, b) => b.rating - a.rating || msOf(b.rated_at) - msOf(a.rated_at))[0]?.[key];
    return best || fallback;
  };
  const seedMovie = seedOf(qm, "movie", historyMovies.find((x) => x?.movie?.ids?.trakt)?.movie);
  const seedShow = seedOf(qs, "show", [...rawShows].sort((a, b) => msOf(b.last_watched_at) - msOf(a.last_watched_at)).find((x) => x.show.ids?.trakt)?.show);
  const pub = (p) => traktGet(clientId, access, p, fetchFn).catch((e) => { if (e.unauthorized) throw e; return []; });
  const [relMovies, relShows, ...genreData] = await Promise.all([
    seedMovie?.ids?.trakt ? pub(`/movies/${seedMovie.ids.trakt}/related?limit=${MAX_SMART}`) : [],
    seedShow?.ids?.trakt ? pub(`/shows/${seedShow.ids.trakt}/related?limit=${MAX_SMART}`) : [],
    ...topGenres.flatMap((g) => [pub(`/movies/popular?genres=${encodeURIComponent(g)}&limit=${MAX_PUBLIC}`), pub(`/shows/popular?genres=${encodeURIComponent(g)}&limit=${MAX_PUBLIC}`)]),
  ]);
  const unseen = (arr, type) => arr.map((x) => item(type, x)).filter((x) => x.title && !(x.tmdb && watchedTmdb.has(x.tmdb)));
  const smart = [
    { id: "chart-in-progress", name: "Séries en cours", items: inProgress },
    { id: "chart-new-episodes", name: "Nouveaux épisodes de vos séries", items: [...fresh.values()].slice(0, MAX_SMART) },
    { id: "chart-because-show", name: `Parce que vous avez aimé ${seedShow?.title ?? ""}`, items: seedShow ? unseen(relShows, "show").slice(0, MAX_SMART) : [] },
    { id: "chart-because-movie", name: `Parce que vous avez aimé ${seedMovie?.title ?? ""}`, items: seedMovie ? unseen(relMovies, "movie").slice(0, MAX_SMART) : [] },
    ...topGenres.map((g, i) => ({
      id: `chart-genre-${g}`, name: `${genreLabel(g)} pour vous`,
      items: mix(unseen(genreData[2 * i] || [], "movie"), unseen(genreData[2 * i + 1] || [], "show")).slice(0, MAX_SMART),
    })),
  ].filter((l) => l.items.length);
  const chart = (id, name, data, type) => ({ id, name, items: data.map((x) => item(type, x[type])).filter((x) => x.title) });
  lists.push(...[
    chart("chart-watched-movies", "Films les plus regardés cette semaine", watchedMovies, "movie"),
    chart("chart-watched-shows", "Séries les plus regardées cette semaine", watchedShows, "show"),
    chart("chart-anticipated-movies", "Films les plus attendus", anticipatedMovies, "movie"),
    chart("chart-anticipated-shows", "Séries les plus attendues", anticipatedShows, "show"),
  ].filter((l) => l.items.length));
  lists.unshift(...smart);
  return { watchlist, recommendations, watched: { movies, shows }, trending, popular, ratings, lists, playback };
}

/** Classement public Trakt (et non une liste de l'utilisateur) : même forme qu'une liste, identifiant « chart-… ». */
export const isChart = (l) => String(l?.id ?? "").startsWith("chart-");

/** Titres localisé + original d'un élément TMDB, ou null. */
export async function tmdbTitles(env, type, tmdb, lang, fetchFn = timedFetch) {
  if (!env.TMDB_READ_TOKEN && !env.TMDB_API_KEY) return null;
  const up = new URL(`${TMDB_API}${type === "movie" ? "movie" : "tv"}/${tmdb}`);
  up.searchParams.set("language", lang);
  const headers = { accept: "application/json" };
  if (env.TMDB_READ_TOKEN) headers.authorization = `Bearer ${env.TMDB_READ_TOKEN}`;
  else up.searchParams.set("api_key", env.TMDB_API_KEY);
  try {
    const r = await fetchFn(up.toString(), { headers, redirect: "manual" });
    if (r.status !== 200) return null;
    const d = await r.json();
    return [d.title ?? d.name, d.original_title ?? d.original_name].filter((t) => typeof t === "string" && t).map((t) => t.slice(0, 200));
  } catch { return null; }
}

/**
 * Complète les titres (dictionnaire `known` : "m123" / "s456" → [titres]) : au plus TMDB_PER_REFRESH nouveaux par
 * appel, priorité watchlist puis recommandations puis vus. Renvoie le dictionnaire mis à jour.
 */
export async function enrichTitles(env, lib, known, lang, fetchFn = timedFetch) {
  const dict = { ...known };
  // Budget TMDB partagé : ce que l'utilisateur a choisi d'abord (watchlist, reprises, listes), le public ensuite.
  const order = [
    ...lib.watchlist, ...(lib.playback || []), ...(lib.lists || []).filter((l) => !isChart(l)).flatMap((l) => l.items), ...lib.recommendations,
    // Le carrousel de l'accueil d'abord : sans leur titre français, ces films ne sont pas retrouvés dans la playlist.
    ...(lib.lists || []).filter((l) => l.id === "chart-watched-movies").flatMap((l) => l.items),
    ...(lib.trending || []), ...(lib.popular || []), ...(lib.lists || []).filter(isChart).flatMap((l) => l.items), ...lib.watched.shows, ...lib.watched.movies,
    ...(lib.ratings?.movies || []), ...(lib.ratings?.shows || []),
  ];
  const todo = [];
  const seen = new Set();
  for (const x of order) {
    if (!x.tmdb) continue;
    const k = `${x.type === "movie" ? "m" : "s"}${x.tmdb}`;
    if (dict[k] || seen.has(k)) continue;
    seen.add(k);
    todo.push({ k, x });
    if (todo.length >= TMDB_PER_REFRESH) break;
  }
  const got = await Promise.all(todo.map(({ x }) => tmdbTitles(env, x.type, x.tmdb, lang, fetchFn)));
  todo.forEach(({ k }, i) => { if (got[i]) dict[k] = got[i]; });
  return dict;
}

/** Réponse pour l'appareil : chaque élément porte ses clés de rapprochement (dédoublonnées, non vides). */
export function libraryForDevice(lib, dict, updatedAt) {
  const keysOf = (x) => {
    const extra = x.tmdb ? dict[`${x.type === "movie" ? "m" : "s"}${x.tmdb}`] || [] : [];
    return [...new Set([x.title, ...extra].map(matchKey).filter(Boolean))];
  };
  const out = (x) => ({ type: x.type, tmdb: x.tmdb, year: x.year, title: x.title, keys: keysOf(x) });
  return {
    linked: true,
    updatedAt,
    watchlist: lib.watchlist.map(out),
    recommendations: lib.recommendations.map(out),
    trending: (lib.trending || []).map(out),
    popular: (lib.popular || []).map(out),
    watched: {
      movies: lib.watched.movies.map(out),
      shows: lib.watched.shows.map((x) => ({ ...out(x), episodes: x.episodes, lastWatchedAt: x.lastWatchedAt || 0 })),
    },
    ratings: {
      movies: (lib.ratings?.movies || []).map((x) => ({ ...out(x), rating: x.rating })),
      shows: (lib.ratings?.shows || []).map((x) => ({ ...out(x), rating: x.rating })),
    },
    lists: (lib.lists || []).map((l) => ({ id: l.id, name: l.name, items: l.items.map(out) })),
    playback: (lib.playback || []).map((x) => ({
      ...out(x), progress: x.progress, pausedAt: x.pausedAt, runtime: x.runtime ?? null,
      ...(x.type === "show" ? { season: x.season, episode: x.episode } : {}),
    })),
  };
}

