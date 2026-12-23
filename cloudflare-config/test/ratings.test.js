import { describe, it, expect, vi } from "vitest";
import { ratingsTarget, parseOmdb, ratingsProxy, knownRatings } from "../src/ratings.js";
import { call, freshIp } from "./helpers.js";
import { env as realEnv } from "cloudflare:workers";

const sp = (s) => new URL("https://x.test/?" + s).searchParams;
const memCache = () => { const m = new Map(); return { match: async (k) => m.get(k.url)?.clone(), put: async (k, r) => { m.set(k.url, r); } }; };
const OMDB = { Response: "True", imdbRating: "8.8", imdbVotes: "2,512,331", Metascore: "74",
  Ratings: [{ Source: "Internet Movie Database", Value: "8.8/10" }, { Source: "Rotten Tomatoes", Value: "87%" }, { Source: "Metacritic", Value: "74/100" }] };

describe("ratingsTarget", () => {
  it("accepte tmdb ou titre + année", () => {
    expect(ratingsTarget(sp("kind=movie&tmdb=27205"))).toEqual({ kind: "movie", tmdb: 27205, title: "", year: null });
    expect(ratingsTarget(sp("kind=tv&title=Dark&year=2017"))).toEqual({ kind: "tv", tmdb: null, title: "Dark", year: 2017 });
  });
  it.each(["kind=person&tmdb=1", "kind=movie", "kind=movie&tmdb=0", "kind=movie&tmdb=abc", "kind=movie&title=x&year=12"])("refuse %s", (q) =>
    expect(ratingsTarget(sp(q))).toBeNull());
});

describe("parseOmdb", () => {
  it("lit IMDb, votes, Rotten Tomatoes et Metacritic", () =>
    expect(parseOmdb(OMDB)).toEqual({ imdb: 8.8, imdbVotes: 2512331, rt: 87, mc: 74 }));
  it("N/A ou introuvable : null", () => {
    expect(parseOmdb({ Response: "False", Error: "Incorrect IMDb ID." })).toBeNull();
    expect(parseOmdb({ Response: "True", imdbRating: "N/A", Ratings: [] })).toBeNull();
  });
});

