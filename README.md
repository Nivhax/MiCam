# MiCam
MiCam is an **unfinished pairing prototype**, not a wireless microphone, speaker or webcam yet. Do not rely on it for calls or security-sensitive use. No release artifacts are available at this stage.
## Current scope
The Windows prototype binds a TLS listener to a selected private IPv4 interface. It produces a two-minute, one-use code containing an ephemeral certificate fingerprint and random secret. The Android client checks the fingerprint before sending the secret, and Windows requires manual approval. Disconnect closes the socket. The code must be transferred only through a trusted channel; interception or replacement of the code defeats this trust bootstrap. Pairing has not had an independent security review.
No media is captured or streamed. Audio, camera, switching, modes, QR scanning, persistent identity, reconnect, virtual devices, Bluetooth and Gemini dashboard remain unimplemented. The app does not emulate a Bluetooth headset. Local-network and physical-device behavior has not been verified.
## Build and run (development)
- Android: open `android` in Android Studio with SDK platform 37 and JDK 17 or newer, or run `cd android` then `.\gradlew.bat assembleDebug`. Build dependencies require internet; pairing itself is intended for a private local network.
- Windows: install Node.js and run `cd windows`, `npm ci`, then `node node_modules/electron/install.js` to obtain the Electron binary if needed. Run `npx electron main.js`. This is a development launch, not an installer.
- Pairing: select the network interface on Windows and create a code. Paste it into Android, then approve only the expected request on Windows. Both devices need private IP connectivity. The code expires in two minutes and is not a persistent pairing credential. Disconnect or generate a new code for another attempt.
## Verification
`cd windows; node --test pairing.test.js` exercises loopback address validation, authentication, approval and replay behavior. The loopback test is not an Android-to-Windows or media test. See TEST_RESULTS.md for build and test results. Physical phone tests are still necessary for pairing, approval, disconnect, hotspot and router networks. No audio, camera, mode, reconnect or virtual-device tests have been performed.
## Future integration
See INTEGRATION_RESEARCH.md for virtual-device routes, signing and installation considerations. None are included. Bluetooth discovery/control and any platform-supported audio path must be researched and tested; no standard headset emulation is claimed. Gemini integration is not present; any future dashboard must authenticate, sanitize logs, obtain consent, keep paid usage opt-in and keep `GEMINI_API_KEY` server-side only.
## Repository
Source is in `android/` and `windows/`. `.gitignore` excludes local settings, generated outputs, environment files and private keys. No remote or release is configured in this prototype.
## Local verification (2026-12-31)
- `node --test pairing.test.js`: 4 passed, 0 failed on loopback. Includes invalid secret, replay, pin mismatch, denial and cancellation during approval. This is not an Android-to-Windows test.
- Windows development package: `windows/dist/v3/MiCam-win32-x64/MiCam.exe`. It launched, generated a code and returned to Disconnected on Disconnect. It is not an installer or a media application.
- Android emulator could not start: the installed x86_64 AVD requires hardware acceleration; the Android Emulator hypervisor driver was not installed. No physical phone was attached. ADB and MiCam firewall prompts were cancelled, so real LAN tests may require an appropriately scoped firewall rule.
- Physical-device tests remain necessary for the handshake, approval, timeout and disconnect on both hotspot types and a router. Media, modes, switching, reconnect and virtual devices are not implemented or tested.

## Website and local artifacts
The static source is in `website/`. Run `node website/build.js` to regenerate the eight pages and `node website/test.js` to check local links. Open `website/index.html` in a browser. No public release or GitHub URL is configured, so downloads and repository pages intentionally contain no fake links.
The local debug APK is `android/app/build/outputs/apk/debug/app-debug.apk`; the unsigned Windows prototype folder is `windows/dist/v3/MiCam-win32-x64/`. Neither is a production release. Generated binaries are ignored by Git and must be rebuilt after cloning. The APK was built and verified as debug-signed; see `TEST_RESULTS.md` for its hash, exact checks and outstanding physical tests.
