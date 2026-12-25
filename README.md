# Mimir app

The voice assistant that runs on the Galaxy A55. It understands a command and tells the
[ESP32](https://github.com/hadih963/Mimir_home_assistant) which remote button to press.

    you speak -> Commands.kt understands it -> Hub.kt tells the ESP32 -> Mimir answers out loud
                        | not a simple command
                        v
                  Gemini.kt asks Gemini

## Install

With the phone on USB and USB debugging on:

    adb install -r app-debug.apk

Or open this folder in Android Studio and press Run.

It starts in practice mode, so it works without the ESP32. Try:

- "stereo volume up three times"
- "turn off the lights"
- "TV on and louder"

In Settings you can turn practice mode off, and add the ESP32's address and a Gemini key.
The key stays on the phone. Never put it in this repo.

## Files

All code is in `app/src/main/java/com/hadih963/mimir/`:

- `MainActivity.kt`: the screen, the microphone and the voice
- `Commands.kt`: understands simple commands, without internet or AI
- `Hub.kt`: talks to the ESP32, or pretends to in practice mode
- `Gemini.kt`: asks Gemini about everything else

To run the tests, right-click `MimirTest` in Android Studio and choose Run.

`debug.keystore` is only a test key, so builds from different computers can update each other.

## Next

- [ ] Try it on the A55
- [ ] Wake word: "Mimir"
- [ ] Spotify
- [ ] Airfryer (see the ESP32 repo's README)
