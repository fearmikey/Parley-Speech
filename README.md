# Parley

A free and open-source replacement for Google's speech services on Android, powered by **your own
speech server**. Parley adds a system text-to-speech engine, a system speech recognizer and a voice
typing keyboard that send their work to a server you run (for example [Speaches](https://speaches.ai)
with Kokoro voices and faster-whisper), not to Google.

> Independent project, not affiliated with Google. Product names are used only to describe compatibility.

## Features

- **System text-to-speech engine**: maps (OsmAnd, Organic Maps), e-book and article readers, TalkBack
  and any app that uses Android's TextToSpeech API speak with your server's voices. Speech streams while
  it's generated (Speaches), the app's speech rate is honored, and a voice is picked per language.
- **Phrase cache**: repeated short phrases, like navigation prompts, play instantly and keep working
  when the server is out of reach. Can be turned off or cleared.
- **Voice typing keyboard** ("Parley voice typing"): dictate messages in any app. It keeps listening
  between sentences, adds spaces and capitalization, and has space, delete, enter and a key to switch
  back to your normal keyboard.
- **System speech recognizer and voice input**: apps that use Android's SpeechRecognizer or the
  "Speak now" voice input intent use Parley.
- **Three server types**: Speaches (recommended), Open WebUI's audio API (use your Open WebUI API key;
  the admin picks the models) or any OpenAI-compatible speech API.
- **Private by design**: no Google, no analytics, no other cloud. Text and audio go only to the server
  you set. Your API key is never backed up.

## Setup

1. Run a speech server. For Speaches:
   ```sh
   docker run -d -p 8000:8000 -e API_KEY=choose-a-key \
     -v hf-hub-cache:/home/ubuntu/.cache/huggingface/hub ghcr.io/speaches-ai/speaches:latest-cpu
   curl -X POST -H "Authorization: Bearer choose-a-key" http://SERVER:8000/v1/models/speaches-ai/Kokoro-82M-v1.0-ONNX
   curl -X POST -H "Authorization: Bearer choose-a-key" http://SERVER:8000/v1/models/Systran/faster-distil-whisper-small.en
   ```
2. In Parley: pick the server type, enter the URL and API key, and tap **Connect and load voices**.
3. Pick a voice, try **Speak** and **Test microphone**.
4. Under **Use Parley everywhere**: allow the microphone, choose Parley as the preferred text-to-speech
   engine, turn on the Parley voice typing keyboard and (optionally) make Parley the default voice input.

For use away from home, reach the server over a VPN (WireGuard, Tailscale) or a reverse proxy with HTTPS.
Self-signed certificates work if you install your CA in Android's settings.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Talk to your speech server |
| `ACCESS_LOCAL_NETWORK` | Android 17+ permission for servers on your home network |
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
