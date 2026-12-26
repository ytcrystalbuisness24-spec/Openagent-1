<div align="center">

<img src="website/logo.png" alt="OpenAgent Logo" width="112">

# OpenAgent

### By **Hypron Technologies** (`ai.openagt`)

**An on-device AI coding workspace for Android — Antigravity, OpenAI Codex, Claude Code, OpenCode, and DeepSeek Harness inside an embedded Termux Linux PTY with a local Keystore-backed failover router (`127.0.0.1:8080`), In-App Browser, Code Editor, and Jarvis Live.**

<!-- PLAY_STORE_BADGE_START -->
[![Coming Soon on Google Play](https://img.shields.io/badge/Google_Play-Coming_Soon-7C3AED?style=for-the-badge&logo=google-play&logoColor=white)](https://website-eight-lilac-65.vercel.app/)
<!-- PLAY_STORE_BADGE_END -->

[Official Website](https://website-eight-lilac-65.vercel.app/) · [Privacy Policy](https://website-eight-lilac-65.vercel.app/privacy) · [Terms of Service](https://website-eight-lilac-65.vercel.app/terms) · [License (GPL-3.0)](LICENSE) · [Attribution Notice](NOTICE)

</div>

---

## Distribution & Build Policy

- **Google Play Store:** OpenAgent (`ai.openagt`) is preparing for distribution on Google Play. Once the Play Store listing goes live (`https://play.google.com/store/apps/details?id=ai.openagt`), the automated [Play Store Badge Sync](.github/workflows/playstore_badge_sync.yml) workflow switches the badge above to **Get it on Google Play**.
- **Private CI Artifacts:** Prebuilt `.apk` and `.aab` packages are generated privately inside GitHub Actions workflow runs and are never published to public GitHub Releases.

---

## Core Architecture & Features

- **Real Termux Linux PTY Execution:** Runs coding CLIs directly inside the embedded on-device Termux Linux environment with streaming terminal I/O.
- **Preserved Primary CLIs:** Supports **Antigravity**, **OpenAI Codex**, **Claude Code**, **OpenCode**, and **DeepSeek Harness**.
- **One-Time 4-Step Free-Tier Chained Onboarding:**
  - *Antigravity & OpenCode* stay on their native authentication and quotas.
  - *Codex, Claude Code, and DeepSeek Harness* offer a one-time 4-Step Wizard (`Official Free Account -> OpenCode Zen Free -> Kilo Code Gateway -> Hermes Agent`) with Android Keystore (`AES-256-GCM`) credential storage and no re-prompts unless explicitly logged out.
- **Local Failover Quota Router (`127.0.0.1:8080`):** Automatically switches silently across the user's configured credentials (`Official -> Kilo Code Gateway -> OpenCode Zen -> Hermes / OpenRouter`) on `HTTP 429`, `402`, `403`, or timeouts.
- **Optional Free Ad-Supported Agents (Settings):** 1-click official Termux installers for **Freebuff CLI** (`npm install -g freebuff`) and **OmniRush CLI** (`npm install -g omnirush@latest && omnirush login`).
- **IME-Safe Adaptive Banner Ads:** Official Google AdMob Anchored Adaptive Banner anchored above the composer/input bar and hidden while the soft keyboard is active.
- **Security & Secrets Hygiene:** `*.jks`, `*.keystore`, `keystore.properties`, `google-services.json`, `local.properties`, and `.env` files are excluded from Git via `.gitignore` and managed through environment secrets.

---

## Legal & Open-Source License

- **License:** [GNU General Public License v3.0 (GPL-3.0)](LICENSE)
- **Attribution & Notices:** See [`NOTICE`](NOTICE) for full upstream copyright and third-party open-source attribution details.
- **Third-Party Services Disclosure:** All AI services are accessed directly via users' own official third-party free accounts and quotas (BYOK / OAuth), with zero unauthorized reverse-proxying.
- **Support:** [hyprontech.pvt.ltd@gmail.com](mailto:hyprontech.pvt.ltd@gmail.com)
