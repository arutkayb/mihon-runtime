package oneechan.host

import oneechan.host.net.NativeNet

/** The host on the JVM (desktop and iOS), with [JvmHostPlatform]. */
class ExtensionHost(
    paths: HostPaths,
    /** The platform HTTP stack when embedded (JNI); in development it is reached over RPC. */
    platformNativeNet: NativeNet? = null,
    /** Whether an app is listening for events (dev host); the RPC transport needs one. */
    appConnected: () -> Boolean = { true },
    events: EventSink,
) : CommonExtensionHost(paths, JvmHostPlatform(platformNativeNet, appConnected, events), events)
