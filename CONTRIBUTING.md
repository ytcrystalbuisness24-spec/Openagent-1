# Contributing to Openagent

Thank you for helping improve **Openagent** (`ai.openagt`) by **Hypron Technologies**!

## Ways to help

- **Report a bug or crash:** Follow [ISSUE_GUIDE.md](ISSUE_GUIDE.md) and open an issue at [Openagent Issues](https://github.com/ytcrystalbuisness24-spec/Openagent-1/issues) with phone model, Android version, app version, and Diagnostics logs.
- **Website & Policy Info:** [https://website-eight-lilac-65.vercel.app/](https://website-eight-lilac-65.vercel.app/)
- **Support Email:** [hyprontech.pvt.ltd@gmail.com](mailto:hyprontech.pvt.ltd@gmail.com)

## Engineering Standards

1. **Performance & Stability:** Keep cold start fast, DEX method registers clean across Android 7–16, and UI responsive on low-RAM devices.
2. **Security & Privacy:** Never commit `*.jks`, `*.keystore`, `google-services.json`, API keys, or `.env*` secrets. Respect `FinancialAppBlocklist` and Keystore AES-256-GCM encryption.
3. **Genuine Integrations Only:** Zero mock CLIs, synthetic models, or fake proxies. Every CLI and Firebase sign-in path must use official APIs.
4. **Testing:** Run JVM unit tests (`./gradlew :app:testDirectDebugUnitTest :app:testPlayDebugUnitTest`), Go bridge tests (`go test ./...` inside `agy_ide_bridge`), and real-device / emulator checks before merging to `main`.

## License

By contributing, you agree that your contribution is licensed under the [GNU General Public License v3.0 (GPL-3.0)](LICENSE), in compliance with Openagent's licensing terms and [NOTICE](NOTICE).
