# <img src="https://raw.githubusercontent.com/Nivhax/MiCam/v0.1/windows/assets/micam.png" alt="" width="42" valign="middle"> MiCam

## Download MiCam v0.1

[![Download for Android](https://img.shields.io/badge/Download-Android-2E7D32)](https://github.com/Nivhax/MiCam/releases/download/v0.1/MiCam.apk)
[![Download for Windows](https://img.shields.io/badge/Download-Windows-1769AA)](https://github.com/Nivhax/MiCam/releases/download/v0.1/MiCam-Setup.exe)

[View the MiCam release and its assets](https://github.com/Nivhax/MiCam/releases/tag/v0.1)


**Author** NIKHIL

MiCam pairs an Android phone with a Windows PC over a private IPv4 network. The development builds support Android microphone monitoring on Windows, Windows system audio playback on Android, and an experimental phone camera preview on Windows.

## Pair and stream

1. Connect both devices to the same private network or join the phone's hotspot from Windows. After changing networks, select **Refresh networks** and choose the Windows IPv4 address for that connection.
2. Windows displays a QR code when MiCam opens on a private network. On Android, use **Scan QR code**, or enter the six-digit code and confirm that the verification label matches Windows. Approve the expected request on Windows. If the code expires, select **Create pairing code** to get a new one.
3. Turn on the Android microphone. The Windows meter shows incoming signal even with monitoring disabled. Select **Monitor** to listen.
4. Turn on **Speaker** on Android and select **Send Windows audio** on Windows to stream system audio. Disconnect to end the session.

If pairing times out, verify the selected interface, Windows Firewall access for the MiCam executable, and whether the access point isolates clients. Six-digit pairing uses local UDP discovery on port 45871. If discovery is blocked, use the QR code. The listener uses the selected private IPv4 address. After an unexpected drop, both v10 apps can reconnect for up to 30 seconds while the phone stays in MiCam and Windows keeps the same address. Turn media back on after reconnecting. A new code is needed after a manual disconnect.

5. Select **Start camera** on Android and allow camera access. Use the camera controls in either app to choose **Auto**, **480p**, **720p**, or **1080p**, rotate the preview, and switch the active phone camera. The preview reports the actual resolution supported by the current lens. Auto prioritizes up to 480p and adjusts the frame pacing when sending slows down. Higher resolutions use lower frame-rate targets.

## Saved settings

Windows remembers the network interface. Android remembers the last camera lens and quality for each paired PC. Start media with its own control. Leaving the Android app pauses microphone, camera, and phone speaker playback while keeping the pairing active if Android keeps the app running.

## Build and test

- Android requires JDK 17 and Android SDK platform 37. From *android*, run .\gradlew.bat assembleDebug. The APK is under *android/app/build/outputs/apk/debug/app-debug.apk*.
- Windows requires Node.js. From *windows*, run npm ci and npm start. The local v17 development build is under *windows/dist/v17/MiCam-win32-x64/MiCam.exe*. Keep the full folder together.
- Run node --test pairing.test.js media.test.js integration.test.js speaker.test.js settings.test.js from *windows*. See [TEST_RESULTS.md](TEST_RESULTS.md) for device verification.

Windows virtual microphone and webcam are pending. See [INTEGRATION_RESEARCH.md](INTEGRATION_RESEARCH.md) for virtual-device research.
