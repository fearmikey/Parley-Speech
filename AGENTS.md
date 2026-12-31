# Parley Speech - Guidelines for AI Agents & Developers

## AGENT WORKFLOW & CODE MAP (.agent_manifest.json)

### MANDATORY CODE MAP CONSULTATION
Before attempting any code modification, agents **MUST** consult `.agent_manifest.json` to identify the architectural pattern, data flow and the specific files responsible for the feature. Do not guess file paths.

### MANIFEST MUST BE UPDATED WITH EVERY CHANGE
Any change to the app **MUST** include a matching update to `.agent_manifest.json` in the same change (same edit session and same commit). This applies whenever you:
* Add, rename, move, or delete a source file, asset, or native (C++/JNI) file.
* Add, remove, or change a feature, preference, or UI screen.
* Change data flow, interfaces between layers, or DI/object-graph construction.
* Change build configuration (Gradle, version catalog, CMake, SDK levels, dependencies) or the app version.
* Fix or introduce an item listed under `known_gaps_and_stubs`.

When updating, also bump `manifest_meta.last_updated` (and `manifest_meta.app_version` on releases). Keep paths repo-relative and accurate. A change is not complete until the manifest reflects it. If a change truly has no effect on the map (e.g., a pure logic fix inside an existing function), still bump `last_updated` and update any description that changed.

### GIT COMMIT ATTRIBUTION
Do **NOT** add AI attribution to commits or PRs: no `Co-Authored-By: Claude ...` (or any AI co-author) trailers and no "Generated with Claude Code" lines. Commits are authored by the repository owner only.

## PROJECT CONVENTIONS

