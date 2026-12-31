# MiCam

**Author** NIKHIL

MiCam pairs an Android phone with a Windows PC over a private IPv4 network. The development builds support Android microphone monitoring on Windows, Windows system audio playback on Android, and an experimental phone camera preview on Windows.

## Pair and stream

1. Connect both devices to the same private network or join the phone's hotspot from Windows. After changing networks, select **Refresh networks** and choose the Windows IPv4 address for that connection.
2. Select **Create pairing code** on Windows. On Android, use **Scan QR code**, or enter the six-digit code and confirm that the verification label matches Windows. Approve the expected request on Windows. The code expires after two minutes. The full copy-and-paste code is also available.
3. Turn on the Android microphone. The Windows meter shows incoming signal even with monitoring disabled. Select **Monitor** to listen.
4. Turn on **Speaker** on Android and select **Send Windows audio** on Windows to stream system audio. Disconnect to end the session.

If pairing times out, verify the selected interface, Windows Firewall access for the MiCam executable, and whether the access point isolates clients. Six-digit pairing uses local UDP discovery on port 45871. If discovery is blocked, use the QR code. The listener uses the selected private IPv4 address. After an unexpected drop, both v10 apps can reconnect for up to 30 seconds while the phone stays in MiCam and Windows keeps the same address. Turn media back on after reconnecting. A new code is needed after a manual disconnect.

5. Select **Start camera** on Android and allow camera access. In the v13 Windows app, choose **Auto**, **480p**, **720p**, or **1080p**, rotate the preview, and switch the active phone camera. The preview reports the actual resolution supported by the current lens. Auto starts up to 720p and can reduce to 480p when frames take too long to encode or send.

## Saved settings

MiCam stores selections on each device. Windows remembers the last network interface and the monitoring and speaker-streaming choices for each phone. Android remembers microphone, speaker, camera and lens choices for each PC. After connecting, select **Restore last settings** to reapply the choices on that device. Pairing and reconnection still leave media off until you enable it or restore settings.

## Build and test

- Android requires JDK 17 and Android SDK platform 37. From *android*, run .\gradlew.bat assembleDebug. The APK is under *android/app/build/outputs/apk/debug/app-debug.apk*.
- Windows requires Node.js. From *windows*, run npm ci and npm start. The local v13 development build is under *windows/dist/v13/MiCam-win32-x64/MiCam.exe*. Keep the full folder together.
- Run node --test pairing.test.js media.test.js integration.test.js speaker.test.js settings.test.js from *windows*. See [TEST_RESULTS.md](TEST_RESULTS.md) for device verification.

Windows virtual microphone and webcam are pending. See [INTEGRATION_RESEARCH.md](INTEGRATION_RESEARCH.md) for virtual-device research.
