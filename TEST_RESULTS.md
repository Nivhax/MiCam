# Test results - pairing prototype
Date: 2026-12-31

## Passed locally
- Android: `gradlew.bat assembleDebug` completed successfully (34 tasks). APK: `android/app/build/outputs/apk/debug/app-debug.apk`, 6,235,226 bytes. SHA-256: `EF76DC13BE29A617FB568AD679495F9ED5F6B314B9D490D424128F5CD4F1879D`. `apksigner verify --verbose` reported v2 verification true. `aapt dump badging` reported `com.example.micam`, min SDK 24, target SDK 37, INTERNET and ACCESS_LOCAL_NETWORK. This is a debug-signed build, not a release.
- Windows: `node --test pairing.test.js` passed 4 loopback tests: address validation, valid and invalid secret, approval, replay, pin mismatch, denial and cancellation during approval. It is not an Android interoperability test.
- Windows: unsigned v3 package at `windows/dist/v3/MiCam-win32-x64/MiCam.exe` launched; create code/Waiting and Disconnect/cleared code were smoke-tested. It is not an installer or media app. Production-only npm audit reported 0 vulnerabilities; full development dependency audit reported 4 moderate findings involving glob through Electron packager/asar/universal. The suggested forced fix changes the packager version and was not applied; review and update the build toolchain before release.
- Website: `node --check website/build.js`, generation and `node website/test.js` passed. The script checked all eight pages and local links. Home and Features rendered in Chrome; Features and navigation wrapped in a narrow viewport. This is not a full accessibility or browser matrix test.

## Not verified / not implemented
- No physical phone was attached. The installed x86_64 emulator could not start without hardware acceleration; the Android Emulator hypervisor driver was not installed. A retry with -accel off also failed because software CPU emulation is unsupported for this x86_64 image. Android-to-Windows pairing, permissions, timeout, disconnect and all three network topologies require device testing. Firewall prompts for ADB and Electron were cancelled, so LAN access may be blocked.
- Audio, camera, switching, streaming modes, reconnect, virtual devices, Bluetooth and Gemini are not implemented and were not tested. No meeting app compatibility is claimed. Security has not been independently audited.
- Release signing, installer, public downloads and GitHub push are absent. See `INTEGRATION_RESEARCH.md` for virtual-device and Bluetooth investigation.