* **Distribution:** F-Droid. No Google Play Services, Firebase, ML Kit, proprietary or telemetry libraries, and no prebuilt binaries checked into the repo. Dependencies must be GPLv3-compatible and come from Maven Central / Google Maven. Ask the owner before adding any binary data file (e.g. an on-device speech model).
* **Only the user's server:** The app must never contact Google, any vendor cloud or any other service on its own. All traffic goes to the speech server the user typed in Settings (Speaches, Open WebUI or another OpenAI-compatible server): its main URL and up to two backup URLs of the same server, tried in order (`net/ServerRoute`). No analytics, crash reporting, update checks or "default" public endpoints. Cleartext HTTP and user-installed CAs are allowed (`res/xml/network_security_config.xml`) because self-hosted servers often use them; never add a trust-all TrustManager.
* **Privacy:** spoken text and recorded audio are sent only to that server and are never logged (logs may carry lengths and counts, never the text). The one exception is the opt-in backup voice: when the user picks another installed TTS engine for when the server fails (not reached, key refused, error, too slow), the text of those utterances is handed to that engine on the phone. Only short pieces (`TtsCache.MAX_TEXT_CHARS`: short phrases, and the sentences of a long text, which is split before synthesis) are cached on disk, in `cacheDir/tts-cache`, and the user can turn the cache off or clear it. Recordings are kept in memory only. Shared preferences hold the API key and are excluded from backup and device transfer.
* **App name:** The display name is "Parley Speech" (with a space): system TTS engine / recognizer lists and app info (`app_name`), UI text, fastlane `title.txt`, README, release titles. The launcher icon label is the short "Parley" (`launcher_name`, set on MainActivity) so it isn't cut off. The keyboard is "Parley voice typing" and the voice sheet "Parley voice input". Identifiers that can't contain spaces use `Parley-Speech`: GitHub repo `fearmikey/Parley-Speech`, `rootProject.name`, APK file names (`Parley-Speech-X.Y.Z.apk`), `APP_NAME` in `scripts/build-release.sh`. The package ID `com.fearmikey.parley`, Kotlin package, class names (`ParleyApp`, `ParleyTtsService`, ...) and theme names (`Theme.Parley`) stay as they are.
* **Branding:** Original UI, icon and wording. Don't copy Google's (or any vendor's) artwork, icons or text; product names only to describe compatibility.
* **Architecture:** Three system entry points share one core:
  * `tts/ParleyTtsService` (Android `TextToSpeechService`: the system TTS engine maps, readers and TalkBack use),
  * `stt/ParleyRecognitionService` (Android `RecognitionService`, the system speech recognizer), `stt/VoiceInputActivity` (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH` sheet) and `ime/VoiceImeService` (voice typing keyboard) all run one `stt/Dictation` turn each (`audio/VoiceRecorder` + `audio/Endpointer`, then `SpeechClient.transcribe`),
  * `net/SpeechClient` speaks the three server dialects (`net/ServerConfig.kt` `ServerMode`, URLs in `Endpoints`, JSON in `Parsers`).
  UI: one Compose activity (`ui/MainActivity`) switching between the setup guide (`OnboardingScreen`, first run), `HomeScreen`, `ServerScreen` and `VoicesScreen`, all sharing `ui/SetupViewModel` (StateFlow) -> `data/SettingsStore`. Permissions and system integration live in the setup guide, not on the home screen.
* **Server dialects:** keep `Endpoints`/`Parsers` pure (no Android imports) and JVM-tested. Speaches gets `response_format=pcm` + `sample_rate` so TTS streams; Open WebUI forces its admin's model and returns MP3 (decoded by `audio/AudioDecoder`); generic OpenAI-compatible servers get no Speaches-only fields.
* **Dependency wiring:** Manual. `ParleyApp` holds one `SettingsStore` and one `TtsCache`; reach it with `context.parley`. `SpeechClient` is built per request from the current settings.
* **Preferences:** `data/Settings.kt` (shared prefs `parley`, excluded from backup because it holds the API key). To add a setting: add a field to `AppSettings`, read it in `SettingsStore.read()`, write it in `update()`, and add the control to the right screen (`ui/HomeScreen.kt` for everyday settings) through `SetupViewModel.edit`.
* **Threads:** the TTS service's `onSynthesizeText` and every `Dictation.run` are blocking and run on background threads; never do network or microphone I/O on the main thread. `onStop` / `stop()` / `cancel()` must stay safe from any thread.
* **Strings:** all UI text goes in string resources, never inline: `strings.xml` (app, engine and keyboard names), `strings_common.xml` (shared action and status labels), `strings_app.xml` (screens, setup guide, voice sheet, keyboard, errors). Use `stringResource` in composables, `getApplication<Application>().getString` in ViewModels, `getString` in services. Positional format args (`%1$s`), plurals for counts. US English spelling.
* **Tests:** pure logic (URLs, JSON, WAV, end-of-speech detection, voice/locale picking, cache, text joining) lives in Android-free classes with JVM tests in `app/src/test`. Run `./gradlew assembleDebug testDebugUnitTest lintDebug` before every commit.
* **Reproducible builds:** keep the `ArtProfile` task disabling and `dependenciesInfo` block in `app/build.gradle.kts`, keep the release build type without a `signingConfig`, and never add path-, time- or machine-dependent build inputs (see Release workflow).

## RELEASE WORKFLOW

When the owner asks for a new release / release build ("do a release", "cut 0.2.0", "new release build"), the agent runs **all** of these steps itself. That request is the approval to commit, tag, push `master` + the tag to GitHub, build, and publish the GitHub release. It is **not** approval to push to the fdroiddata fork (step 8 asks first).

The app is meant to ship on F-Droid with **reproducible builds**: F-Droid builds the tag from source and publishes it with the owner's signature only if its unsigned APK is byte-identical to the signed APK on the GitHub release (`Binaries:`/`binary:` URL + `AllowedAPKSigningKeys` in the recipe). Every release therefore needs the signed APK from `scripts/build-release.sh` on GitHub.

1. **Version**: never add to an already released `CHANGELOG.md` section; every new change set is a new version. Bump the patch version unless told otherwise.
   Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. **Changelogs**: add `## [X.Y.Z] - YYYY-MM-DD` to `CHANGELOG.md` (Added / Improved / Fixed), and `fastlane/metadata/android/en-US/changelogs/<code>.txt` (short `•` bullets, plain text, under 500 characters). `<code>` is the `versionCode`.
3. **README.md**: update features if user-visible behavior changed.
4. **Manifest**: update `.agent_manifest.json` (`manifest_meta.app_version`, `last_updated`, and any affected entries).
5. **Commit and tag**: one commit `Release X.Y.Z: <summary>` (no AI attribution) on a `release/vX.Y.Z` branch. `master` only takes pull requests, so open one and merge it with a merge commit (never squash). After the merge, tag the release commit with an annotated tag `git tag -a vX.Y.Z -m "Parley Speech X.Y.Z" <commit>` and push only the tag. If the tag has been pushed, never move or re-create it: fix forward with a new version.
6. **Build the signed APK**: `scripts/build-release.sh vX.Y.Z` (several minutes, run it in the background). It reads the keystore and passwords from `~/.config/parley-release/release.env`. **Never read, print, cat or grep that file, and never ask for the password in chat.** If the file is missing, stop and ask the owner to create it (format at the top of the script). The script ends by printing the certificate SHA-256. No release has been signed yet: on the first release, record that fingerprint here as the expected `AllowedAPKSigningKeys` value (owner confirms it); on later releases, if it differs, stop and tell the owner.
   Output: `dist/vX.Y.Z/Parley-Speech-X.Y.Z.apk`.
   Never build release APKs from the working tree or Android Studio: only a fresh clean build of the tag reproduces, and the script's signing flags (v2+v3 only, `--alignment-preserved`) are required for F-Droid's signature copy.
7. **GitHub release**: `gh release create vX.Y.Z dist/vX.Y.Z/*.apk --title "Parley Speech X.Y.Z" --notes "<the CHANGELOG section>"`. If `gh` is missing or not authenticated, tell the owner to create the release for the tag in the browser and upload the APK. The asset name must stay exactly as built: the recipe will download `https://github.com/fearmikey/Parley-Speech/releases/download/v%v/Parley-Speech-%v.apk`.
   The signing certificate SHA-256 the build prints must be `f6c8d36301f89730d6e5a59cfab48d6549d3897cd535e03d73bd449ef9c18d62`; if it differs, stop and tell the owner.
8. **F-Droid**: the inclusion MR is <https://gitlab.com/fdroid/fdroiddata/-/merge_requests/64907> (opened 2026-12-29; check its state first). After it is merged there is nothing to do here (new tags are picked up automatically). While the MR is open, update `metadata/com.fearmikey.parley.yml` on the `com.fearmikey.parley` branch (worktree `~/fdroid/fdroiddata-parley`): every build entry's `versionName`/`versionCode`/`commit` (full hash of the release commit) and `CurrentVersion`/`CurrentVersionCode`. Ask before pushing to the fork, and only push after the GitHub release has its APK (the MR pipeline downloads it).
