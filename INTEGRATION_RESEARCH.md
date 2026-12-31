# Virtual devices and Bluetooth: investigation
Status: design research only. No virtual camera, audio driver, Bluetooth discovery or Bluetooth audio is implemented or installed. Compatibility with Zoom, Teams, Discord and Google Meet has not been tested.

## Windows virtual webcam
Microsoft documents `MFCreateVirtualCamera` for a software camera source on Windows build 22000 or later. It creates a virtual-camera object to register, unregister or remove; the source ID is the CLSID of a custom media source. Current-user and all-users scopes differ; all-users creation requires administrator permission. Packaged apps must declare webcam capability and respect camera privacy controls.
This is a possible user-mode Media Foundation route, not proof of compatibility with every meeting client and not an implementation. A future source, lifecycle, registration, installer/uninstaller, privacy behavior and client matrix need engineering and testing. A kernel camera driver is not automatically required by this API route.
Source: https://learn.microsoft.com/en-us/windows/win32/api/mfvirtualcamera/nf-mfvirtualcamera-mfcreatevirtualcamera

## Windows virtual microphone and installation
Microsoft SysVAD is a sample WDM virtual audio driver, not a finished MiCam driver. A production virtual capture endpoint would need a designed audio path, WDK build, endpoint behavior, packaging, signing, installation, removal and testing across supported Windows versions and meeting apps.
Microsoft states that new kernel-mode drivers on Windows 10 version 1607 and later require Dev Portal signing, subject to documented exceptions. An EV code-signing certificate is required to establish the dashboard account. Installation of a future signed package would require appropriate administrative consent; this project contains no driver package or installation instructions for one. Do not relax OS security for this prototype.
Sources: https://learn.microsoft.com/en-us/samples/microsoft/windows-driver-samples/sysvad-virtual-audio-device-driver-sample/ and https://learn.microsoft.com/en-us/windows-hardware/drivers/install/kernel-mode-code-signing-policy--windows-vista-and-later-

## Bluetooth
Bluetooth LE discovery or controls could be explored separately from the local encrypted media transport. Android 12+ targets require runtime BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE and BLUETOOTH_CONNECT permissions as applicable. Earlier-version behavior and Windows radio/profile compatibility need testing. Discovery does not itself authenticate a stream; preserve approval and authenticated encryption.
Bluetooth audio depends on platform-supported roles and profiles. No standard Bluetooth headset emulation is claimed. Audio is not implemented; do not imply that either device can act as a headset without validating the exact OS, profile and hardware.
Source: https://developer.android.com/develop/connectivity/bluetooth/bt-permissions
