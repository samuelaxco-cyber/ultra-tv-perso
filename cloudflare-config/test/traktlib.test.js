import { describe, expect, it, vi } from "vitest";
import { matchKey, titleMatches, fetchTraktLibrary, enrichTitles, libraryForDevice, TMDB_PER_REFRESH } from "../src/traktlib.js";
import vectors from "./fixtures/trakt-match-vectors.json";
import { call, newAccount, pairDevice, bearer, freshIp } from "./helpers.js";

const res = (status, body) => new Response(JSON.stringify(body), { status });

describe("matchKey (vecteurs partagés avec les applications)", () => {
  it.each(vectors.keys)("%s → %s", (raw, key) => expect(matchKey(raw)).toBe(key));
  it.each(vectors.matches.map((m) => [m.catalog, m.catalogYear, m]))("rapprochement %s (%s)", (_c, _y, m) =>
    expect(titleMatches(m.catalog, m.catalogYear, m.titles, m.year)).toBe(m.match));
});

describe("bibliothèque Trakt", () => {
  const trakt = {
    "/sync/watchlist/movies": [{ movie: { title: "Alien", year: 1979, ids: { tmdb: 348 } } }],
    "/sync/watchlist/shows": [{ show: { title: "Money Heist", year: 2017, ids: { tmdb: 71446 } } }],
    "/recommendations/movies": [{ title: "Aliens", year: 1986, ids: { tmdb: 679 } }],
    "/recommendations/shows": [],
    "/sync/watched/movies": [{ movie: { title: "Dune", year: 2021, ids: { tmdb: 438631 } } }],
    "/sync/watched/shows": [{ show: { title: "Lost", year: 2004, ids: { tmdb: 4607 } }, seasons: [{ number: 1, episodes: [{ number: 1 }, { number: 2 }] }] }],
  };
  const fetchTrakt = vi.fn(async (u) => { const p = new URL(u).pathname; return res(200, trakt[p] ?? []); });

  it("six listes lues et normalisées", async () => {
    const lib = await fetchTraktLibrary("CID", "TOK", fetchTrakt);
    expect(lib.watchlist).toEqual([{ type: "movie", tmdb: 348, year: 1979, title: "Alien" }, { type: "show", tmdb: 71446, year: 2017, title: "Money Heist" }]);
    expect(lib.recommendations[0]).toMatchObject({ type: "movie", tmdb: 679 });
    expect(lib.watched.shows[0].episodes).toEqual(["1x1", "1x2"]);
    expect(fetchTrakt.mock.calls[0][1].headers.authorization).toBe("Bearer TOK");
  });
  it("accès refusé : remonté ; autre échec : liste vide", async () => {
    await expect(fetchTraktLibrary("C", "T", async () => res(401, {}))).rejects.toMatchObject({ unauthorized: true });
    const lib = await fetchTraktLibrary("C", "T", async (u) => (u.includes("watchlist/movies") ? res(500, {}) : res(200, [])));
    expect(lib.watchlist).toEqual([]);
  });
  it("titres localisés TMDB : bornés par rafraîchissement, priorité à la watchlist, clés pour l'appareil", async () => {
    const lib = await fetchTraktLibrary("CID", "TOK", fetchTrakt);
    const tmdb = vi.fn(async (u) => res(200, u.includes("/tv/71446") ? { name: "La casa de papel", original_name: "La casa de papel" } : { title: "Titre FR", original_title: "Original" }));
    const dict = await enrichTitles({ TMDB_READ_TOKEN: "T" }, lib, {}, "fr", tmdb);
    expect(dict.s71446).toEqual(["La casa de papel", "La casa de papel"]);
    expect(String(tmdb.mock.calls[0][0])).toContain("language=fr");
    const out = libraryForDevice(lib, dict, 1);
    expect(out.watchlist[1].keys).toEqual(["money heist", "casa de papel"]);
    expect(out.watched.shows[0].episodes).toEqual(["1x1", "1x2"]);
    // Déjà connus : aucun nouvel appel.
    const again = vi.fn();
    await enrichTitles({ TMDB_READ_TOKEN: "T" }, lib, dict, "fr", again);
    expect(again).not.toHaveBeenCalled();
  });
  it("au plus TMDB_PER_REFRESH appels TMDB par rafraîchissement", async () => {
    const many = { watchlist: Array.from({ length: 80 }, (_, i) => ({ type: "movie", tmdb: i + 1, year: 2000, title: `T${i}` })), recommendations: [], watched: { movies: [], shows: [] } };
    const tmdb = vi.fn(async () => res(200, { title: "x" }));
    const dict = await enrichTitles({ TMDB_READ_TOKEN: "T" }, many, {}, "fr", tmdb);
    expect(tmdb).toHaveBeenCalledTimes(TMDB_PER_REFRESH);
    expect(Object.keys(dict)).toHaveLength(TMDB_PER_REFRESH);
  });
  it("tendances et populaires : films et séries entrelacés, transmis à l'appareil", async () => {
    const f = async (u) => {
      const p = new URL(u).pathname;
      if (p === "/movies/trending") return res(200, [{ movie: { title: "M1", year: 2026, ids: { tmdb: 1 } } }, { movie: { title: "M2", year: 2026, ids: { tmdb: 2 } } }]);
      if (p === "/shows/trending") return res(200, [{ show: { title: "S1", year: 2025, ids: { tmdb: 3 } } }]);
      if (p === "/movies/popular") return res(200, [{ title: "P1", year: 2010, ids: { tmdb: 4 } }]);
      if (p === "/shows/popular") return res(200, [{ title: "PS1", year: 2008, ids: { tmdb: 5 } }]);
      return res(200, []);
    };
    const lib = await fetchTraktLibrary("C", "T", f);
    expect(lib.trending.map((x) => x.title)).toEqual(["M1", "S1", "M2"]);
    expect(lib.popular.map((x) => `${x.type}:${x.title}`)).toEqual(["movie:P1", "show:PS1"]);
    const out = libraryForDevice(lib, {}, 1);
    expect(out.trending[1]).toEqual({ type: "show", tmdb: 3, year: 2025, title: "S1", keys: ["s1"] });
    expect(out.popular).toHaveLength(2);
  });
  it("prépare les classements hebdomadaires et les titres attendus", async () => {
    const f = async (u) => {
      const p = new URL(u).pathname;
      if (p === "/movies/watched/weekly") return res(200, [{ movie: { title: "Film", year: 2024, ids: { tmdb: 12 } } }]);
      if (p === "/shows/anticipated") return res(200, [{ show: { title: "Série", year: 2025, ids: { tmdb: 13 } } }]);
      return res(200, []);
    };
    const lib = await fetchTraktLibrary("C", "T", f);
    const out = libraryForDevice(lib, {}, 1);
    expect(out.lists.find((l) => l.id === "chart-watched-movies").items[0].title).toBe("Film");
    expect(out.lists.find((l) => l.id === "chart-anticipated-shows").items[0].type).toBe("show");
  });
  it("rangées intelligentes : en cours, nouveaux épisodes, parce que vous avez aimé, genres préférés", async () => {
    const day = new Date().toISOString();
    const show = (title, tmdb, trakt, extra = {}) => ({ title, year: 2020, ids: { tmdb, trakt }, genres: ["thriller", "drama"], ...extra });
    const t = {
      "/sync/watched/shows": [
        { show: show("En cours", 1, 11, { aired_episodes: 10 }), seasons: [{ number: 1, episodes: [{ number: 1 }, { number: 2 }] }], last_watched_at: day },
        { show: show("Terminée", 2, 12, { aired_episodes: 1 }), seasons: [{ number: 1, episodes: [{ number: 1 }] }], last_watched_at: day },
      ],
      "/sync/ratings/shows": [{ rating: 9, rated_at: day, show: { title: "Fav", year: 2019, ids: { tmdb: 3, trakt: 13 } } }],
      "/sync/history/movies": [{ movie: { title: "Film vu", year: 2021, ids: { tmdb: 4, trakt: 14 }, genres: ["thriller"] } }],
      "/calendars/my/shows/": null,
      "/shows/13/related": [{ title: "Proche", year: 2020, ids: { tmdb: 5, trakt: 15 } }, { title: "Terminée", year: 2020, ids: { tmdb: 2, trakt: 12 } }],
      "/movies/14/related": [{ title: "Film proche", year: 2021, ids: { tmdb: 6, trakt: 16 } }],
      "/movies/popular": [{ title: "Pop film", year: 2022, ids: { tmdb: 7, trakt: 17 } }],
      "/shows/popular": [{ title: "Pop série", year: 2022, ids: { tmdb: 8, trakt: 18 } }],
    };
    const f = async (u) => {
      const p = new URL(u).pathname;
      if (p.startsWith("/calendars/my/shows/")) return res(200, [
        { first_aired: day, episode: { season: 1, number: 3 }, show: show("En cours", 1, 11) },
        { first_aired: day, episode: { season: 1, number: 1 }, show: show("Inconnue", 99, 199) },
        { first_aired: new Date(Date.now() + 864e5).toISOString(), episode: { season: 1, number: 4 }, show: show("Terminée", 2, 12) },
      ]);
      return res(200, t[p] ?? []);
    };
    const lib = await fetchTraktLibrary("C", "T", f);
    const by = (id) => lib.lists.find((l) => l.id === id);
    expect(by("chart-in-progress").items.map((x) => x.title)).toEqual(["En cours"]);
    expect(by("chart-new-episodes").items.map((x) => x.title)).toEqual(["En cours"]);
    expect(by("chart-because-show").name).toBe("Parce que vous avez aimé Fav");
    expect(by("chart-because-show").items.map((x) => x.title)).toEqual(["Proche"]); // la série déjà vue est écartée
    expect(by("chart-because-movie").items.map((x) => x.title)).toEqual(["Film proche"]);
    expect(by("chart-genre-thriller").name).toBe("Thriller pour vous");
    expect(by("chart-genre-thriller").items.map((x) => x.title)).toEqual(["Pop film", "Pop série"]);
    expect(lib.lists[0].id).toBe("chart-in-progress"); // les rangées intelligentes passent en premier
  });
  it("titres français : les listes de l'utilisateur et ses recommandations passent avant les classements publics", async () => {
    const mk = (n, from) => Array.from({ length: n }, (_, i) => ({ type: "movie", tmdb: from + i, title: `T${from + i}` }));
    const lib = { watchlist: [], watched: { movies: [], shows: [] }, recommendations: mk(5, 100),
      lists: [{ id: "chart-watched-movies", items: mk(40, 1) }, { id: "77", items: mk(5, 200) }] };
    const asked = [];
    await enrichTitles({ TMDB_READ_TOKEN: "t" }, lib, {}, "fr", async (u) => { asked.push(Number(new URL(u).pathname.split("/").pop())); return res(200, { title: "x" }); });
    expect(asked).toHaveLength(TMDB_PER_REFRESH);
    expect(asked.slice(0, 10)).toEqual([200, 201, 202, 203, 204, 100, 101, 102, 103, 104]);
  });
  it("films les plus regardés de la semaine : 100 titres, dans l'ordre, et leurs titres français avant les tendances", async () => {
    const asked = [];
    const f = async (u) => {
      const url = new URL(u); asked.push(url.pathname + url.search);
      return res(200, url.pathname === "/movies/watched/weekly" ? Array.from({ length: 100 }, (_, i) => ({ watcher_count: 100 - i, movie: { title: `W${i}`, year: 2026, ids: { tmdb: i + 1 } } })) : []);
    };
    const lib = await fetchTraktLibrary("C", "T", f);
    expect(asked).toContain("/movies/watched/weekly?limit=100");
    const items = lib.lists.find((l) => l.id === "chart-watched-movies").items;
    expect([items.length, items[0].title, items[99].title]).toEqual([100, "W0", "W99"]);
    lib.trending = [{ type: "movie", tmdb: 999, title: "Tendance" }];
    const tmdb = [];
    await enrichTitles({ TMDB_READ_TOKEN: "t" }, lib, {}, "fr", async (u) => { tmdb.push(Number(new URL(u).pathname.split("/").pop())); return res(200, { title: "x" }); });
    expect(tmdb[0]).toBe(1);
    expect(tmdb.includes(999)).toBe(false);
  });
  it("route appareil : compte non relié → linked:false ; sans jeton → 401", async () => {
    const acct = await newAccount();
    const dev = await pairDevice(acct, "Salon");
    const r = await call("/api/device/trakt/library?lang=fr", { ip: freshIp(), headers: bearer(dev.token) });
    expect(await r.json()).toEqual({ linked: false });
    expect((await call("/api/device/trakt/library", { ip: freshIp() })).status).toBe(401);
  });
});
