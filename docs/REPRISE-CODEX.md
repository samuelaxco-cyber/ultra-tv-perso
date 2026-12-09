# Reprise pour Codex — Ultra TV perso (état au 9 déc. 2026)

Projet personnel de Samuel (IPTV, Fire Stick 4K, armeabi-v7a). **Ce n'est pas un projet AXCO** : ne pas appliquer les règles ni le registre d'engagements d'AXCO.

## Dépôts et règles
- `origin` = `vantaflow/ultra-tv` : **ne jamais pousser dessus**.
- `perso` = `samuelaxco-cyber/ultra-tv-perso` : c'est là que vivent les releases et les mises à jour de l'app.
- Branche de travail : `perso/fire-stick-finalisation`, poussée sur `perso/main`.
- Aucun service du développeur d'origine ne doit être contacté (voir « Blocage réseau » plus bas).
- Ne jamais écrire de clé, jeton ou secret dans le dépôt ni dans le chat.

## Version
- `VERSION` = **1.4.9** (release `perso` du 9 déc., 13 h 14 UTC). Les versions 1.4.0 à 1.4.9 viennent de Codex (gels du direct, VLC, décodeur, 4K, sauvegardes chiffrées).
- La release **1.3.88** est encore publiée : à retirer (non fait).

## Backend (Cloudflare, compte de Samuel)
- Worker : `ultratv-perso`, URL : `https://ultratv-perso.ultratv-perso.workers.dev`
- Ressources : KV `CONFIG`, D1 `ultratv-perso`, Durable Object `GUARD`, cron `17 3 * * *`.
- `wrangler.toml` : `SITE_HOST`, `STORAGE_MODE = "d1"`, `ADMIN_LOGINS = ""`. **`TRAKT_CLIENT_ID` a été retiré du fichier** : il est maintenant un secret.
- Secrets enregistrés (noms seulement) : `TMDB_API_KEY`, `TRAKT_CLIENT_ID`, `LOG_HOST_SALT`, `OPS_TOKEN`, `PROVIDER_ENC_KEY`, `SESSION_SECRET`.
- Déploiement : `cd cloudflare-config && CLOUDFLARE_API_TOKEN="$(cat ~/.config/ultra-tv/cloudflare-token)" npx wrangler deploy`
- Le jeton est dans `~/.config/ultra-tv/cloudflare-token` (chmod 600, hors dépôt). **Ne jamais l'afficher.** Samuel doit le supprimer et le révoquer quand il n'en a plus besoin.
- Vérifié : le Worker répond (302 sur `/`). La route TMDB renvoie 401 sans connexion : **pas encore vérifiée avec une vraie recherche de film**.
- `DEPLOIEMENT-PERSO.md` contient le guide complet.

## Blocage réseau (sécurité)
- `BuildConfig.ORIGINAL_WORKER_ENABLED = false`.
- `OriginalServices` (`data/config/WorkerFallback.kt`) bloque `tv.weedy.dpdns.org`, `ultratv-config.khalilbenaz.workers.dev`, `utv-backup.vercel.app`.
- Désactivés : ping d'installation (`AnonPing`), annonces (`Announcements`), repli et secours Vercel, `KairoNowProvider` (non exporté).
- Télémétrie : vers le récepteur de Samuel (`TELEMETRY_URL`, distinct du Worker), active par défaut.
- Test : `OriginalServicesTest.kt`.

## Build de l'APK
- Variables Gradle : `ULTRA_WORKER_URL`, `ULTRA_TELEMETRY_URL` (lues dans `build.gradle.kts`, par propriétés, `local.properties` ou variables d'environnement).
- Même clé de signature debug : les APK s'installent par-dessus.
- JDK : Homebrew `openjdk@17`, `ANDROID_HOME` défini.

## Ce qui reste à faire (dans l'ordre)
1. Vérifier la recherche TMDB avec un vrai film (depuis l'app, ou via un compte).
2. Vérifier Trakt : la connexion doit ouvrir `https://trakt.tv` puis revenir sur `.../trakt/callback`.
3. Retirer la release **v1.3.88** sur `perso`.
4. Problèmes d'image : couleurs fausses (hockey en direct), zoom et remplissage (le VLC interne ne démarre pas le flux), HDR et fréquence.
5. Gel de l'app après ouverture d'un film (cause inconnue).
6. Synchro du catalogue toutes les 30 min.
7. Traductions espagnol et arabe à relire.
8. ADB vers la TV injoignable (isolation Wi-Fi probable).

## Points de surveillance
- Le port 8443 du Tailscale Funnel est public et son service d'origine est inconnu : ne pas y toucher sans demander à Samuel.
- Le secret du récepteur est dans l'APK public : il peut recevoir de faux événements, pas en lire.

## Dernière modification
- `wrangler.toml` : ligne `TRAKT_CLIENT_ID` retirée (modification **non commitée**, à valider avec Samuel avant tout commit).

## Historique des essais (journaux du récepteur, relu le 9 déc.)
- Fichier : `~/Documents/Mon-IPTV/journaux/journaux.jsonl` (récepteur `recepteur.py`, 127.0.0.1:18767, Funnel :10000).
- **Le récepteur était arrêté** après le 8 déc. 22 h 32 : aucun journal pour 1.4.5 à 1.4.9. Relancé le 9 déc. (il ne survit pas à un redémarrage du Mac).
- Les APK 1.4.4 et 1.4.9 contiennent bien l'adresse de télémétrie.
- Erreur dominante, de 1.3.94 à 1.4.4 : `live frozen (frames) engine=EXO decoder=AUTO played=12s`, souvent deux fois de suite (reconnexion toutes les ~12 s). Gel réel ou fausse détection du compteur d'images : **non tranché**. Les versions récentes journalisent res, fps, hw, dropped et buffer : relire ces champs avant de changer `FrozenLiveDetector` ou `VideoFrameProgress`.
- Autres : `perf stall` 0,7 à 2,7 s sur l'accueil à presque chaque lancement; `preview error kind=NO_PICTURE` (1.4.4); repli `EXO/AUTO -> EXO/SOFTWARE` en 720p avc (avant 1.4.2); une erreur `UnexpectedLoaderException` sur un flux `.ts`.
- Lecture tunnelisée : désactivée par défaut (`tunneledPlayback = false`).
