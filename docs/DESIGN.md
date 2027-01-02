# Parley Speech: design and implementation plan

Status: phase 1 built (0.1.0, unreleased). Owner: Mike (fearmikey).

## Goal

A free, open-source replacement for Google's "Speech Services" on Android: high-quality
text-to-speech (navigation prompts, reading messages aloud, TalkBack) and speech-to-text (texting,
search, assistants), powered by a speech server the user runs themselves instead of Google's cloud.

Parley does no speech processing on the phone. It plugs into the standard Android speech APIs and
forwards the work to a self-hosted server, so any app that works with Google's engine works with
Parley without changes.

## Framework

```
 Apps (OsmAnd, Organic Maps, Signal, TalkBack, keyboards, assistants)
   |  TextToSpeech API        |  SpeechRecognizer API      |  RECOGNIZE_SPEECH intent   |  input method
   v                          v                            v                            v
 ParleyTtsService      ParleyRecognitionService      VoiceInputActivity          VoiceImeService
 (TextToSpeechService) (RecognitionService)          (voice input sheet)         (voice typing keyboard)
   |                          \___________________________|___________________________/
   |                                                      |
   | TtsCache (short phrases, LRU, offline replay)   Dictation (one listen + transcribe turn)
   |                                                 VoiceRecorder (16 kHz mono) + Endpointer (end of speech)
   \__________________________ SpeechClient ______________/
                                   |  ServerMode: Speaches | Open WebUI | OpenAI-compatible
                                   v
               User's server: Speaches (Kokoro / Piper TTS, faster-whisper STT),
               or Open WebUI's audio proxy in front of it, or any OpenAI-compatible API
```

### Android integration points

| Google feature | Android API | Parley component |
|---|---|---|
| Speech Services TTS engine (maps, readers, TalkBack) | `TextToSpeechService` + `TTS_SERVICE` intent | `tts/ParleyTtsService` |
| Engine checks from Settings > Text-to-speech | `CHECK_TTS_DATA`, `GET_SAMPLE_TEXT`, `INSTALL_TTS_DATA` | `tts/TtsDataActivity` |
| System speech recognizer / default voice input | `RecognitionService` | `stt/ParleyRecognitionService` |
| Mic button in apps ("Speak now" dialog) | `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` | `stt/VoiceInputActivity` |
| Gboard voice typing | `InputMethodService` with a `voice` subtype | `ime/VoiceImeService` |

### Server dialects

| | Speaches | Open WebUI | OpenAI-compatible |
|---|---|---|---|
| Speech | `POST /v1/audio/speech`, `response_format=pcm`, `sample_rate=24000` (streams) | `POST /api/v1/audio/speech` (MP3, whole file) | `POST /v1/audio/speech`, `pcm` (24 kHz) |
| Transcription | `POST /v1/audio/transcriptions` (WAV upload, model, language) | `POST /api/v1/audio/transcriptions` (admin's model) | same as Speaches |
| Voices / models | `GET /v1/audio/models` (models with voices), `GET /v1/models?task=automatic-speech-recognition` | `GET /api/v1/audio/voices`, `/api/v1/audio/models` | `GET /v1/models`, `/v1/audio/voices` if present |
| Auth | `Authorization: Bearer` (Speaches `API_KEY`) | Open WebUI API key | Bearer key |
| Voice choice | app | app (passed through) | app |
| Model choice | app | Open WebUI admin | app |

Speaches direct is the recommended setup: it streams speech while it's generated (lower latency for
navigation prompts) and lets the app pick models. Open WebUI is supported for setups where only
Open WebUI is exposed (for example a shared server reachable only on 443): it adds per-user API keys
but no streaming.

### Key decisions

1. **Server-side models, no on-device ML (phase 1).** Keeps the APK small (no model files, which
   F-Droid reviewers scrutinize) and gives the best voices (Kokoro). Cost: needs the server to be
   reachable. Mitigated by the phrase cache for navigation (see phase 2 for an offline fallback).
2. **Standard APIs only.** Every app that supports the system TTS engine or voice input works with
   no integration work. No accessibility-service tricks.
3. **Live text by re-transcription.** The server APIs transcribe whole files, so live text
   (keyboard, voice sheet, recognizer `partialResults`) re-sends the audio recorded so far: first
   1 s after speech starts, then every 1.3 s or slower when the server is slower, one request at a
   time, none during pauses, last 25 s only (`PartialSchedule`). Works in all three server modes;
   the final text is still one request for the whole utterance. Setting "Show text while you talk"
   turns it off. Speaches' realtime WebSocket was checked and not used: it only transcribes after
   its own VAD commits a turn (no interim text), and a WebSocket client would be a new dependency.
