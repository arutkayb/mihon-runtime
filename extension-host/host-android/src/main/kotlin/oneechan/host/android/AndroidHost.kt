package oneechan.host.android

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import oneechan.host.CommonExtensionHost
import oneechan.host.HostPaths
import oneechan.host.hostJson
import oneechan.host.rpc.ErrorCode
import oneechan.host.rpc.RpcDispatcher
import oneechan.host.rpc.RpcErrorDto
import oneechan.host.rpc.RpcEvent
import oneechan.host.rpc.RpcRequest
import oneechan.host.rpc.RpcResponse
import oneechan.host.rpc.toRpcError
import java.io.File
import java.io.IOException

/**
 * The in-process host for the app's platform channel: JSON-RPC text in, text out, host events as
 * JSON text. One per process, because extensions share the process-wide Injekt graph.
 */
class AndroidHost private constructor(
    app: Application,
) {
    private val json = hostJson
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pending = ArrayDeque<String>()
    private var listener: ((String) -> Unit)? = null

    val paths =
        HostPaths(
            File(app.filesDir, "mihon-host/data").toPath(),
            File(app.cacheDir, "mihon-host/cache").toPath(),
            File(app.cacheDir, "mihon-host/tmp").toPath(),
        )

    private val host = CommonExtensionHost(paths, AndroidHostPlatform(app)) { emit(json.encodeToString(RpcEvent.serializer(), it)) }
    private val dispatcher = RpcDispatcher(host)

    /** Events emitted while no listener is set are kept, so install progress isn't lost before the app listens. */
    @Synchronized
    fun setEventListener(listener: ((String) -> Unit)?) {
        this.listener = listener
        if (listener != null) {
            while (pending.isNotEmpty()) listener(pending.removeFirst())
        }
    }

    @Synchronized
    private fun emit(event: String) {
        val current = listener
        if (current != null) {
            current(event)
        } else {
            if (pending.size >= MAX_PENDING_EVENTS) pending.removeFirst()
            pending.addLast(event)
        }
    }

    /** Returns at once; [reply] gets the response text on a background thread. */
    fun call(
        request: String,
        reply: (String) -> Unit,
    ) {
        scope.launch {
            val response =
                try {
                    dispatcher.dispatch(json.decodeFromString(RpcRequest.serializer(), request))
                } catch (e: Exception) {
                    RpcResponse("", error = RpcErrorDto(ErrorCode.INVALID_PARAMS, "Malformed request: ${e.message}"))
                }
            reply(json.encodeToString(RpcResponse.serializer(), response))
        }
    }

    /**
     * A file the host produced: fetched images under the cache dir, extension icons. [consume]
     * deletes a cache file after reading it.
     */
    fun readFile(
        path: String,
        consume: Boolean,
    ): ByteArray {
        val file = File(path).canonicalFile
        val cache = paths.cacheDir.toFile().canonicalFile
        val roots = listOf(cache, paths.iconsDir.toFile().canonicalFile)
        if (roots.none { file.startsWith(it) } || !file.isFile) throw IOException("Not a host file: $path")
        val bytes = file.readBytes()
        if (consume && file.startsWith(cache)) file.delete()
        return bytes
    }

    companion object {
        private const val MAX_PENDING_EVENTS = 256

        @Volatile
        private var instance: AndroidHost? = null

        fun get(context: Context): AndroidHost =
            instance ?: synchronized(this) {
                instance ?: run {
                    // kotlin-logging writes to slf4j unless told to use android.util.Log; there is no slf4j here.
                    System.setProperty("kotlin-logging-to-android-native", "true")
                    AndroidHost(context.applicationContext as Application).also { instance = it }
                }
            }

        fun errorResponse(e: Throwable): String = hostJson.encodeToString(RpcResponse.serializer(), RpcResponse("", error = e.toRpcError()))
    }
}
