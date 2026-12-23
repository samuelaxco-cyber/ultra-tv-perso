// fetch() vers un service extérieur, avec un délai maximal. Sans lui, un service qui accepte la connexion mais ne répond
// jamais laissait l'appli attendre (fiche sans note, bibliothèque qui tourne) et gardait un verrou de compte occupé.

export const FETCH_TIMEOUT_MS = 8000;

/** Même interface que fetch ; un `signal` déjà fourni par l'appelant est respecté. Délai dépassé → exception TimeoutError. */
export function timedFetch(input, init = {}) {
  return fetch(input, init.signal ? init : { ...init, signal: AbortSignal.timeout(FETCH_TIMEOUT_MS) });
}
