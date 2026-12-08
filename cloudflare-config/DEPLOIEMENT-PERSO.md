# Déployer le backend Ultra TV sur TON compte Cloudflare

Objectif : que l'appairage, la synchro, TMDB, les notes, les sous-titres et Trakt passent par un serveur à toi.
Rien ne va chez le développeur d'origine. Toutes les commandes se lancent dans ce dossier (`cloudflare-config/`).

## 1. Prérequis
- Un compte Cloudflare gratuit : https://dash.cloudflare.com
- Node.js (version 20 ou plus) et `npm ci` dans ce dossier.
- Une clé TMDB v4 (https://www.themoviedb.org/settings/api), ton application Trakt (https://trakt.tv/oauth/applications), et si tu veux les sous-titres, une clé OpenSubtitles.

## 2. Connexion
```bash
npx wrangler login
```
Le navigateur s'ouvre : connecte-toi avec TON compte.

## 3. Créer les ressources
```bash
npx wrangler kv namespace create CONFIG
npx wrangler d1 create ultratv-perso
```
Copie l'`id` du KV et le `database_id` de D1 dans `wrangler.toml` (les deux `<À REMPLIR>` de ces blocs).
Puis applique les migrations de la base :
```bash
npx wrangler d1 migrations apply ultratv-perso --remote
```

## 4. Remplir `wrangler.toml`
- `SITE_HOST` : ton adresse publique, par exemple `ultratv-perso.<ton-sous-domaine>.workers.dev` (sans `https://`). Tu la connais après le premier déploiement ; tu peux la deviner et corriger ensuite.
- `TRAKT_CLIENT_ID` : l'identifiant de ton application Trakt. Adresse de redirection à déclarer dans Trakt : `https://<ton-adresse>/trakt/callback`.
- `ADMIN_LOGINS` : laisse vide, sauf si tu veux un accès au tableau d'administration.

## 5. Secrets (jamais dans le fichier)
Génère les valeurs toi-même, puis entre-les quand `wrangler` le demande :
```bash
npx wrangler secret put SESSION_SECRET          # openssl rand -hex 32
npx wrangler secret put PROVIDER_ENC_KEY        # openssl rand -base64 32
npx wrangler secret put OPS_TOKEN               # openssl rand -hex 32
npx wrangler secret put LOG_HOST_SALT           # openssl rand -hex 32
npx wrangler secret put TMDB_READ_TOKEN         # ton jeton TMDB v4
npx wrangler secret put OPENSUBTITLES_API_KEY   # optionnel
npx wrangler secret put OMDB_API_KEY            # optionnel
```
Ne mets jamais ces valeurs dans un fichier du dépôt ni dans un message.

## 6. Déployer
```bash
npx wrangler deploy
```
Ouvre `https://<ton-adresse>/` pour vérifier que la page répond.

## 7. Donner l'adresse à l'application
Envoie-moi seulement l'adresse publique (`https://…workers.dev`), jamais les secrets. Je recompile l'APK avec cette adresse.

## Ce qui a été retiré pour cette version
- Le relais d'abonnement du développeur (`ACCOUNT_RELAY_URL`) : il recevait les identifiants des fournisseurs.
- La base et l'espace KV du développeur (Turso, identifiants de production).
- Les dons PayPal (routes `/donate`, bouton du tableau de bord).
- Les liens vers son dépôt : le téléchargement `/download/*` pointe vers `samuelaxco-cyber/ultra-tv-perso`.
- L'administrateur et l'identifiant Trakt du développeur.

## Ce qui reste à surveiller
- Le code vient du projet d'origine. Il a 1 173 tests qui passent chez toi (`npx vitest run`), mais je ne l'ai pas audité ligne à ligne.
- Le module `relay/` (projet Vercel) n'est pas à déployer.
- Le module `donate.js` reste dans le code sans être appelé ; il n'envoie rien.
