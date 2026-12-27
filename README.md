# PULSE Mobile 1.1.5

Native Android companion app for PULSE Desktop. The app uses a native Android interface.

## Navigation
- Главная
- Вентиляторы
- Управление
- Мой экран
- Настройки
- О центре

## Features
- QR and manual PC pairing with PC instance verification.
- Live CPU/GPU/RAM/storage/network/fan readings and hardware information.
- My Screen tiles with square, rounded, oval, capsule and wide shapes.
- Free-form touch layout with improved landscape dragging and two-finger resizing; scrolling is disabled only while arranging tiles.
- Optional landscape template mode with swipeable clock, location/weather and media player, live cyberpunk PC telemetry and Windows quick controls.
- Media transport controls and active player/source detection through Android notification access.
- Save or cancel the layout; saved positions and sizes are retained.
- A dedicated charging reminder with a configurable threshold from 10% to 50% in 5% steps.
- Tap-to-select dialogs for tile shape, size and data style.
- Dark, light, neon, graphite, white and retro interface themes.
- Two-column portrait and three-column landscape defaults; custom tile geometry adapts to both orientations.
- Phone model, manufacturer, Android version and LAN details in the connection panel.
- Disconnect and supported PC control commands over the authenticated local session.

Pairing uses a one-time QR code and a short-lived pairing code. It does not depend on a fixed IP address or hardware identifier.

## Build
- JDK 17
- Gradle 8.7
- Android SDK 35

Run gradle assembleDebug for a debug APK. Signed releases require the repository signing secrets.

Version: **1.1.5**

## Persistent Android update signing
Configure repository Actions secrets before distributing update APKs:
- PULSE_KEYSTORE_BASE64 — Base64 of the permanent JKS signing keystore.
- PULSE_KEYSTORE_PASSWORD — keystore password.
- PULSE_KEY_ALIAS — key alias (default pulse).
- PULSE_KEY_PASSWORD — key password.

Keep the same keystore for every future release. Do not commit the keystore or passwords to this repository.
