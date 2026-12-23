# mihon-runtime

The extension runtime of Mangapera, a manga reader for Android and iOS. It is a fork of the
[Oneechan runtime](https://github.com/leros1337/oneechan-runtime), the runtime of the iOS manga reader
[Oneechan](https://github.com/leros1337/oneechan).

It runs unmodified Tachiyomi/Mihon extensions (Android APKs, or the JVM jars some repos publish) on the
iPhone itself, with no server. On Android, `extension-host/host-android` loads the extensions in ART,
as Mihon does. Repo indexes are fetched, extensions downloaded, verified, converted
from dex with dex2jar and loaded, all on the device.

## How it works

The app links a JVM, Eclipse OpenJ9, statically. It runs as an interpreter only, because iOS forbids
JIT compilation. On that JVM the app starts the extension host, a Kotlin program built on Suwayomi's
Android compatibility layer and Tachiyomi source API. The app and the host speak one JSON-RPC
protocol: over JNI on the device, and over HTTP with Server-Sent Events during development. On the
device, extension HTTP has a channel of its own beside it: the metadata is JSON, but request and
response bodies cross JNI as raw bytes, never as base64 the interpreter would have to parse.

- **Repos and installs.** `index.min.json` and `index.pb` indexes are supported. An extension's
  manifest and signing certificate are read. Its lib version is checked, and unknown signers need
  the user's trust, as in Mihon. The dex is converted with dex2jar, then the extension is loaded
  in its own class loader.
- **Source calls.** Popular, latest, search with filters, details, chapters, pages, images, related
  titles and source preferences.
- **What Android would provide, the app provides.** The host asks the app for these over the same
  protocol:
  - network requests can go through the app's URLSession;
  - a Cloudflare challenge fails the call with its address, so that the app can show it to the user;
  - extensions that drive an Android `WebView` get a WKWebView;
  - the QuickJs API runs on JavaScriptCore through the app's native shim, with Rhino as the
    fallback.

## Layout

| Path | What it is |
|---|---|
| `extension-host/` | The Kotlin extension host (Gradle). Reuses Suwayomi's AndroidCompat and source API (submodule `vendor/suwayomi`, plus overlays), installs and trusts extensions the way Mihon does, and answers the JSON-RPC protocol. |
| `extension-host/host-common/` | Repos, installs, trust, the source registry and the RPC dispatcher, for every platform. `HostPlatform` holds what differs per platform. |
| `extension-host/host-core/` | The JVM platform (desktop and iOS): AndroidCompat, dex2jar, and extension HTTP and WebViews handed to the app. |
| `extension-host/host-android/` | The Android platform: Mihon's extension API, network code and class loader in ART. An Android library that the app's Android build includes; this repository's Gradle build does not. |
| `extension-host/host-embedded/` | The jar the app embeds; its JNI entry points are called by the app's native shim. |
| `extension-host/host-desktop/` | A development host serving the same protocol over HTTP + Server-Sent Events. |
| `extension-host/android-stubs/` | Android API stub jar generated from AOSP's Apache-2.0 API signature. |
| `jvm-ios/` | Builds Eclipse OpenJ9 (interpreter only) with the OpenJDK 21 class library as static libraries for iOS, and packages the runtime the app bundles. |
| `contract/` | Golden fixtures of the RPC protocol (and of backup interop), shared with the app's Swift tests. |

## Building

Clone with submodules (`git clone --recurse-submodules`, or `git submodule update --init` later):
Suwayomi is a submodule of `extension-host/`.

The extension host needs JDK 21:

```sh
cd extension-host
./gradlew test                       # unit tests (offline)
./gradlew :host-desktop:run          # development host on 127.0.0.1:4568
./gradlew :host-desktop:shadowJar    # the desktop host as one jar
```

The iOS runtime needs a Mac with Xcode and the steps in [`jvm-ios/README.md`](jvm-ios/README.md)
(a first build takes about 40 minutes). Packaging writes the runtime the app bundles: java.home,
the host jar, the link flags and the licence files.

```sh
EMBEDDED_DIR=/path/to/app/ios/Embedded jvm-ios/package.sh   # default: build/embedded
```

In the Mangapera app this repository is the `third_party/mihon-runtime` submodule. The app's iOS build
reads the package from `jvm-ios/work/openj9-embedded`, so package with
`EMBEDDED_DIR=jvm-ios/work/openj9-embedded jvm-ios/package.sh`.

## Tests

| Command (in `extension-host/`) | What it runs |
|---|---|
| `./gradlew test` | Unit tests, offline. |
| `./gradlew :host-core:test -Plive --tests '*ExtensionHostLiveTest*'` | End to end against real repos and sites (network). |
| `./gradlew :host-core:test -Pbulk --tests '*BulkScanTest*'` | Installs every extension of a repo and writes a report of what fails to `host-core/build/reports/bulk-scan/`. `-PbulkRepo=<url>`, `-PbulkLimit=N` and `-PbulkApk=true` adjust it. |
| `./gradlew :host-core:test --tests '*ContractFixturesTest*' -PupdateContract=true` | Regenerates `contract/fixtures` from the Kotlin types. |

`jvm-ios/smoke-openj9-ios.sh` boots the static VM, and then the host, in a simulator without the
app; see `jvm-ios/README.md`.

## The contract

`contract/fixtures/*.json` are examples of every RPC request, response and event. The Kotlin tests
check that the host writes exactly these, and the app's tests check that it reads them. The
protocol only grows: fields and calls are added, never changed or removed.
`contract/fixtures/backup/` holds small synthetic Mihon, Oneechan and Tachimanga backups for
Oneechan's backup tests.

## Licence

MPL-2.0 for Oneechan's own code; see `NOTICE` for the projects this builds on and their licences.
