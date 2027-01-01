# Paired background control

- Android 1.0.6 release APK built, signature verified, and installed and launched over USB on the TECNO. Testing camera and mic toggles after locking the phone requires a live paired session.

# Android background connection

- On the TECNO, 1.0.2 paired via QR but its connection dropped when the screen turned off. Phone logs showed the firmware freezing MiCam.
- With signed 1.0.3 and a MiCam-only battery optimization exception, the same paired connection remained open after switching home and for 18 seconds with the screen off.
- Version 1.0.4 adds per-PC microphone and speaker settings. The user confirmed pairing and that the on/off choice is stored on the TECNO.

# Test results - experimental microphone prototype
Date: 2026-12-31
## Passed locally
- Android debug build succeeded; APK Signature Scheme v2 verified. AAPT: com.example.micam, min SDK 24, target SDK 37, INTERNET, RECORD_AUDIO and ACCESS_LOCAL_NETWORK.
- Windows loopback tests: 9 passed, 0 failed, including approval, replay, pin mismatch, cancellation, framing, rate limits and synthetic PCM over TLS. This does not verify Android capture or audible output.
- Windows v4 package launched; monitor toggle, code generation and Disconnect were smoke-tested without a phone. Audible media was not verified. The firewall prompt was cancelled.
## Outstanding
No physical phone was attached. The x86_64 emulator could not start without hardware acceleration, and software CPU emulation was unsupported. Phone pairing, permission behavior, audio capture/playback, latency, interruptions, disconnect and all three network topologies still require device tests. LAN access may be blocked by the cancelled firewall prompt.
Camera, switching, Windows-to-phone audio, combined modes, persistent pairing, automatic reconnect, virtual devices, Bluetooth and Gemini remain unimplemented. Meeting-app compatibility is not claimed. Security has not been independently audited.

APK: android/app/build/outputs/apk/debug/app-debug.apk; 6249699 bytes; SHA-256 736BF74B916A7D164C0C0694D31051B744B22FE42CEBE24058287EDE3F85E906.

## Historical pairing-only snapshot (superseded)
The earlier APK at the same path was overwritten; its hash and feature status below are historical.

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

## Latest v5 physical phone test (2026-12-31)
- Debug APK built and v2 signature verified: 6,251,873 bytes; SHA-256 78634C5AEFF82228638C1519D2EEE1A2340A2ADCBA537113888610B5F2A8C3E4. Installed on TECNO LJ8, API 36.
- On phone hotspot, one-use code was entered, Windows approved the request, and both sides showed paired. Android microphone ON and OFF corresponded to Windows active and inactive status with monitoring enabled. Audible microphone output remains unconfirmed.
- Android speaker enabled; Windows sent system audio and played a test tone. The user reported hearing it on the phone. Capture stopped and Windows disconnected. This is one short test, not validation of latency, quality, interruptions, simultaneous audio or other topologies.
- A temporary public-profile firewall exception for v5 was approved for this test, then removed; exact-program rule count was zero afterward. Camera, switching, reconnect, virtual devices, Bluetooth and Gemini remain unimplemented.

## Development update from 5cdc584

- Android debug APK built offline and installed on the TECNO LJ8. SHA-256: D7D9C6609A694073E03EAF9899F343BDE8F8C574A86FBABE26F7035D40E9B106.
- Windows x64 development package assembled using the existing Electron runtime and updated application archive. The package includes the network refresh control and incoming microphone level meter.
- All 10 Windows automated pairing, media, integration, and speaker tests passed. These cover synthetic microphone PCM over TLS and speaker IPC. Audible monitoring, Windows-to-phone playback with this build, and Wi-Fi router and Windows hotspot topologies still need verification.
- Windows speaker capture now uses 32 ms frames (previously 64 ms) and caps app-side socket backpressure earlier. Actual latency, audio quality, CPU, and RAM were not measured.
- Camera, switching, QR pairing, reconnect, and Windows virtual devices are pending. No release was published.
- The Windows EXE launched and its renderer exposed the updated controls. The physical phone-hotspot microphone attempt did not pair with the test listener and received zero PCM frames. The cause remains unconfirmed.

## v7 camera development update

- Added opt-in JPEG camera preview on Windows and a front/rear switch on Android. Capture uses up to four frames per second. Both apps must support the camera capability.
- Android debug APK built offline and installed on the TECNO LJ8. SHA-256: 2BED36E24F1DF5675760F3F4F92E2077A6D8166D4DB2801233400394879E39C7.
- The Windows v7 EXE launched and rendered the camera controls. All 11 automated tests passed, including interleaved camera and microphone frames and camera cleanup on disconnect.
- Windows confirmed that the TECNO LJ8 paired over the phone hotspot after the code was entered via USB. The tester reported that the v7 features worked. Individual audio quality, audibility, latency, camera switching and other network topologies were not separately logged. QR pairing, automatic reconnection, and Windows virtual devices remain pending.

## v8 pairing update

