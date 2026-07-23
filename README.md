# Local LLM Chat Android Pipeline

This repository contains a single-module Android application that downloads TFLite/MediaPipe models at runtime and performs local inference. The repository also contains a self-contained pipeline for producing and temporarily sharing a signed release APK.

## Prerequisites

Install or expose the following tools:

- Java 17 or newer
- Android SDK platform `android-36` and `android-36.1`
- Android SDK Build Tools `36.0.0`
- Android SDK command-line tools with `sdkmanager`
- `python3`, `qrencode`, and Cloudflare `cloudflared` for phone distribution

The Gradle Wrapper is pinned to Gradle `9.4.0` and downloads that distribution on first use.

Set the SDK and Java paths for a shell session:

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
export ANDROID_JAVA_HOME=/path/to/jdk-17
export JAVA_HOME=$ANDROID_JAVA_HOME
```

For a constrained Codespace or container, use a smaller Gradle resource budget:

```bash
export GRADLE_OPTS='-Dorg.gradle.jvmargs=-Xmx2g -Dorg.gradle.workers.max=2'
```

## Development Build

Build an installable debug APK and run local tests:

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

## Release Signing

Keep the upload keystore outside the repository. The release build requires all four variables below and has no repository-local keystore fallback:

```bash
export ANDROID_KEYSTORE_PATH=/secure/path/upload-keystore.p12
export ANDROID_KEYSTORE_PASSWORD='store-password'
export ANDROID_KEY_ALIAS='upload'
export ANDROID_KEY_PASSWORD='key-password'
```

Do not commit these values, the keystore, or any generated APK.

## Build And Validate Release APK

From the repository root:

```bash
./scripts/android-build-release.sh .
```

The command runs unit tests, release lint, and the release APK build. It then verifies the APK signature and zip alignment, records application/version metadata, and writes artifacts to:

```text
build/artifacts/<application-id>-<version-name>-<git-revision>/
```

Each artifact directory contains the release APK, `build-info.txt`, and `SHA256SUMS`.

## Share APK With A Phone

Start a temporary download session using the artifact directory printed by the build command:

```bash
./scripts/android-serve-apk.sh build/artifacts/<artifact-directory>
```

The script serves only the APK from loopback, opens a temporary Cloudflare Quick Tunnel, prints a terminal QR code, and writes a PNG QR image in a temporary session directory. Scan the QR code from the phone and download the APK.

Stop the public endpoint when finished:

```bash
./scripts/android-stop-download.sh
```

Quick Tunnel URLs are public and temporary. Use them only for short download sessions.

## Manual Model Smoke Test

The APK pipeline does not download Hugging Face models. After installing the APK on a test device, manually verify:

1. Open Model Settings.
2. Confirm available storage is displayed.
3. Download a model, supplying a Hugging Face read token when the model is gated.
4. Confirm the model loads into the local inference engine.
5. Send a prompt in Chat and confirm streamed output.

The configured models are large, so this check is intentionally separate from the repeatable APK build.

## Pipeline Tests

Run shell contract tests before changing the pipeline:

```bash
tests/test_pipeline.sh
```
