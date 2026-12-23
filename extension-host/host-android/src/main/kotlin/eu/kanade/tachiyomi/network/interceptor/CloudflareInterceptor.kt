package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response
import oneechan.host.net.CloudflareBlockedException
import oneechan.host.net.CloudflareDetector

/** Reports a Cloudflare challenge to the caller and never solves one: only the app knows whether a user is waiting. */
class CloudflareInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!CloudflareDetector.isChallenge(response.header("cf-mitigated"))) return response

        response.close()
        throw CloudflareBlockedException(
            url = CloudflareDetector.challengeUrl(request),
            reason = "challenge",
            userAgent = request.header("User-Agent"),
        )
    }
}