- Windows displays a QR code and a six-digit entry code. QR includes the existing pinned-TLS pairing token. Six-digit entry discovers Windows locally, asks the Android user to compare the verification label, and sends the PIN over pinned TLS. Both modes require Windows approval.
- All 12 Windows automated tests passed, including the six-digit attempt limit and continued availability of full-code pairing after the limit.
- Android debug APK built offline. SHA-256: 388194CF6787022940093B2D20461B19B384E347EA94F20B81E744C1F05852DD. Windows x64 v8 package assembled. Optical QR scanning and pairing on other Wi-Fi topologies still need a device test.
- The packaged Windows EXE displayed the QR and six-digit code, and a local UDP request returned the matching verification fingerprint without exposing the PIN. The USB test phone was unavailable, so v8 Android pairing was not tested on hardware.
- Physical follow-up on the TECNO LJ8 and Windows over the phone hotspot passed both pairing modes in separate sessions. The tester scanned the QR from the Windows screen, then entered a fresh six-digit code, matched the verification label, and approved on Windows. Windows showed Connected after each test. Other network topologies remain untested with v8.
- Android scanner update built and installed on the TECNO LJ8. The portrait viewfinder uses equal width and height and suppresses the moving scan line. The new scanner opened on the phone.

## v9 Windows-to-Android audio update

- Windows sends 16 ms PCM frames, limits the pending socket writes, and reduces the unused video capture workload. Android requests low-latency output and sizes the playback buffer to the device minimum or 40 ms, whichever is larger. This is a buffer target, not a measured end-to-end latency.
- Android playback failures now stop only the phone speaker. Windows start/stop handlers coordinate capture and session cleanup. Earlier MiCam process crashes were not captured in the TECNO crash buffer.
- All 12 automated Windows tests passed, including backpressure and start/stop checks. Windows v9 was packaged and opened. The debug APK built offline and installed on the TECNO LJ8. SHA-256: 867970AB5CD22C61A21BCB266D048440E226414E234B00728EA893452B6EE520.
- In the TECNO hotspot smoke test, Windows reported streaming and Android reported an active 16 kHz MiCam playback track. No MiCam process crash appeared in the Android crash buffer during the check. Audible delay and longer-run stability remain unmeasured.

## v10 automatic reconnection

- Updated apps can resume an approved session for 30 seconds after an unexpected drop. Reconnection uses an in-memory session token and the same pinned TLS certificate and Windows address. Media remains off after recovery until enabled again.
- All 13 automated Windows tests passed. The reconnection test rejects an incorrect token and confirms that the approved phone resumes without another approval.
- The Windows v10 package opened and rendered pairing options. The Android debug APK built offline and installed on the TECNO LJ8. SHA-256: B6B18DE9F1C401B7DB7ABFF3DB9A0D37C217FBB469DD9FDEEDB79882D0E397CC.
- Physical TECNO hotspot test passed: after QR pairing, the Windows test instance closed only the MiCam connection. The phone resumed the session without another code or approval in about 1.2 seconds, and the connection stayed up through another heartbeat. A full Wi-Fi or hotspot disable/enable cycle remains untested.

## v11 local device settings

- Windows stores the selected interface and each phone's audio preferences. Android stores each PC's microphone, speaker, camera and lens preferences. Use Restore last settings after connecting. Settings are stored independently on each device.
- All 14 automated Windows tests passed, including per-device isolation, persistence across a restart, and preservation of the phone identity across reconnects.
- Windows v11 launched and rendered pairing options. The Android debug APK built offline and installed on the TECNO LJ8. SHA-256: AF8E3EE80FC280163A8A5C91A4707C31B229AEC304EC5E1A29E3A6487FCEB5ED.
- The tester paired v11 on the TECNO hotspot and reported the update working. Reapplying each individual media setting across an app reinstall was not tested.

## v12 Windows interface

- Redesigned the pairing, camera, and audio controls into a responsive dark workspace.
- The packaged v12 EXE rendered at desktop and compact widths without horizontal overflow. The QR and six-digit displays updated correctly, and Disconnect cleared them. All 14 Windows automated tests passed.

## v13 camera controls

- Windows shortens the microphone control to Monitor and adds Auto, 480p, 720p and 1080p requests, preview rotation, and remote front/rear switching after camera capture is started on Android. Windows shows the actual resolution the lens supplies.
- Large JPEG frames are split into bounded messages so microphone frames can still be processed between camera chunks. All 16 automated tests passed, including chunk ordering and camera capability negotiation across reconnect.
- Android debug APK built offline. SHA-256: 1C2B335DA66F63C6C31D894DFDB0B39C6B826241832398B70DEE67EE80BE269F. Windows v13 x64 was packaged.
- v13 installed and opened on the TECNO. The Windows EXE opened, displayed all four camera quality choices and the compact Monitor control, and generated a pairing QR. Physical resolution and remote-control verification was pending at this check.

## v14 pairing stability and settings cleanup

