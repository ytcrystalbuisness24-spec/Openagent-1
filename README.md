<div align="center">

<img src="https://website-eight-lilac-65.vercel.app/logo.png" alt="Openagent Logo" width="112">

# Openagent

### By **Hypron Technologies** (`ai.openagt` · `V1.0.0 Hv-beta`)

**An on-device Android AI coding workspace powered by 6 core agents — Antigravity, OpenAI Codex, Claude Code, OpenCode, DeepSeek Harness & Jarvis Live — running natively inside OpenTerm Linux PTY with Keystore-backed quotas, In-App Browser, Connect to PC, Code Editor & original Tom/Jerry/Pom mascots.**

<!-- PLAY_STORE_BADGE_START -->
[![Coming Soon on Google Play](https://img.shields.io/badge/Google_Play-Coming_Soon-7C3AED?style=for-the-badge&logo=google-play&logoColor=white)](https://website-eight-lilac-65.vercel.app/#play-store)
<!-- PLAY_STORE_BADGE_END -->

[Official Website](https://website-eight-lilac-65.vercel.app/) · [Privacy Policy](https://website-eight-lilac-65.vercel.app/privacy) · [Terms of Service](https://website-eight-lilac-65.vercel.app/terms) · [License (GPL-3.0)](LICENSE) · [Attribution Notice](NOTICE)

</div>

---

## Distribution & Build Policy

- **Google Play Store (`Coming Soon`):** Openagent (`ai.openagt`) is preparing for distribution on Google Play. Once `https://play.google.com/store/apps/details?id=ai.openagt` goes live, [Play Store Badge Sync](.github/workflows/playstore_badge_sync.yml) automatically updates the badge above to **Get it on Google Play**.
- **Private CI Artifacts:** Prebuilt `.apk` and `.aab` packages are generated privately inside GitHub Actions workflow runs (`openagent_build.yml`) and are never published to public GitHub Releases.

---

## Core Architecture & Features

- **6 Built-In Agents (Zero Bloat):**
  - **5 Starting Coding CLIs:** **Antigravity** (`agy`), **OpenAI Codex** (`codex`), **Claude Code** (`claude`), **OpenCode** (`opencode`), and **DeepSeek Harness** (`dsh`).
  - **Jarvis Live:** Multimodal voice & accessibility automation protected by `FinancialAppBlocklist` so banking, UPI, and payment apps remain strictly blocked from observation or taps.
- **OpenTerm Embedded Linux PTY:** Real embedded Termux PTY execution inside Openagent with multi-stream HTTP `Range` rootfs download & SHA-256 verification.
- **Smart Model Picker Quotas & Keystore Vault (`AES-256-GCM`):**
  - *Antigravity* stays purely on your official Google account quota or dedicated `GEMINI_API_KEY`.
  - *Codex, Claude Code, OpenCode & DeepSeek Harness* include in-picker quick actions for **OpenCode Zen**, **Kilo Code Gateway**, dedicated CLI keys, or a shared **Universal API Key** (`OPENAGENT_UNIVERSAL_API_KEY`) backed by the local failover router (`127.0.0.1:8080`).
- **Firebase Authentication (`openagent-41ac9`):** Supports **Google Sign-In**, **Email Sign-Up & Verification**, **Phone OTP**, **Password Reset**, **Guest Mode**, and **Delete Account** with per-UID encrypted key isolation.
- **Clean 6-Step Onboarding & Original Mascots:** Zero forced API keys or early logins prior to Linux installation, Recommended hints in security checks, **Connect to PC** in top-level Settings, background task survival on Recents swipe, and 3 original code-drawn Openagent mascots (**Tom**, **Jerry**, **Pom**).
- **IME-Safe Banner Ads Only:** Lightweight Google AdMob Anchored Adaptive Banner ads that hide while the keyboard is active (zero interstitial or rewarded video ads).
- **Security & Secrets Hygiene:** `*.jks`, `*.keystore`, `keystore.properties`, `google-services.json`, `local.properties`, and `.env` files are excluded from Git via `.gitignore` and managed via CI secrets.

---

## Legal & Open-Source License

- **License:** [GNU General Public License v3.0 (GPL-3.0)](LICENSE)
- **Attribution & Notices:** See [`NOTICE`](NOTICE) for full upstream copyright and third-party open-source attribution details.
- **Third-Party Services Disclosure:** All AI services are accessed directly via users' own official third-party free accounts and quotas (BYOK / OAuth), with zero unauthorized reverse-proxying.
- **Support:** [hyprontech.pvt.ltd@gmail.com](mailto:hyprontech.pvt.ltd@gmail.com)