describe("ratingsProxy", () => {
  const env = { OMDB_API_KEY: "k", TRAKT_CLIENT_ID: "c", TMDB_READ_TOKEN: "t" };
  const DAY = 86400e3;
  const memStore = () => { const m = new Map(); return { m, get: async (k) => structuredClone(m.get(k) ?? null), put: async (k, v) => { m.set(k, structuredClone(v)); } }; };
  /** Services simulés ; chaque réponse se remplace. Compte les appels par service. */
  const net = (o = {}) => {
    const n = { tmdb: 0, trakt: 0, omdb: 0 };
    const answer = (v) => { const x = typeof v === "function" ? v() : v; return x instanceof Response ? x : new Response(JSON.stringify(x), { status: 200 }); };
    const fetchFn = vi.fn(async (u) => {
      const h = new URL(u).hostname;
      if (h === "api.themoviedb.org") { n.tmdb++; return answer(String(u).includes("/search/") ? o.search ?? { results: [{ id: 27205 }] } : o.tmdb ?? { imdb_id: "tt1375666" }); }
      if (h === "api.trakt.tv") { n.trakt++; return answer(o.trakt ?? [{ movie: { rating: 8.2, votes: 900 } }]); }
      n.omdb++; return answer(o.omdb ?? OMDB);
    });
    return { n, fetchFn, o };
  };
  const ask = async (x, store, opts = {}, q = "kind=movie&tmdb=27205", e = env) => {
    const r = await ratingsProxy(sp(q), e, { fetchFn: x.fetchFn, cache: memCache(), store, ...opts });
    return { status: r.status, body: await r.json() };
  };
  const down = () => new Response("", { status: 503 });
  const ALL = { trakt: 8.2, imdb: 8.8, imdbVotes: 2512331, rt: 87, mc: 74, imdbId: "tt1375666" };

  it("quatre sources, puis gardées 7 jours sans aucune requête", async () => {
    const x = net(), store = memStore();
    expect(await ask(x, store, { now: 1e12 })).toEqual({ status: 200, body: { ratings: ALL } });
    expect((await ask(x, store, { now: 1e12 + 6 * DAY })).body).toEqual({ ratings: ALL });
    expect(x.n).toEqual({ tmdb: 1, trakt: 1, omdb: 1 });
    await ask(x, store, { now: 1e12 + 8 * DAY });
    expect(x.n).toEqual({ tmdb: 1, trakt: 2, omdb: 2 });           // identifiant IMDb gardé
  });
  it("la même fiche par titre ou par identifiant partage la même note", async () => {
    const x = net(), store = memStore();
    await ask(x, store);
    expect((await ask(x, store, {}, "kind=movie&title=Inception&year=2010")).body.ratings).toEqual(ALL);
    expect(x.n.omdb).toBe(1);
  });
  it("Trakt reçoit un user-agent (refusé sinon)", async () => {
    const x = net(); await ask(x, memStore());
    const c = x.fetchFn.mock.calls.find(([u]) => u.includes("api.trakt.tv"));
    expect(c[1].headers["user-agent"]).toBeTruthy();
  });
  it("une source absente est omise, jamais à zéro", async () => {
    const x = net({ trakt: [], omdb: { Response: "True", imdbRating: "7.1", Ratings: [] } });
    expect((await ask(x, memStore())).body).toEqual({ ratings: { imdb: 7.1, imdbId: "tt1375666" } });
  });
  it("une note Trakt de quelques votes n'est pas une note", async () => {
    const x = net({ trakt: [{ movie: { rating: 10, votes: 2 } }] });
    expect((await ask(x, memStore())).body.ratings.trakt).toBeUndefined();
  });
  it("aucune note nulle part : null, gardé", async () => {
    const x = net({ trakt: [], omdb: { Response: "False", Error: "Incorrect IMDb ID." } }), store = memStore();
    expect(await ask(x, store)).toEqual({ status: 200, body: { ratings: null } });
    await ask(x, store);
    expect(x.n.omdb).toBe(1);
  });
  it("budget du jour épuisé : Trakt seul, partiel ; OMDb jamais appelé ; complété le lendemain sans relire Trakt", async () => {
    const x = net(), store = memStore();
    const r = await ask(x, store, { allowOmdb: async () => ({ ok: false, retryAfter: 5000 }), now: 1e12 });
    expect(r).toEqual({ status: 200, body: { ratings: { trakt: 8.2, imdbId: "tt1375666" }, partial: true, quota: true, retryAfter: 5000 } });
    expect(x.n.omdb).toBe(0);
    expect((await ask(x, store, { now: 1e12 + DAY })).body).toEqual({ ratings: ALL });
    expect(x.n).toEqual({ tmdb: 1, trakt: 1, omdb: 1 });
  });
  it("quota et rien d'autre : 429, pas un faux « aucune note »", async () => {
    const r = await ask(net({ trakt: [] }), memStore(), { allowOmdb: async () => false });
    expect(r.status).toBe(429);
    expect(r.body.retryAfter).toBeGreaterThan(0);
  });
  it.each([
    ["message d'OMDb", () => new Response(JSON.stringify({ Response: "False", Error: "Request limit reached!" }), { status: 200 })],
    ["statut 401", () => new Response(JSON.stringify({ Response: "False", Error: "Request limit reached!" }), { status: 401 })],
  ])("OMDb refuse par quota (%s) : partiel, réessai dans une heure", async (_, omdb) => {
    expect((await ask(net({ omdb }), memStore())).body).toMatchObject({ partial: true, quota: true, retryAfter: 3600, ratings: { trakt: 8.2 } });
  });
  it("OMDb en panne : l'ancienne valeur reste, signalée partielle, puis se renouvelle", async () => {
    const x = net(), store = memStore();
    await ask(x, store, { now: 1e12 });
    x.o.omdb = down;
    expect((await ask(x, store, { now: 1e12 + 8 * DAY })).body).toMatchObject({ ratings: ALL, partial: true, retryAfter: 300 });
    x.o.omdb = { ...OMDB, imdbRating: "9.0" };
    const r = await ask(x, store, { now: 1e12 + 8 * DAY + 400e3 });
    expect(r.body.ratings.imdb).toBe(9);
    expect(r.body.partial).toBeUndefined();
  });
  it("Trakt en panne : notes OMDb partielles, OMDb pas redemandé ensuite", async () => {
    const x = net({ trakt: down }), store = memStore();
    expect((await ask(x, store)).body).toMatchObject({ partial: true, ratings: { imdb: 8.8, rt: 87, mc: 74 } });
    x.o.trakt = [{ movie: { rating: 8.2, votes: 900 } }];
    expect((await ask(x, store)).body).toEqual({ ratings: ALL });
    expect(x.n.omdb).toBe(1);
  });
  it("TMDB en panne : jamais gardé comme « sans note »", async () => {
    const x = net({ tmdb: down }), store = memStore();
    expect((await ask(x, store)).body).toMatchObject({ partial: true, ratings: { trakt: 8.2 } });
    x.o.tmdb = { imdb_id: "tt1375666" };
    expect((await ask(x, store)).body).toEqual({ ratings: ALL });
    expect((await ask(net({ search: down }), memStore(), {}, "kind=movie&title=X")).status).toBe(502);
  });
  it("titre introuvable : null", async () =>
    expect((await ask(net({ search: { results: [] } }), memStore(), {}, "kind=tv&title=Zzz")).body).toEqual({ ratings: null }));
  it("tout en panne : 502 ; stockage en panne : la note sort quand même", async () => {
    expect((await ask(net({ trakt: down, omdb: down }), memStore())).status).toBe(502);
    const broken = { get: async () => { throw new Error("d1"); }, put: async () => { throw new Error("d1"); } };
    expect((await ask(net(), broken)).body).toEqual({ ratings: ALL });
  });
  it("sans aucune clé de notes : 503", async () =>
    expect((await ask(net(), memStore(), {}, "kind=movie&tmdb=1", { TMDB_READ_TOKEN: "t" })).status).toBe(503));
  it("stockage réel du Worker : relu par un second appareil", async () => {
    const x = net();
    const opt = { fetchFn: x.fetchFn, cache: memCache() };
    const e = { ...env, DB: realEnv.DB, CONFIG: realEnv.CONFIG };
    await ratingsProxy(sp("kind=movie&tmdb=998877"), e, opt);
    expect((await (await ratingsProxy(sp("kind=movie&tmdb=998877"), e, opt)).json()).ratings).toEqual(ALL);
    expect(x.n.omdb).toBe(1);
  });
});

