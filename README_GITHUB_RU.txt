PULSE MOBILE 1.0.0 — GITHUB ACTIONS

Сборка APK выполняется workflow Build PULSE Android APK.
При отсутствии signing secrets собирается debug APK для проверки.
Для публикации подписанного релиза добавьте secrets:
- PULSE_KEYSTORE_BASE64
- PULSE_KEYSTORE_PASSWORD
- PULSE_KEY_PASSWORD (если отличается от пароля хранилища)
- PULSE_KEY_ALIAS (необязательно, по умолчанию pulse)

Не загружайте keystore и пароли в Git. Релиз запускается через workflow Publish PULSE Android Release.
