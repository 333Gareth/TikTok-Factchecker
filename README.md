# FactPill Live (v1.0 Android)

A lightweight floating debate fact-checker and TikTok Live chat screen-reader for Android.

## Features
- **Draggable Floating Pill** (`SYSTEM_ALERT_WINDOW`) that floats over TikTok Live.
- **TikTok Chat Screen-Reader** (`AccessibilityService`) that captures live comments, filters out spam ("joined", "liked the LIVE"), and highlights numeric/factual claims with a ⚡ badge.
- **Live Audio Capture** (`SpeechRecognizer`) to transcribe spoken debate claims on demand.
- **Dual-Mode Fact-Check Engine**:
  - **Free Mode (Zero Setup):** Queries DuckDuckGo Instant Answers & Wikipedia REST API.
  - **Pro AI Mode (Optional):** Drop in a Gemini API key in the app to unlock web-grounded AI verdicts (`TRUE` / `FALSE` / `MISLEADING`) and **Logical Fallacy detection**.
- **1-Tap TikTok Receipts:** Formats verdicts under 140 characters for instant copying and pasting into chat, plus a local Saved Receipts Vault.

## How to Build the Downloadable APK (Free via GitHub Actions)
1. Create a new repository on [GitHub](https://github.com/new) (public or private).
2. Unzip `FactPill-Live-v1-Android.zip` and upload all files (including the `.github/workflows/build-apk.yml` folder) to the repository.
3. Open the **Actions** tab on GitHub — the **Build FactPill Live APK** workflow will run automatically (~3 minutes).
4. Once green, click the workflow run and download **`FactPill-Live-v1-APK`** under **Artifacts**.
5. Unzip it on your Android phone and install `app-debug.apk`.

## Android 13+ Sideload Tip
Android blocks Accessibility permissions on sideloaded APKs by default. To enable the TikTok Chat Reader:
1. Open **Settings → Apps → FactPill Live**.
2. Tap the **⋮** menu in the top-right corner and select **Allow restricted settings**.
3. Return to FactPill Live and tap **Enable** next to *TikTok Chat Reader*.
