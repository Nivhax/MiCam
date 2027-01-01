# MiCam

**Author** NIKHIL

MiCam pairs an Android phone with a Windows PC over a private IPv4 network. The development builds support Android microphone monitoring on Windows, Windows system audio playback on Android, and an experimental phone camera preview on Windows.

## Android compatibility

MiCam Free Beta supports **Android 7.0 to Android 17** in its build configuration (minimum API 24, target API 37). Device tests are recorded in [TEST_RESULTS.md](TEST_RESULTS.md).

## Pair and stream

1. Connect both devices to the same private network or join the phone's hotspot from Windows. After changing networks, select **Refresh networks** and choose the Windows IPv4 address for that connection.
2. Windows displays a QR code when MiCam opens on a private network. On Android, use **Scan QR code**, or enter the six-digit code and confirm that the verification label matches Windows. Approve the expected request on Windows. If the code expires, select **Create pairing code** to get a new one.
3. Turn on the phone microphone from either app. Windows can start it while MiCam is open on the phone and Android has granted microphone permission. The Windows meter shows incoming signal even with monitoring disabled. Select **Monitor** to listen.
4. Turn on **Speaker** on Android and select **Send Windows audio** on Windows to stream system audio. Disconnect to end the session.

If pairing times out, verify the selected interface, Windows Firewall access for the MiCam executable, and whether the access point isolates clients. Six-digit pairing uses local UDP discovery on port 45871. If discovery is blocked, use the QR code. The listener uses the selected private IPv4 address. After an unexpected drop, MiCam can reconnect for up to 30 seconds if Windows stays at the same address. A new code is needed after a manual disconnect.

5. Turn on the phone camera from either app and allow camera access on Android. Both apps show the live preview. Use the camera controls in either app to choose **Auto**, **480p**, **720p**, or **1080p**, rotate the preview, and switch the active phone camera. The preview reports the actual resolution supported by the current lens. Auto prioritizes up to 480p and adjusts the frame pacing when sending slows down. Higher resolutions use lower frame-rate targets.

## Background control

An active camera stream started while MiCam is open can continue when you lock the phone or switch apps. To start the camera remotely while the phone is already in the background, tap **Enable background control** after pairing on the phone while MiCam is open and allow camera and microphone access. The paired Windows app can then start or stop the microphone and camera while the phone is locked or in another app. Use **Disable background control** or **Disconnect** on the phone to revoke that access. A new pairing requires enabling it again.

## Saved settings

Windows remembers the network interface. Android remembers microphone and phone speaker choices, plus camera lens, quality and rotation, for each paired PC. Start the microphone while MiCam is open and grant microphone access. An active microphone stream can continue while you use another app or lock the screen. Android shows the microphone indicator during capture. If the connection ends, reopen MiCam to resume the microphone. The camera requires a manual start. The active connection and phone speaker can continue in the background. On phones that suspend MiCam when the screen turns off, allow unrestricted battery use for MiCam in Android settings.

## Build and test

- Android requires JDK 17 and Android SDK platform 37. From *android*, run .\gradlew.bat assembleDebug. The APK is under *android/app/build/outputs/apk/debug/app-debug.apk*.
- Windows requires Node.js. From *windows*, run npm ci and npm start. The local v21 development build is under *windows/dist/v21/MiCam-win32-x64/MiCam.exe*. Keep the full folder together. For a fresh package with the taskbar icon, run npx electron-packager . MiCam --platform=win32 --arch=x64 --icon=assets/micam.ico --out=dist from the Windows project folder.
- Run node --test pairing.test.js media.test.js integration.test.js speaker.test.js settings.test.js from *windows*. See [TEST_RESULTS.md](TEST_RESULTS.md) for device verification.

Windows virtual microphone and webcam are pending. See [INTEGRATION_RESEARCH.md](INTEGRATION_RESEARCH.md) for virtual-device research.