- Removed Restore last settings from both apps. Windows still remembers its selected network. Android still remembers the camera lens and quality.
- A regression test reproduced a desktop disconnect when Windows received a batch of valid HD camera messages larger than 64 KiB. The receiver now applies limits to individual messages and tracks valid media traffic as connection activity.
- Android stops media when the activity goes into the background but keeps the paired socket while the activity exists. All 17 automated tests passed. Android debug APK built offline with SHA-256 7D971CBEA253949574DB24704E5F8E9241E5BAC9D3647B2634D7C68F9F6AB049.
- Windows v14 opened, generated a QR code, and had no Restore button. The TECNO was unavailable over USB, so the reported disconnect was not retested on the phone.

## v15 camera disconnect fix

- Reproduced a disconnect with Base64 camera data encoded as Android JSON. Escaped slashes enlarged the message on the wire even though its decoded payload was within limits.
- The Windows receiver now allows for escaping while keeping the original decoded camera payload limits. All 18 Windows automated tests passed. The packaged v15 EXE opened and generated a pairing QR. The v14 Android APK is compatible.
- In the TECNO hotspot check, Windows displayed live rear-camera frames at 1280 × 720 and 1920 × 1080 while connected. The longer observation check did not complete.

## v16 pairing and camera update

- The Windows EXE opens the QR automatically when a private interface is available. The Android input accepts six digits, and the Windows full-code field is gone. QR payload is 101 characters and retains the TLS fingerprint and full pairing secret. It is displayed larger with black modules on white. Red shading is outside the Android scan square and behind the Windows workspace.
- Auto prioritizes 480p. Camera sends at most one encoded frame in flight, paces Auto based on recent send time, and drops stale work. Windows decodes JPEG frames to a canvas and keeps only the newest pending frame. The camera still uses JPEG.
- All 19 automated tests passed, including compact QR pairing. Windows v16 was packaged. The Android APK built offline with SHA-256 116E8BC5487FCB74FFDA5F3719F21AB5C631CB190372093C72F3020A4BBB9285.
- Installed v16 on the TECNO LJ8. Windows displayed its QR on launch, without a full-code field. During live hotspot checks, the front 1080p preview rendered 41 frames in 10 seconds and the rear Auto 800 × 480 preview rendered 57 frames in eight seconds. Windows stayed connected during both measurement windows.

## v17 Android camera controls

- The Android app exposes camera quality and preview rotation. With v17 on both devices, either app can rotate the same preview without restarting the stream. Android remembers quality and rotation for each PC.
- All 20 automated tests passed, including rotation between camera frame chunks and capability negotiation across reconnect. Windows v17 was packaged and the Android debug APK built offline. SHA-256: E9458BDAF2A3F724D16BA155774AE64574A1FA905B6456851129801E5138AD02.
- Installed v17 on the TECNO LJ8. In a live hotspot session, tapping Rotate preview on Android changed the Windows orientation. Selecting 720p on the phone changed the live rear-camera preview to 1280 × 720 while Windows stayed paired.

## v19 Windows phone capture controls

- Windows can start and stop the paired phone microphone and camera. Android requires the corresponding permission and MiCam in the foreground for capture to start. Monitor still controls local listening on Windows.
- All 22 automated tests passed, including permission refusal without disconnect for both capture modes and capability negotiation across reconnect. Windows v19 was packaged.
- The Android APK built offline. SHA-256: FECA13DFF6F8D3FE56297948CA1104363DB4E3209A6FA438C3572EE8D069C671. The v19 Windows EXE opened, generated a QR, and displayed both new controls.

## Android interface refresh

- Android now uses the Windows MiCam palette and lens mark for its header, launcher icon, and Android launch screen. Pairing, audio and camera controls are grouped into three cards.
- The debug APK built offline and installed on the TECNO. The redesigned screen opened and its layout and logo were visually checked. SHA-256: 1A597CC1253FD665AA9B777832B64F67C4C8CE30B58C5AA9BC22778F72BB2FB0.

## v21 phone preview and app icon

- Android displays a native camera preview on the phone alongside the existing stream. When paired, the preview is the first panel, with audio controls below it.
- Both apps use a charcoal and cyan palette and a high-resolution orbit icon based on the supplied reference. The icon is embedded in the Windows EXE at seven sizes.
- All 22 Windows automated tests passed. The packaged Windows app rendered the updated logo and palette and opened its QR. The Android debug APK built and installed on the TECNO with SHA-256 26E9F3373C3075149873CD0FB1BC1273650CBFBCD11520FDF2D1853FAC5055DE. Simultaneous live preview on the two devices still needs a paired hardware test.

## Android 1.0 Play upload bundle

- The release uses application ID com.nivhax.micam, version code 1, minimum Android API 24, and target API 37.
- The release build completed with R8 and release lint. MiCam-1.0.aab was signed with a dedicated upload key. The signature, package identity, and Desktop copy were verified. SHA-256: 959E5CEB5A32D791300B281B48BA69A3DB9492B60B44D8E5A60F1194BE4B671F.
- The signed release build has not completed paired device testing and has not been uploaded to Play.