4. **Energy-based end-of-speech detection** (`Endpointer`): adaptive noise floor, 1.5 s silence
   (1.2 s in the keyboard), 6-8 s no-speech timeout. Speech that starts before the noise floor is
   measured is recognized once the sound drops. Simple and dependency-free; a Silero VAD would
   be more robust but adds a model file.
5. **Whisper hallucination filter** (`SilenceText`). Whisper turns silence into "Thank you." and
   similar. People say those words too, so they are dropped only when the detector heard no speech.
   A recording stopped by hand that is plain silence isn't sent at all; one with a voice too soft for
   the detector is.
6. **Spoken commands after a pause** (`VoiceCommands`, `Endpointer.lastPartStartMs`). A command counts
   when it is the whole utterance or follows at least 0.6 s of quiet. Speaches answers with one segment
   whatever the pauses, word times need a format other servers don't offer, and Open WebUI returns
   text only. So the pause is found in the recording, and only when the text ends in command words is
   the part after it transcribed once more on its own; it must come back as exactly the command. If
   that request fails or takes over 10 s, the words are typed as said. "send" needs its own utterance.
7. **Few custom words per request** (`CustomWords.MAX_PROMPT_BYTES` = 80). Measured on Dec 31, 2026 with
   Speaches and faster-distil-whisper-small.en: 8 phrases in 2 synthetic voices per row; "broken" =
   repeated, lost or wrong words compared with the same recording without a prompt.

   | words | count | characters | broken |
   |---|---|---|---|
   | short | 4 | 34 | 0 of 16 |
   | short | 9 | 77 | 0 of 16 |
   | short | 13 | 113 | 1 of 16 |
   | short | 19 | 154 | 6 of 16 |
   | short | 24 | 197 | 10 of 16 |
   | short | 29 | 243 | 10 of 16 |
   | short | 34 | 293 | 14 of 16 |
   | short | 45 | 395 | 15 of 16 |
   | short | 50 | 447 | 16 of 16 |
   | names | 2 | 37 | 0 of 16 |
   | names | 4 | 70 | 0 of 16 |
   | names | 6 | 108 | 0 of 16 |
   | names | 8 | 149 | 0 of 16 |
   | names | 10 | 187 | 4 of 16 |
   | names | 13 | 249 | 12 of 16 |
   | names | 15 | 290 | 12 of 16 |
   | names | 19 | 383 | 14 of 16 |
   | names | 25 | 507 | 15 of 16 |

   The newest words that fit are sent. Other models, above all full Whisper, may take more; that
   wasn't measured.
8. **Dependencies:** AndroidX Compose / Material 3 / coroutines only. Networking with
   HttpURLConnection, JSON with org.json, decoding with MediaCodec. GPL-3.0-or-later.

### TTS pipeline (phase 2)

