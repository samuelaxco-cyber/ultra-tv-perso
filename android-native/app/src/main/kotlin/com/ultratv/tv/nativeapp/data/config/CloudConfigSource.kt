package com.ultratv.tv.nativeapp.data.config

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Aucun jeton stocké : l'appareil n'est pas (ou plus) appairé. */
class NotPairedException : RuntimeException("This device is not paired with the dashboard yet")

/**
 * Lecture authentifiée de la configuration cloud : jeton d'appareil (Keystore),
 * rotation périodique, effacement du jeton quand le Worker le révoque.
 */
@Singleton
class CloudConfigSource @Inject constructor(
    private val client: CloudPairingClient,
    private val tokens: DeviceTokenStore,
) {
    /** Jeton plus vieux que ça : on le fait tourner à la prochaine synchro. */
    private val rotateAfterDays = 90L
    private val rotation = Mutex()

    /**
     * Jeton courant, tourné s'il est trop vieux. Une seule rotation à la fois : deux synchros simultanées en demandaient
     * chacune une, et l'appareil pouvait garder le jeton que la seconde venait de remplacer (appairage perdu).
     */
    private suspend fun freshToken(workerBase: String): String = rotation.withLock {
        val token = tokens.token() ?: throw NotPairedException()
        if (tokens.ageDays() < rotateAfterDays) return@withLock token
        try {
            val (t, id) = client.rotate(workerBase, token)
            tokens.save(t, id)
            t
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            token   // une rotation ratée ne bloque pas la synchro : on réessaiera la fois suivante
        }
    }

    /**
     * @throws NotPairedException aucun jeton stocké
     * @throws TokenRejectedException le Worker a révoqué le jeton ; il est effacé localement
     */
    suspend fun fetch(workerBase: String): String {
        val token = freshToken(workerBase)
        return try {
            client.fetchConfig(workerBase, token)
        } catch (e: TokenRejectedException) {
            tokens.clear()
            throw e
        }
    }

    /**
     * Exécute [block] avec un jeton frais : rotation périodique, effacement du jeton si le Worker le révoque.
     * Sert à la synchro multi-appareils (lecture conditionnelle, envoi, retrait).
     */
    suspend fun <T> withToken(workerBase: String, block: suspend (token: String) -> T): T {
        val token = freshToken(workerBase)
        return try {
            block(token)
        } catch (e: TokenRejectedException) {
            tokens.clear()
            throw e
        }
    }
}
