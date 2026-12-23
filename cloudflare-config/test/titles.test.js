import { describe, it, expect, beforeAll, beforeEach } from "vitest";
import { listTitles, addTitles } from "../src/titles.js";
import { call, freshIp, newAccount, pairDevice, bearer } from "./helpers.js";
import { env } from "cloudflare:workers";

const sp = (s) => new URL("https://x.test/?" + s).searchParams;
const req = (body) => new Request("https://x.test/api/titles", { method: "POST", body: typeof body === "string" ? body : JSON.stringify(body) });
const add = (t, kind = "movie", o) => addTitles(req({ kind, t }), env, o);
const list = async (q = "", o) => (await listTitles(sp(q), env, o)).json();
const rows = async () => (await env.DB.prepare("SELECT * FROM title_ids ORDER BY id").all()).results;

describe("/api/titles : routes", () => {
  let dev;
  beforeAll(async () => { dev = await pairDevice(await newAccount()); });
  it.each(["GET", "POST"])("%s sans jeton : 401", async (method) => {
    const res = await call("/api/titles", { method, ip: freshIp(), ...(method === "POST" ? { json: { kind: "movie", t: [["A", 0, 1]] } } : {}) });
    expect(res.status).toBe(401);
  });
  it("envoi puis relecture avec un appareil appairé ; une synchro initiale (20 envois, 30 lectures) passe", async () => {
    const o = { headers: bearer(dev.token), ip: dev.ip };
    for (let i = 0; i < 20; i++) expect((await call("/api/titles", { ...o, method: "POST", json: { kind: "tv", t: [[`Synchro ${i}`, 2001, i + 1]] } })).status).toBe(200);
    for (let i = 0; i < 29; i++) expect((await call("/api/titles", o)).status).toBe(200);
    const body = await (await call("/api/titles?after=0", o)).json();
    expect(body.next).toBeNull();
    expect(body.t).toHaveLength(20);
    expect(body.t[0]).toEqual(["tv", "Synchro 0", 2001, 1]);
  });
});

describe("titles.js", () => {
  beforeEach(async () => { await env.DB.prepare("DELETE FROM title_ids").run(); });

  it("le premier appareil gagne, sans trou d'identifiant ; films et séries à part", async () => {
    expect(await (await add([["Dune", 2021, 438631], ["Dune", 1984, 841], ["Dune", 2021, 7]])).json()).toEqual({ ok: true });
    await add([["Dune", 2021, 999], ["Arrival", 0, 329865]]);
    await add([["Dune", 2021, 90228]], "tv");
    const r = await rows();
    expect(r.map((x) => [x.kind, x.title, x.year, x.tmdb])).toEqual([["movie", "Dune", 2021, 438631], ["movie", "Dune", 1984, 841], ["movie", "Arrival", 0, 329865], ["tv", "Dune", 2021, 90228]]);
    expect(r.map((x) => x.id - r[0].id)).toEqual([0, 1, 2, 3]);
  });
  it("pagination par id : sans doublon ni oubli, next nul si la page n'est pas pleine", async () => {
    await add([["a", 0, 1], ["b \"c\" é\\", 0, 2], ["c", 0, 3], ["d", 0, 4], ["e", 0, 5]]);
    const got = []; let after = 0, pages = 0, b;
    do { b = await list(`after=${after}`, { page: 2 }); got.push(...b.t); after = b.last; pages++; if (b.next !== null) expect(b.next).toBe(b.last); } while (b.next !== null && pages < 9);
    expect(pages).toBe(3);
    expect(got.map((x) => x[3])).toEqual([1, 2, 3, 4, 5]);
    expect(got[1]).toEqual(["movie", "b \"c\" é\\", 0, 2]);
    expect(await list(`after=${after}`)).toEqual({ next: null, last: after, t: [] });
    // Curseur au-delà de la table (recréée) : `last` recule, l'appli reprend du début.
    expect((await list("after=999999")).last).toBe(after);
  });
  it("page pleine exacte : une dernière lecture vide", async () => {
    await add([["a", 0, 1], ["b", 0, 2]]);
    const b = await list("", { page: 2 });
    expect(b.next).toBe(b.last);
    expect((await list(`after=${b.next}`, { page: 2 })).t).toEqual([]);
  });
  it("500 titres d'un coup", async () => {
    expect((await add(Array.from({ length: 500 }, (_, i) => ["x".repeat(190) + i, 2000, i + 1]))).status).toBe(200);
    expect(await rows()).toHaveLength(500);
  });
  it.each(["after=-1", "after=abc", "after=1.5", "after="])("lecture refusée : %s", async (q) => expect((await listTitles(sp(q), env)).status).toBe(400));
  const ok = ["Titre", 2000, 5];
  it.each([
    ["kind", { kind: "person", t: [ok] }], ["t absent", { kind: "movie" }], ["vide", { kind: "movie", t: [] }],
    ["501", { kind: "movie", t: Array(501).fill(ok) }], ["pas un tableau", { kind: "movie", t: [{ title: "a" }] }],
    ["4 champs", { kind: "movie", t: [[...ok, 1]] }], ["titre vide", { kind: "movie", t: [["", 2000, 5]] }],
    ["titre long", { kind: "movie", t: [["x".repeat(201), 2000, 5]] }], ["titre nombre", { kind: "movie", t: [[1, 2000, 5]] }],
    ["contrôle", { kind: "movie", t: [["a\nb", 2000, 5]] }], ["nul", { kind: "movie", t: [["a\u0000", 2000, 5]] }],
    ["année 1869", { kind: "movie", t: [["a", 1869, 5]] }], ["année 2101", { kind: "movie", t: [["a", 2101, 5]] }],
    ["année texte", { kind: "movie", t: [["a", "2000", 5]] }], ["tmdb 0", { kind: "movie", t: [["a", 0, 0]] }],
    ["tmdb trop grand", { kind: "movie", t: [["a", 0, 2 ** 31]] }], ["tmdb décimal", { kind: "movie", t: [["a", 0, 1.5]] }],
    ["un seul mauvais", { kind: "movie", t: [ok, ["a", 0, -1]] }], ["pas du JSON", "{"],
  ])("envoi refusé (%s), rien n'est écrit", async (_, body) => {
    expect((await addTitles(req(body), env)).status).toBe(400);
    expect(await rows()).toHaveLength(0);
  });
  it("table pleine : 507", async () => {
    await add([["a", 0, 1]]);
    expect((await add([["b", 0, 2]], "movie", { max: 1 })).status).toBe(507);
    expect(await rows()).toHaveLength(1);
  });
  it("base en panne : 502, table absente : 503, jamais une liste vide", async () => {
    const broken = (msg) => ({ ...env, DB: { prepare: () => { throw new Error(msg); } } });
    for (const [msg, status] of [["D1_ERROR", 502], ["D1_ERROR: no such table: title_ids", 503]]) {
      for (const res of [await listTitles(sp(""), broken(msg)), await addTitles(req({ kind: "movie", t: [ok] }), broken(msg))]) {
        expect(res.status).toBe(status);
        expect((await res.json()).t).toBeUndefined();
      }
    }
  });
});
