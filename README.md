# Parley Speech

A free and open-source replacement for Google's speech services on Android, powered by **your own
speech server**. Parley Speech adds a system text-to-speech engine, a system speech recognizer and a voice
typing keyboard that send their work to a server you run (for example [Speaches](https://speaches.ai)
with Kokoro voices and faster-whisper), not to Google.

> Independent project, not affiliated with Google. Product names are used only to describe compatibility.

## Features

- **System text-to-speech engine**: maps (OsmAnd, Organic Maps), e-book and article readers, TalkBack
  and any app that uses Android's TextToSpeech API speak with your server's voices. Speech streams while
  it's generated (Speaches), the app's speech rate is honored, and a voice is picked per language.
- **Phrase cache**: repeated short phrases, like navigation prompts, play instantly and keep working
  when the server is out of reach. Can be turned off or cleared, and common navigation prompts can be
  downloaded ahead of time.
- **Backup voice**: optionally, another text-to-speech engine on the phone speaks when your server
  can't be reached, so navigation never goes silent.
- **Pronunciation fixes**: map abbreviations (St, Dr, Ave, I-35, US-75, N/S/E/W, mi/ft) are read in
  full, and you can add your own words.
- **Long texts start fast**: text is spoken sentence by sentence, with the next sentence fetched while
  the current one plays.
- **Per-app voices**: give an app (maps, a reader) its own voice or speed.
- **Voice typing keyboard** ("Parley voice typing"): dictate messages in any app. It keeps listening
  between sentences, adds spaces and capitalization, and has space, delete, enter and a key to switch
  back to your normal keyboard.
- **Live text and voice commands**: your words appear while you talk (keyboard, voice input box and
  the recognizer's partial results), and the keyboard understands "new line", "new paragraph",
  "period", "comma", "question mark", "exclamation point", "delete that" and "send". Both can be
  turned off.
- **Custom words**: names and terms you want spelled your way are sent to Whisper as its prompt
  (Speaches and OpenAI-compatible servers; Open WebUI doesn't pass them on). Full Whisper models
  follow them much better than distilled ones.
- **System speech recognizer and voice input**: apps that use Android's SpeechRecognizer or the
  "Speak now" voice input intent use Parley Speech.
- **Backup addresses**: give the server up to two more addresses (for example your Tailscale or
  reverse-proxy address next to the home Wi-Fi one). Parley uses the one that answered last, tries the
  next when one can't be reached, and moves back to the main address once it answers again (checked right away when the phone changes networks).
- **Read aloud**: select text in any app and choose "Read with Parley" (or share text to Parley Speech) to hear
  it in your Parley voice, whatever the phone's default engine is.
- **Three server types**: Speaches (recommended), Open WebUI's audio API (use your Open WebUI API key;
  the admin picks the models) or any OpenAI-compatible speech API.
- **Private by design**: no Google, no analytics, no other cloud. Text and audio go only to the server
  you set (at any of its addresses) (or, if you turn on a backup voice, to that engine on your phone). Your API key is never backed up.

## Setup

1. Run a speech server. For Speaches:
   ```sh
   docker run -d -p 8000:8000 -e API_KEY=choose-a-key \
     -v hf-hub-cache:/home/ubuntu/.cache/huggingface/hub ghcr.io/speaches-ai/speaches:latest-cpu
   curl -X POST -H "Authorization: Bearer choose-a-key" http://SERVER:8000/v1/models/speaches-ai/Kokoro-82M-v1.0-ONNX
   curl -X POST -H "Authorization: Bearer choose-a-key" http://SERVER:8000/v1/models/Systran/faster-distil-whisper-small.en
   ```
2. Open Parley Speech. The setup guide walks you through connecting the server, allowing the microphone and
   turning Parley Speech on in Android's settings (text-to-speech engine and voice typing keyboard).
   Making Parley Speech the system speech recognizer is optional; most phones have no setting for it, so run
   once from a computer: `adb shell settings put secure voice_recognition_service com.fearmikey.parley/com.fearmikey.parley.stt.ParleyRecognitionService`
3. On the home screen, pick a voice (tap play to hear each one), try a sentence and test the microphone.

**Open WebUI note:** Open WebUI doesn't send its API key when it lists voices, so with a Speaches server
that has `API_KEY` set it only offers stand-in OpenAI voice names. Parley Speech detects a Kokoro server behind it
and shows the real Kokoro voices. To have Open WebUI list the voices itself, let it reach Speaches without
a key (for example on a private network between the two).

For use away from home, reach the server over a VPN (WireGuard, Tailscale) or a reverse proxy with HTTPS.
Self-signed certificates work if you install your CA in Android's settings.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Talk to your speech server |
| `ACCESS_LOCAL_NETWORK` | Android 17+ permission for servers on your home network |
| `ACCESS_NETWORK_STATE` | Notices when the phone switches between Wi-Fi and mobile data, to pick the right server address (no prompt) |
| `RECORD_AUDIO` | Voice typing and voice input |

## Architecture

See [`docs/DESIGN.md`](docs/DESIGN.md) for the framework, server dialects and roadmap, and
`.agent_manifest.json` for the code map.

## Building

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).
