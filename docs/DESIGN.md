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
   (1.2 s in the keyboard), 6-8 s no-speech timeout. Simple and dependency-free; a Silero VAD would
   be more robust but adds a model file.
5. **Whisper hallucination filter.** Whisper turns silence into "Thank you." and similar; those
   exact strings are dropped instead of typed.
6. **Dependencies:** AndroidX Compose / Material 3 / coroutines only. Networking with
   HttpURLConnection, JSON with org.json, decoding with MediaCodec. GPL-3.0-or-later.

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
- Offline fallback: hand utterances to another installed engine (e.g. RHVoice / eSpeak) when the
  server is unreachable and the phrase isn't cached
- Prefetch common navigation phrases for the selected voice ("Turn left", "In 500 feet", ...)
- Split long texts into sentences and stream the first sentence early on Open WebUI (no streaming)
- Health check / last-error indicator on the setup screen; quick server switch (home vs. tailnet)
- Per-app voice and speed overrides; pitch support where the model allows it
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
