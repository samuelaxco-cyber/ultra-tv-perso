import { describe, it, expect, vi, beforeEach, afterEach } from "vitest";
import { fillOmdb, omdbBudget, knownRatings, RATINGS_CRON } from "../src/ratings.js";
import { guardStub } from "../src/store.js";
import { recordEvent } from "../src/telemetry.js";
import worker from "../src/index.js";
import wranglerToml from "../wrangler.toml?raw";
import { env } from "cloudflare:workers";

const DAY = 86400e3;
const NOW = 2e12;
const e = { ...env, OMDB_API_KEY: "k", TMDB_READ_TOKEN: "t" };
const OMDB = { Response: "True", imdbRating: "7.5", imdbVotes: "1,000", Ratings: [{ Source: "Rotten Tomatoes", Value: "80%" }] };
const put = (k, v, exp = NOW + 10 * DAY) => env.DB.prepare("INSERT OR REPLACE INTO kv_docs (k, v, exp) VALUES (?, ?, ?)").bind(k, typeof v === "string" ? v : JSON.stringify(v), exp).run();
const doc = async (k) => { const r = await env.DB.prepare("SELECT v, exp FROM kv_docs WHERE k = ?").bind(k).first(); return { v: JSON.parse(r.v), exp: r.exp }; };
const t = (v) => ({ at: 5, v });

/** Services simulés : liste les appels dans l'ordre. `tmdb` et `omdb` : réponse selon l'identifiant. */
function net({ tmdb = (id) => ({ imdb_id: `tt${String(id).padStart(7, "0")}` }), omdb = () => OMDB } = {}) {
  const calls = [];
  const fetchFn = vi.fn(async (u) => {
    const url = new URL(u);
    const answer = (v) => (v instanceof Response ? v : new Response(JSON.stringify(v)));
    if (url.hostname === "api.themoviedb.org") { const id = url.pathname.split("/")[3]; calls.push(`tmdb:${id}`); return answer(tmdb(id)); }
    const i = url.searchParams.get("i"); calls.push(`omdb:${i}`); return answer(omdb(i));
  });
  return { calls, fetchFn };
}
/** Compteurs simulés, mêmes règles que le Durable Object. */
function budgets(used = {}) {
  const asked = [];
  const guard = (name) => ({ take: async (n, limit) => { asked.push([name, n, limit]); const granted = Math.max(0, Math.min(n, limit - (used[name] || 0))); used[name] = (used[name] || 0) + granted; return { granted, retryAfter: 100 }; } });
  return { guard, asked, used };
}
const run = (x, b = budgets(), o = {}) => fillOmdb(e, { guard: b.guard, fetchFn: x.fetchFn, now: NOW, ...o });

beforeEach(async () => { await env.DB.prepare("DELETE FROM kv_docs WHERE k > 'rt:' AND k < 'rt;'").run(); });

