# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

### Fixed

- Voice keyboard: when you move to another field before a phrase has been typed, the keyboard now says
  the phrase wasn't typed and asks you to say it again. Before, it disappeared without a word.
- "Read with Parley" now shows in the text selection menu of more apps. Some apps still leave it out;
  there, use Share and pick Parley Speech.
- Setup: Allow did nothing after you had refused the microphone twice. It now becomes Open settings and
  leads to the right page. Test microphone on the home screen, and the mic on the voice keyboard, lead
  there too instead of telling you to open the app.
- Setup and Typing options have a Switch keyboard button that opens Android's keyboard list. The old
  text pointed to a mic key that belongs to the other keyboard.
- Setup goes on where you were when you open Parley from Android's settings, every page starts at its
  top, and Connect is no longer cut off above the keyboard.
- Screen readers: the speed slider and every switch have a name, and each voice in the list is one
  item that says whether it's selected.
- Large text: titles, server types, dropdown values, statuses and results are no longer cut off or
  broken inside words.
- Results of Connect, Test microphone and Try a sentence scroll into view, and a long test sentence no
  longer stretches the page.
- Clearing saved phrases asks first, and custom words have Remove all.
- The home screen shows the server's port, and the speed slider lands on the nearest step.
- Plainer wording for the server address, API key, backup address and custom words.

## [0.2.0] - 2026-12-29

First public release.

### Added
- New app icon: two overlapping speech bubbles with a sound wave, with a themed (monochrome) version.
- Live text: your words appear in the voice keyboard and the voice input box while you talk, and the
  system recognizer sends partial results to apps that ask for them. Works with all three server
  types by re-transcribing the audio so far about once a second; can be turned off.
- Voice commands in the voice keyboard: "new line", "new paragraph", "period", "comma",
  "question mark", "exclamation point", "delete that" / "scratch that" (removes what you just said)
  and "send". Can be turned off.
- Custom words: a list of names and terms sent to Whisper as its prompt so they're spelled your way
  (Speaches and OpenAI-compatible servers).
- System text-to-speech engine backed by a self-hosted speech server (Speaches, Open WebUI or any
  OpenAI-compatible API), with streaming speech, per-language voice selection and a phrase cache.
- System speech recognizer, "Speak now" voice input sheet and a voice typing keyboard.
- Setup guide on first launch: welcome, server connection, permissions and turning Parley on in
  Android's settings, with live On/Off status. It can be opened again from the home screen.
- Home screen with the server, voice, speed, a test sentence, the phrase cache and a microphone test;
  a banner shows when setup isn't finished.
- Optional System voice input step opens a popup that explains what it's for and gives the one-time
  adb command (most phones have no setting for the default speech recognizer), instead of opening the
  digital assistant picker.
- Voice picker grouped by language, with friendly names and a play button to hear each voice.
- Open WebUI: when Open WebUI can't list its server's voices, Parley detects a Kokoro server and offers
  its 54 voices instead of Open WebUI's stand-in list, which all sounded the same or failed.
- Backup voice: when the server can't be reached and a phrase isn't saved, another installed
  text-to-speech engine (chosen in More voice options, off by default) speaks instead. Speech
  requests give up connecting after 3 s, and for 20 s after a failure prompts go straight to the backup.
- Pronunciation: map abbreviations are read in full (St, Dr, Ave, Blvd and other street types,
  St. Louis as Saint Louis, I-35 as Interstate 35, US-75 as U S 75, N/S/E/W after a road, mi/ft/km
  after numbers), plus your own words on a new Pronunciation screen with a live preview.
- Long texts are split into sentences: speech starts after the first sentence while the next one is
  fetched in the background (most noticeable on Open WebUI, which returns whole MP3 files).
- Per-app voices: apps that spoke through Parley are listed, and each can get its own voice and speed.
- Download navigation phrases: saves 92 common turn-by-turn prompts in the current voice and speed so
  they play instantly and without the server.
- Backup server addresses: the Speech server screen takes up to two more addresses of the same server
  (for example the Tailscale or reverse-proxy address next to the home one). Speech, dictation and
  Connect use the address that answered last and try the next one when an address can't be reached
  (connect error, timeout, DNS or a proxy's 502/503/504); while on a backup, the main address is
  checked again at most once a minute, and right away when the phone switches networks (Wi-Fi or
  mobile data), and used as soon as it answers. The home screen and Speech
  server screen show which address is in use, with a Check now button.
- Read aloud: select text in any app and choose "Read with Parley" from the text selection menu, or share
  text to Parley Speech, to hear it in your Parley voice in a small card with Stop.
