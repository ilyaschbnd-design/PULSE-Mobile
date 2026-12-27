# PULSE Mobile 1.0.0

Android companion app for PULSE Desktop.

## Features
- Connect to a Windows PC by QR code or local IP address.
- View live CPU, GPU, memory, storage, network and fan data.
- Control supported PC actions over the local network.
- Show phone battery and Wi-Fi status on My Screen.
- Configure refresh behavior and keep-screen-awake mode.
- Check and install Android updates from this repository's GitHub Releases.

## Build
- JDK 17
- Gradle 8.7
- Android SDK 35

Run gradle assembleDebug for a debug APK. A signed release APK is built by GitHub Actions when the repository signing secrets are configured.

## Signing secrets
Configure PULSE_KEYSTORE_BASE64, PULSE_KEYSTORE_PASSWORD, and optionally PULSE_KEY_PASSWORD and PULSE_KEY_ALIAS in repository Actions secrets. Never commit the keystore or passwords.

Version: **1.0.0**
