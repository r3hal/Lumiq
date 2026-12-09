# Lumiq for Android

## Build and test

Open `src/android` in Android Studio or use JDK 17 and Android SDK platform 36. From the repository root, run:

```sh
cd src/android
./gradlew testReleaseUnitTest assembleRelease
```

The APK is at `app/build/outputs/apk/release/app-release.apk`. For a cloud build, use Codemagic’s `android-apk` workflow and download `Lumiq-android.apk`. To install on Android 8 or later, grant the browser or file manager permission to install unknown apps if prompted. Grant Lumiq camera access after opening it. [Codemagic configuration](../../codemagic.yaml)

### AI Shot keys

- For local builds, set `lumiq.geminiKey` in the ignored `src/android/local.properties` file. `lumiq.groqKey` is optional.
- For Codemagic, put the `LUMIQ_GEMINI_KEY` secret in the app’s `lumiq_ai` group. The iPhone `ios-sideload-ai` workflow also uses this group.

The build embeds these keys. Anyone with the APK can extract them, so use API restrictions and quotas appropriate for the people who receive the build.

## Publish in-app updates

The release workflow runs on pushes to `main` that change `src/android/`, and it can be run manually. It publishes `Lumiq-android.apk` and its SHA-256 file under `android-b<versionCode>`. It checks the package ID `app.lumiq` and the certificate from the repository’s sideload key. Use the same key for each sideload release so existing installs can update in place. [Android release workflow](../../.github/workflows/android-release.yml)

1. Publish releases in a public GitHub repository so the app can download them without signing in. To publish from a private source repo to a separate public releases repo, set the Actions variable `LUMIQ_RELEASES_REPO` and the secret `LUMIQ_RELEASES_TOKEN` with Contents write access to that releases repo.
2. Add the Actions secret `LUMIQ_GEMINI_KEY`. The release workflow requires it. `LUMIQ_GROQ_KEY` is optional.
3. Install an APK produced by that release workflow so it uses the intended releases repository. Local and Codemagic builds use versionCode `2` and default to `r3hal/lumiq`. Set `LUMIQ_UPDATE_REPO` to override the local default.

To check on a phone, open **Settings → Lumiq → Check for Updates**. On the first update, allow Lumiq to install unknown apps when Android prompts. The app verifies the download and hands it to Android’s installer for confirmation.

## Connect a Sony camera

Enable **Ctrl w/ Smartphone** on the camera and join its DIRECT Wi-Fi in Android Settings. In Lumiq, open **⋯ → Sony camera → Find camera / Connect**. The app uses the camera’s reported settings and confirms changes by reading them back. Live view, capture and JPEG transfer run over the camera Wi-Fi.