describe("/api/ratings : authentification", () => {
  it("sans jeton : 401", async () => expect((await call("/api/ratings?kind=movie&tmdb=1", { ip: freshIp() })).status).toBe(401));
});

describe("/api/ratings/all : notes déjà connues, d'un coup", () => {
  const DAY = 86400e3;
  const e = { ...realEnv, TRAKT_CLIENT_ID: "c", OMDB_API_KEY: "k" };
  const put = (k, v, at) => realEnv.DB.prepare("INSERT OR REPLACE INTO kv_docs (k, v, exp) VALUES (?, ?, ?)").bind(k, JSON.stringify(v), at + 90 * DAY).run();
  const all = async (q, o) => { const r = await knownRatings(sp(q), e, o); return { status: r.status, body: await r.json() }; };
  it("pages complètes, sans doublon ni autre document", async () => {
    const now = 2e12;
    const doc = (v) => ({ t: { at: now - DAY, v }, o: { at: now - DAY, v: { imdb: 7.1 } }, i: "tt1" });
    await put("rt:movie:900001", doc(8.1), now - DAY); await put("rt:movie:900002", doc(8.2), now - DAY); await put("rt:tv:900003", doc(8.3), now - DAY);
    await put("rtx:secret", { non: 1 }, now); await put("acct:secret", { non: 1 }, now);
    const got = {}; let after = "", pages = 0;
    do { const { body } = await all(`since=0${after ? "&after=" + after : ""}`, { now, page: 2 }); Object.assign(got, body.r); after = body.next; pages++; expect(body.src).toBe("to"); expect(body.now).toBe(now); } while (after && pages < 9);
    expect(Object.keys(got)).toEqual(["movie:900001", "movie:900002", "tv:900003"]);
    expect(got["tv:900003"]).toEqual(doc(8.3));
  });
  it("seulement ce qui a été écrit depuis ; jamais un document expiré", async () => {
    const now = 2e12;
    await put("rt:movie:900001", { t: { at: 1, v: 5 } }, now - 100 * DAY);
    await put("rt:movie:900002", { t: { at: 1, v: 5 } }, now - 3 * DAY); await put("rt:tv:900003", { t: { at: 1, v: 6 } }, now - 1000);
    expect(Object.keys((await all("since=0", { now })).body.r)).toEqual(["movie:900002", "tv:900003"]);
    expect(Object.keys((await all(`since=${now - DAY}`, { now })).body.r)).toEqual(["tv:900003"]);
  });
  it.each(["since=-1", "since=abc", "since=0&after=acct:x", "since=0&after=movie:1'"])("refuse %s", async (q) => expect((await all(q)).status).toBe(400));
  it("base en panne : 502, jamais une liste vide trompeuse", async () =>
    expect((await knownRatings(sp("since=0"), { ...e, DB: { prepare: () => { throw new Error("d1"); } } })).status).toBe(502));
  it("sans jeton : 401", async () => expect((await call("/api/ratings/all?since=0", { ip: freshIp() })).status).toBe(401));
});
