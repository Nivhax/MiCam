# Test results - prototype
Date: 2026-12-31
- Windows: `node --check` passed for main.js, preload.js, renderer.js and pairing.js. `node --test pairing.test.js` passed 2 tests on loopback (address validation, invalid secret, approved pairing and replay).
- Electron development UI rendered, listed a private interface, created a code, and Disconnect cleared it. Windows Firewall requested access for Electron; Cancel was selected, so LAN access may be blocked.
- Windows packaging completed with Electron 45.8.3 to `windows/dist/MiCam-win32-x64/`. The packaged MiCam.exe opened and rendered the disconnected UI. This is an unsigned prototype folder, not a release installer.
- Android: source includes network permission and Android 17 local-network runtime request. Build in progress; physical pairing, denial, timeout, rotation and hotspot/router testing remain outstanding.
- No audio, camera, modes, reconnect, virtual-device, Bluetooth, website or Gemini tests have run; those features are not implemented.
- npm audit --omit=dev reported 0 vulnerabilities. The full install reported 4 moderate findings in the broader dependency tree; these have not yet been investigated.
