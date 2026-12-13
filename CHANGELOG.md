# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

### Added
- New app icon: two overlapping speech bubbles with a sound wave, with a themed (monochrome) version.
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