`ParleyTtsService.onSynthesizeText`: caller app (`SynthesisRequest.callerUid` -> package, recorded in
"recent apps") -> voice (per-app override if it speaks the requested language > the app's explicit
voice > language pick) and speed (per-app speed or the user's, times the app's rate) ->
`TextNormalizer` (user words, then built-ins) -> `SentenceSplitter` (texts over 200 chars) -> for each
piece: cache hit, or a server request (3 s connect timeout) streamed into the callback while the next
piece is fetched on a background thread (Speaches: once the current piece's first audio arrives, so
the server doesn't generate both at once; Open WebUI: right away). One `callback.start` at the first
clip's rate; later clips with another rate are resampled. With a backup voice set, any server failure
(not reached, key refused, 4xx/5xx, no speech in the reply, no first audio within `SlowLimit`: 5 s, plus
40 ms per character above 100) hands the remaining pieces to the backup engine (`BackupEngine`:
`synthesizeToFile` -> WAV -> PCM into the same callback; approved by the owner). Each request runs on its
own thread (`PendingAudio`); one that is given up is cancelled and its late reply thrown away, so it can't
play over the backup. For 20 s after an unreachable or slow server, uncached prompts go straight to the
backup; after an error reply the server is asked again. `BackupNotice` says why (not for a server that
just can't be reached): the backup voice adds the reason after the text, at most once an hour per reason,
and the home screen shows a card until the server speaks again. No notification, because that would need
a new permission; without it Android also drops toasts while another app is in front (tested on 14). The cache key is the
normalized piece with whitespace collapsed and a trailing period dropped, shared with "Download
navigation phrases" so prefetched prompts hit.

### Server addresses (failover)

`ServerConfig.urls` = main URL + up to two backup URLs of the same server (same mode and API key).
Every `SpeechClient` request (TTS, STT, catalog) goes through `request()`: addresses in
`ServerRoute.order` (the last one that answered first, then the user's order); a connect failure
(refused, timeout, DNS, no route, TLS) or a proxy's 502/503/504 moves on to the next address. After
the connection is open, a GET may still move on; a POST only when the server can't have the whole
request (`Failover`), so speech and recordings are never sent twice. Once an address answered (any
other HTTP status), its reply stands. Redirects are followed by `HttpCall` only on the same server or
from http to https on the same host; the key, text and audio never go to another host. With several
addresses the connect timeout is at most 4 s per address (TTS keeps its 3 s). While a backup is in
use, the main address is probed in the background (`GET /v1/models`, or the voice list for Open WebUI; only a good reply counts) at
most once a minute, triggered by requests, so the phone moves back to the home address. When the
default network changes (ConnectivityManager default-network callback in `ParleyApp`, needs the
normal ACCESS_NETWORK_STATE permission, approved by the owner), `ServerRoute.networkChanged` waits
1.5 s and checks the addresses in the user's order, preferring the first that works. The last address that answered is
kept in prefs (`server_preferred_url`) so a restart doesn't begin with a dead address. Pure logic in
`ServerSelector` (JVM-tested); the Server screen shows "Using <host> · answered <time>" or what is
wrong (no answer, key refused, not a speech server, an error, not checked since an edit) and Check now.

### Read aloud

`tts/ReadAloudActivity` handles `ACTION_PROCESS_TEXT` (text selection menu) and `ACTION_SEND`
text/plain (share sheet): translucent bottom card with the text preview and Stop; speaks with
`TextToSpeech(ctx, listener, packageName)` so Parley's engine is used even when it isn't the default;
texts over the framework limit (4000 chars) are queued in sentence-aligned chunks
(`ReadAloudText`); finishes when the last chunk is done. Read-only: it never sets a result.

## Implementation plan

### Phase 1: working engine (this build)
- [x] Settings: server type, URL, API key, connect + catalog (voices, TTS and STT models)
- [x] System TTS engine with streaming PCM (Speaches), MP3 decode (Open WebUI), voice-per-language
      selection, speech-rate mapping, short-phrase cache
- [x] System speech recognizer, voice input sheet, voice typing keyboard (continuous dictation,
      smart spacing/capitalization, space/delete/enter, switch back to the previous keyboard)
- [x] Setup screen: voice/model pickers, speed, test speech through Parley's own engine, mic test,
      system integration status with shortcuts to the right Settings pages
- [x] Android 17 local-network permission
- [x] First-run setup guide (server, permissions, system integration); uncluttered home screen;
      voice picker with previews
- [x] Open WebUI voice-list workaround (built-in Kokoro list when the server accepts a Kokoro voice)
- [x] JVM tests for all pure logic; emulator test against a local Speaches server

### Phase 2: daily-driver polish
- [x] Offline fallback: hand utterances to another installed engine (backup voice, user's choice in
      More voice options) when the server is unreachable and the phrase isn't cached
- [x] Prefetch common navigation phrases for the selected voice ("Download navigation phrases", 92 prompts);
      the setup guide offers it after the server page
- [x] Split long texts into sentences and stream the first sentence early (one request ahead)
- [x] Pronunciation fixes: built-in map abbreviations + user words (`tts/TextNormalizer`)
- Health check / last-error indicator on the setup screen; quick server switch (home vs. tailnet)
- [x] Per-app voice and speed overrides; pitch support where the model allows it (pitch: not yet)
- Translations

### Phase 3: Google parity
- [x] Live text while you talk (periodic re-transcription, all server modes)
- [x] Punctuation and editing voice commands in the keyboard ("new line", "delete that", "send")
- [x] Custom words sent as Whisper's `prompt` (Speaches and OpenAI-compatible; Open WebUI drops it)
- Optional on-device models (Sherpa-ONNX Kokoro/Piper + Whisper) for fully offline use, behind an
  explicit download the user starts
- Assistant entry point (VoiceInteractionService) if there's demand

### Release
- Repo `fearmikey/Parley-Speech` (private until the first release), GPL-3.0-or-later, F-Droid with
  reproducible builds (`scripts/build-release.sh`), fastlane metadata in the repo.

## Open questions for the owner
1. ~~Name~~: decided, "Parley Speech" (repo and APKs `Parley-Speech`; "Parley" alone is free on F-Droid and IzzyOnDroid but used by several Play Store apps, including two meeting transcribers).
2. Repo: create `fearmikey/Parley-Speech` as private now, public at the first release (like Garage-Server)?
3. Phase 2 order: offline fallback engine first (recommended: navigation must never go silent), or
   live partial results first?
