# Developing NearDrop

[Project and downloads](../README.md) · [CI configuration](../.github/workflows/verify.yml) · [Release checklist](qa/release-0.6.0.md)

## Build and run the host tests

Run these commands from the repository root on Linux with Bash, JDK 21, GCC, curl and standard ZIP tools. Set `JAVA_HOME` to your JDK and put its `bin` directory on `PATH`.

```bash
bash fetch-deps.sh
mkdir -p tools/desktop
curl -fsSL --retry 3 https://repo.maven.apache.org/maven2/com/formdev/flatlaf/3.6.2/flatlaf-3.6.2.jar \
  -o tools/desktop/flatlaf-3.6.2.jar
sha256sum -c desktop/flatlaf.sha256
bash shared/native/test-wasm-compat.sh
bash tests/regression.sh
```

The suite uses local sockets for discovery, TLS, pairing and transfer tests. The native planner test compares JNI results with the Blood WebAssembly module. See the [0.6.0 results](qa/results-0.6.0.md) for coverage and remaining device tests.

## Android

The app targets SDK 35 and supports Android 9 and later. The [verification workflow](../.github/workflows/verify.yml) shows the SDK directory layout, the temporary CI signing process and the Robolectric test setup. For a local Linux toolchain, see [restore-toolchains.sh](../android/restore-toolchains.sh).

- Set `NEARDROP_USE_PREBUILT=1` to verify and reuse the checked-in native libraries. Rebuilding the native compatibility libraries requires NDK r27d. Regenerating the translated sources uses WABT 1.0.42.
- Set `NEARDROP_PREVIEW=1` for both build and verification to isolate preview storage and the application ID.
- Supply your own keystore through `NEARDROP_SIGNING_KEY`, `NEARDROP_KEY_ALIAS`, `NEARDROP_KEYSTORE_PASSWORD` and `NEARDROP_KEY_PASSWORD`. Keep credentials out of version control. Set `NEARDROP_EXPECTED_CERT_SHA256` to the expected certificate digest.
- Run `bash android/build.sh`, then `bash android/verify-release.sh`. Run `bash android/ui-tests/run.sh` with Maven installed to exercise the Android layouts.

## Windows

Set `JDK_HOME` to your JDK 21 directory. The portable build needs a Windows x64 Java runtime. To reuse the exact preview runtime, extract the `runtime` directory from the verified [portable ZIP](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-Windows-x64.zip) into `desktop/build/reused-runtime`. The Java launcher should be at `desktop/build/reused-runtime/bin/javaw.exe`.

```bash
(cd desktop/build/reused-runtime && sha256sum -c ../../installer/runtime-sha256-tree.txt)
bash desktop/build-desktop.sh
```

The desktop script builds the JAR, runs the headless self-test and packages the portable ZIP. Follow the [Windows installer guide](../desktop/installer/README.md) for Setup, signing and clean-machine checks.

## How transfers work

**Discovery and pairing.** Receivers listen for discovery on UDP 44837 and senders on UDP 44839 on the selected local IPv4 subnet. Discovery metadata is untrusted. PINs and transfer credentials stay out of broadcasts. If discovery is filtered, try the QR invitation. Both devices still need a working local route.

**Identity and consent.** QR invitations pin the sender certificate. Six-digit pairing authenticates the nearby certificate using Bouncy Castle J-PAKE. Five failed PIN exchanges trigger a temporary limit within a one-minute window. Direct connections use TLS 1.2 or 1.3 and a 256-bit transfer token. Remembering a receiver does not authorize future file batches.

**Chunk planning.** Blood 0.0.28 plans 256 KiB, 1 MiB or 4 MiB chunks and validates offsets. ARM64 uses the native Blood library. ARMv7 and x86_64 use the Blood WebAssembly module translated to C through WABT. Windows runs WebAssembly through Chicory.

**Recovery.** NearDrop checks each chunk and the completed file with SHA-256. The receiver checkpoints every 8 MiB and flushes pending verified chunks on pause, disconnect or completion. A power loss can require retransmitting recent bytes. The receiver revalidates the journal before reuse.

An approved batch can retry transient connection failures up to three times. If the receiver restarts or its address changes, pair again and approve the pending transfer. Keep the source files unchanged.

See [privacy information](../PRIVACY.md) for what devices advertise, what stays on disk and how clipboard sync works.