describe("remplissage horaire des notes OMDb", () => {
  it("seulement les titres sans `o`, meilleure note Trakt d'abord ; format, durée et ressortie dans /api/ratings/all", async () => {
    await put("rt:movie:1", { t: t(6.1), i: "tt0000001" });
    await put("rt:movie:2", { t: t(9.2) });
    await put("rt:tv:3", { t: t(8.0), i: "tt0000003" });
    await put("rt:movie:4", { t: t(9.9), o: { at: 5, v: null }, i: "tt0000004" });
    await put("rt:movie:5", { t: t(9.9) }, NOW - 1);
    await put("rt:movie:6", "pas du json");
    const x = net(), b = budgets();
    expect(await run(x, b)).toBe(3);
    expect(x.calls).toEqual(["tmdb:2", "omdb:tt0000002", "omdb:tt0000003", "omdb:tt0000001"]);
    expect(b.asked).toEqual([["omdb:background-budget", 3, 700], ["omdb:daily-budget", 3, 900]]);
    expect(await doc("rt:movie:2")).toEqual({ v: { t: t(9.2), i: "tt0000002", o: { at: NOW, v: { imdb: 7.5, imdbVotes: 1000, rt: 80 } } }, exp: NOW + 90 * DAY });
    const all = await (await knownRatings(new URL(`https://x.test/?since=${NOW - 1000}`).searchParams, e, { now: NOW })).json();
    expect(Object.keys(all.r)).toEqual(["movie:1", "movie:2", "tv:3"]);
    expect(all.r["tv:3"].o.v.rt).toBe(80);
  });
  it("au plus 20 titres par passage, 44 sous-requêtes au pire", async () => {
    for (let i = 10; i < 40; i++) await put(`rt:movie:${i}`, { t: t(i / 10) });
    let queries = 0;
    const DB = { prepare: (s) => { const st = env.DB.prepare(s); return { bind: (...a) => { const bound = st.bind(...a); return { all: () => { queries++; return bound.all(); }, raw: bound }; } }; }, batch: (l) => { queries++; return env.DB.batch(l.map((x) => x.raw)); } };
    const x = net(), b = budgets();
    expect(await fillOmdb({ ...e, DB }, { guard: b.guard, fetchFn: x.fetchFn, now: NOW })).toBe(20);
    expect(x.calls).toHaveLength(40);
    expect(queries + b.asked.length + x.calls.length).toBe(44);
    expect(x.calls[0]).toBe("tmdb:39");
  });
  it("budget partiel : les meilleurs seulement, les identifiants trouvés sont gardés", async () => {
    await put("rt:movie:1", { t: t(5) }); await put("rt:movie:2", { t: t(9) });
    const x = net();
    expect(await run(x, budgets({ "omdb:background-budget": 699 }))).toBe(1);
    expect(x.calls.filter((c) => c.startsWith("omdb"))).toEqual(["omdb:tt0000002"]);
    expect((await doc("rt:movie:1")).v).toEqual({ t: t(5), i: "tt0000001" });
  });
  it.each(["omdb:background-budget", "omdb:daily-budget"])("%s épuisé : OMDb jamais appelé", async (name) => {
    await put("rt:movie:1", { t: t(5), i: "tt0000001" });
    const x = net();
    expect(await run(x, budgets({ [name]: 900 }))).toBe(0);
    expect(x.calls).toEqual([]);
    expect((await doc("rt:movie:1")).exp).toBe(NOW + 10 * DAY);
  });
  it.each([
    ["401", () => new Response("", { status: 401 })],
    ["message de limite", () => ({ Response: "False", Error: "Request limit reached!" })],
  ])("OMDb refuse par quota (%s) : arrêt immédiat, rien écrit comme « sans note »", async (_, omdb) => {
    for (let i = 1; i <= 3; i++) await put(`rt:movie:${i}`, { t: t(i), i: `tt000000${i}` });
    const x = net({ omdb });
    expect(await run(x)).toBe(0);
    expect(x.calls).toEqual(["omdb:tt0000003"]);
    expect((await doc("rt:movie:3")).v.o).toBeUndefined();
  });
  it("panne passagère d'un titre : les suivants continuent ; sans identifiant IMDb : « aucune note » sans budget", async () => {
    await put("rt:movie:1", { t: t(9) }); await put("rt:movie:2", { t: t(8) }); await put("rt:movie:3", { t: t(7), i: "tt0000003" }); await put("rt:movie:4", { t: t(6), i: "tt0000004" });
    const x = net({ tmdb: (id) => (id === "1" ? new Response("", { status: 503 }) : new Response("", { status: 404 })), omdb: (i) => (i === "tt0000003" ? new Response("", { status: 503 }) : OMDB) });
    const b = budgets();
    expect(await run(x, b)).toBe(2);
    expect((await doc("rt:movie:1")).v).toEqual({ t: t(9), f: NOW });
    expect((await doc("rt:movie:2")).v).toEqual({ t: t(8), i: null, o: { at: NOW, v: null } });
    expect((await doc("rt:movie:3")).v.o).toBeUndefined();
    expect((await doc("rt:movie:4")).v.o.v.rt).toBe(80);
    expect(b.asked[0][1]).toBe(2);
    // Les titres en panne ne sont pas réessayés avant un jour : ils bloqueraient les suivants.
    const y = net({});
    expect(await run(y, budgets())).toBe(0);
    expect(y.calls).toEqual([]);
  });
  it("sans clé OMDb : rien", async () => expect(await fillOmdb({ ...env, OMDB_API_KEY: "" }, {})).toBe(0));
});

describe("budget OMDb partagé (vrai Durable Object)", () => {
  it("fond plafonné à 700, total à 900, compteur commun au cron et aux appareils", async () => {
    const guard = (name) => guardStub(env, `${name}:test`);
    expect(await omdbBudget(guard, { background: true, n: 699 })).toMatchObject({ ok: true, granted: 699 });
    expect(await omdbBudget(guard, { background: true, n: 20 })).toMatchObject({ ok: true, granted: 1 });
    expect(await omdbBudget(guard, { background: true })).toMatchObject({ ok: false, granted: 0 });
    expect(await omdbBudget(guard, { n: 500 })).toMatchObject({ granted: 200 });
    const last = await omdbBudget(guard);
    expect(last.ok).toBe(false);
    expect(last.retryAfter).toBeGreaterThan(0);
  });
  it("compteur en panne : refus", async () => expect((await omdbBudget(() => { throw new Error("do"); })).ok).toBe(false));
});

describe("cron : horaire et quotidien séparés", () => {
  afterEach(() => { vi.unstubAllGlobals(); });
  const fire = async (cron) => {
    const tasks = [];
    await worker.scheduled({ cron }, e, { waitUntil: (p) => tasks.push(p) });
    await Promise.all(tasks);
  };
  const seed = async () => {
    await recordEvent(env, "event", { ts: Date.now() - 30 * DAY, message: "vieux-cron-notes" });
    await put("rt:movie:1", { t: t(5), i: "tt0000001" }, Date.now() + DAY);
  };
  const old = async () => (await env.DB.prepare("SELECT 1 FROM events WHERE message = 'vieux-cron-notes'").all()).results.length;

  it("les deux crons sont déclarés", () => expect(wranglerToml).toContain(`crons = ["17 3 * * *", "${RATINGS_CRON}"]`));
  it("le cron horaire remplit les notes sans rien purger", async () => {
    await seed();
    const x = net();
    vi.stubGlobal("fetch", x.fetchFn);
    await fire(RATINGS_CRON);
    expect(x.calls).toEqual(["omdb:tt0000001"]);
    expect((await doc("rt:movie:1")).v.o.v.rt).toBe(80);
    expect(await old()).toBe(1);
  });
  it("le cron quotidien purge sans appeler OMDb", async () => {
    await seed();
    const x = net();
    vi.stubGlobal("fetch", x.fetchFn);
    await fire("17 3 * * *");
    expect(x.calls).toEqual([]);
    expect(await old()).toBe(0);
  });
});
