# MiCam latest test snapshot

One phone-hotspot test paired successfully. The user heard a Windows-to-phone tone; audible phone microphone output remains unconfirmed. See TEST_RESULTS.md. This remains a prototype.

# MiCam
MiCam is an early local-pairing and experimental phone-microphone prototype, not a production release. It is not yet a wireless webcam or virtual microphone.

## Current scope
Windows creates a one-use, two-minute pairing code for a selected private IPv4 interface. The code includes a random secret and a TLS certificate fingerprint. Android pins that fingerprint before sending the secret; Windows requires manual approval. Send the code only over a trusted channel. A stolen or replaced code defeats the bootstrap. There has been no independent security review.
Android can request microphone permission and send 16 kHz mono PCM over the approved encrypted session. Windows can optionally monitor received audio through its own output. This path is experimental and has not been tested between a physical phone and PC. Disconnect or leaving the Android activity stops capture. The microphone indicator and permission are visible on Android; monitoring is opt-in on Windows.
No virtual audio device is installed, so Zoom, Teams, Discord and Meet cannot select this prototype as a microphone. Camera, switching, combined modes, QR, persistent pairing, automatic reconnect, Bluetooth and Gemini dashboard are not implemented. See INTEGRATION_RESEARCH.md for virtual devices, signing and Bluetooth research. No standard Bluetooth headset emulation is claimed.

## Build
- Android: open android in Android Studio with SDK platform 37 and JDK 17 or later, or run `cd android` then `.\gradlew.bat assembleDebug`. Build dependency downloads require internet; the intended local session does not.
- Windows: install Node.js, then `cd windows`, `npm ci`, and `npx electron main.js`. If needed, `node node_modules/electron/install.js` downloads the Electron binary. This is a development launch, not an installer.
- Website: `node website/build.js` generates the static pages; `node website/test.js` checks local links. Open website/index.html in a browser. No repository URL or public release is configured, so downloads and repository pages contain no fake links.

## Experimental use
1. Put the PC and phone on a reachable private network. Select the correct Windows interface and create a code.
2. Transfer the code securely to Android and approve only the expected request on Windows. Local-network permission may be required on Android. A new code is needed for each session.
3. Enable microphone on Android and grant permission when requested. Enable monitoring in Windows to listen; disable the Android microphone or disconnect to stop capture, or disable monitoring to mute local output. Use care with speakers to avoid feedback.
Other topologies, audio quality, latency and interruptions still require physical-device verification. Most firewall prompts were cancelled; the temporary v5 test exception was removed; local connectivity may require an appropriately scoped rule. Do not expose the listener publicly.

## Local artifacts and verification
- Debug APK: android/app/build/outputs/apk/debug/app-debug.apk. Development Windows folder: windows/dist/v5/MiCam-win32-x64/. These generated artifacts are ignored by Git and are not production releases.
- `cd windows; node --test pairing.test.js media.test.js integration.test.js speaker.test.js`: 10 automated tests passed. They cover pairing, approval, replay, pin mismatch, frame parsing, rate limits and a synthetic PCM session. They do not test Android capture or audible output.
- The Android debug build succeeded. The v4 Windows package launched; its monitor control, code generation and disconnect were smoke-tested. At that earlier test, no phone was attached and the x86_64 emulator could not start without hardware acceleration. See TEST_RESULTS.md for details and outstanding tests.
- No remote is configured. Source and docs are in a local Git repository. Git ignores environment files, keys, local SDK settings, dependencies and generated outputs.

## Future integration
Virtual camera and audio need separately implemented components, installation and signing. Gemini is absent; any future dashboard must authenticate, sanitize logs, ask before transmission, keep paid usage opt-in and keep GEMINI_API_KEY server-side. The core must not depend on it.
## Experimental Windows-to-phone audio
After pairing, turn Speaker ON in Android and choose Send Windows audio in MiCam on Windows. Windows uses display capture for system loopback; video is not transmitted. Stop Windows audio or disconnect to stop capture. This is opt-in and one test tone was heard on a phone; simultaneous two-way audio, quality, latency and echo behavior require physical-device tests.
The v5 development package launched and rendered. In the development UI, an approved local test client received speaker-start, 13 PCM frames and speaker-stop. That synthetic test was not a phone playback test; a later phone-hotspot test is documented in TEST_RESULTS.md. The debug APK was built with the speaker receiver; see TEST_RESULTS.md.
