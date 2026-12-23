import { afterEach, describe, expect, it, vi } from "vitest";
import { env } from "cloudflare:workers";
import { docs } from "../src/docs.js";
import { refreshTokens } from "../src/trakt.js";
import { simklRefresh } from "../src/simkl.js";
import { FETCH_TIMEOUT_MS, timedFetch } from "../src/timedfetch.js";
import { getAccount, putAccount } from "../src/store.js";
import { encryptJson, keysFromEnv } from "../src/crypto.js";
import { bearer, call, freshIp, newAccount, pairDevice } from "./helpers.js";

const res = (status, body = {}) => new Response(typeof body === "string" ? body : JSON.stringify(body), { status });

afterEach(() => { vi.unstubAllGlobals(); });

async function linkedTrakt(life) {
  const acct = await newAccount();
  const dev = await pairDevice(acct, "TV");
  const a = await getAccount(env, acct.login);
  a.traktEnc = await encryptJson(keysFromEnv(env), { access: "ACC", refresh: "REF", expiresAt: Date.now() + life }, a.login);
  await putAccount(env, a);
  return { acct, dev };
}
const vu = (dev) => call("/api/device/trakt/history", { method: "POST", ip: freshIp(), headers: bearer(dev.token), json: { action: "add", type: "movie", title: "Alien", tmdb: 348 } });
const lie = async (acct) => !!(await getAccount(env, acct.login)).traktEnc;

describe("lien Trakt / Simkl : jamais effacé par une panne", () => {
  it("renouvellement : 403 du pare-feu et 400 quelconque = panne, seul un refus explicite révoque", async () => {
    for (const f of [(r) => refreshTokens("C", "u", "R", r), (r) => simklRefresh("C", "S", "R", r)]) {
      expect(await f(async () => res(403, "<html>"))).toEqual({ error: "upstream" });
      expect(await f(async () => res(400, { error: "invalid_request" }))).toEqual({ error: "upstream" });
      expect(await f(async () => res(400, { error: "invalid_grant" }))).toEqual({ error: "revoked" });
      expect(await f(async () => res(401))).toEqual({ error: "revoked" });
    }
  });

  it("jeton encore valable plusieurs heures : utilisé tel quel, sans renouvellement", async () => {
    const { dev } = await linkedTrakt(5 * 3600_000);
    const urls = [];
    vi.stubGlobal("fetch", vi.fn(async (u) => { urls.push(String(u)); return res(201, { added: { movies: 1 } }); }));
    expect(await (await vu(dev)).json()).toMatchObject({ linked: true, ok: true });
    expect(urls.some((u) => u.includes("/oauth/token"))).toBe(false);
  });

  it("401 puis renouvellement en panne : lien gardé, écriture à refaire (502)", async () => {
    const { acct, dev } = await linkedTrakt(5 * 3600_000);
    vi.stubGlobal("fetch", vi.fn(async (u) => (String(u).includes("/oauth/token") ? res(403, "<html>") : res(401))));
    const r = await vu(dev);
    expect(r.status).toBe(502);
    expect(await r.json()).toMatchObject({ linked: true, ok: false });
    expect(await lie(acct)).toBe(true);
  });

  it("refus explicite : lien oublié, reconnexion proposée", async () => {
    const { acct, dev } = await linkedTrakt(5 * 3600_000);
    vi.stubGlobal("fetch", vi.fn(async () => res(401, { error: "invalid_grant" })));
    expect(await (await vu(dev)).json()).toEqual({ linked: false });
    expect(await lie(acct)).toBe(false);
  });
});

describe("écriture d'un compte refusée par D1", () => {
  const broken = (fails) => {
    let left = fails;
    return { ...env, CONFIG: env.CONFIG, DB: { prepare: (sql) => (sql.startsWith("INSERT INTO kv_docs") && left-- > 0 ? { bind: () => ({ run: async () => { throw new Error("quota"); } }) } : env.DB.prepare(sql)) } };
  };
  it("une panne d'un instant est rattrapée", async () => {
    await docs.put(broken(1), "acct:x-retry", "v2");
    expect(await docs.get(env, "acct:x-retry")).toBe("v2");
  });
  it("une panne qui dure est signalée, rien n'est écrit à côté", async () => {
    await docs.put(env, "acct:x-lost", "v1");
    await expect(docs.put(broken(9), "acct:x-lost", "v2")).rejects.toThrow();
    expect(await env.CONFIG.get("acct:x-lost")).toBeNull();
    expect(await docs.get(env, "acct:x-lost")).toBe("v1");
  });
  it("un simple cache retombe sur KV", async () => {
    await docs.put(broken(9), "tlib:x-cache", "v");
    expect(await docs.get(env, "tlib:x-cache")).toBe("v");
  });
});

describe("services extérieurs", () => {
  it("chaque appel a un délai maximal, sauf si l'appelant a le sien", async () => {
    const f = vi.fn(async () => res(200));
    vi.stubGlobal("fetch", f);
    await timedFetch("https://x.test");
    expect(f.mock.calls[0][1].signal).toBeInstanceOf(AbortSignal);
    const own = new AbortController().signal;
    await timedFetch("https://x.test", { signal: own });
    expect(f.mock.calls[1][1].signal).toBe(own);
    expect(FETCH_TIMEOUT_MS).toBeLessThanOrEqual(10_000);
  });
});

describe("inscription fermée (serveur personnel)", () => {
  it("SIGNUP = off : la page mène à la connexion, le formulaire est refusé", async () => {
    const worker = (await import("../src/index.js")).default;
    const off = { ...env, SIGNUP: "off", GUARD: env.GUARD };
    const ask = (method) => worker.fetch(new Request("https://config.test/signup", { method, redirect: "manual", headers: { origin: "https://config.test" } }), off, { waitUntil() {}, passThroughOnException() {} });
    const g = await ask("GET");
    expect(g.status).toBe(302);
    expect(g.headers.get("location")).toMatch(/\/login$/);
    expect((await ask("POST")).status).toBe(403);
  });
});
