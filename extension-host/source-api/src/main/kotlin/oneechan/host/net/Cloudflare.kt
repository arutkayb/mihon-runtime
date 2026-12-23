package oneechan.host.net

import okhttp3.Request
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Response classification shared by the interceptors of both hosts. */
object CloudflareDetector {
    /**
     * The `cf-mitigated` header is the official sign of a challenge. A block page has the same status codes and
     * server name, and no view can pass it.
     * https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/
     */
    fun isChallenge(cfMitigated: String?): Boolean = cfMitigated.equals("challenge", ignoreCase = true)

    /**
     * The address a web view can load to get the challenge of [request]. A web view loads a page only with GET, and
     * the clearance covers the whole site, so another method gives the site's root page.
     */
    fun challengeUrl(request: Request): String =
        if (request.method == "GET") {
            request.url.toString()
        } else {
            request.url.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
        }
}

data class ChallengeRequest(
    val url: String,
    val host: String,
    val method: String,
    val userAgent: String?,
)

sealed interface ChallengeOutcome {
    data object Solved : ChallengeOutcome

    data class Failed(
        val reason: String,
    ) : ChallengeOutcome
}

/** Blocking solver contract; implementations may present UI and take tens of seconds. */
fun interface ChallengeSolver {
    fun solve(request: ChallengeRequest): ChallengeOutcome
}

/** [url] and [userAgent] are what a visible view needs to show the same challenge. */
class CloudflareBlockedException(
    val url: String,
    val reason: String,
    val userAgent: String? = null,
) : IOException("Blocked by Cloudflare: $reason")

/**
 * Collapses concurrent challenges for the same host into a single solve: the first blocked
 * request runs the solver, the rest wait for its outcome.
 */
class ChallengeCoordinator(
    private val solver: () -> ChallengeSolver?,
    private val waitTimeoutMillis: () -> Long,
) {
    private val inFlight = ConcurrentHashMap<String, CompletableFuture<ChallengeOutcome>>()

    fun solve(request: ChallengeRequest): ChallengeOutcome {
        val activeSolver = solver() ?: return ChallengeOutcome.Failed("no challenge solver available")
        val mine = CompletableFuture<ChallengeOutcome>()
        val existing = inFlight.putIfAbsent(request.host, mine)
        if (existing != null) return await(existing)

        try {
            mine.complete(
                try {
                    activeSolver.solve(request)
                } catch (e: Exception) {
                    ChallengeOutcome.Failed(e.message ?: e.javaClass.simpleName)
                },
            )
        } finally {
            inFlight.remove(request.host, mine)
        }
        return mine.get()
    }

    private fun await(future: CompletableFuture<ChallengeOutcome>): ChallengeOutcome =
        try {
            future.get(waitTimeoutMillis(), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            ChallengeOutcome.Failed("timed out waiting for challenge solve")
        } catch (e: ExecutionException) {
            ChallengeOutcome.Failed(e.cause?.message ?: "challenge solve failed")
        }
}
