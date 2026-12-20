# 📦 GDL Android
<div align="center">
  <img src="docs/images/logo.png" alt="GDL Android Logo" width="150"/>

  **A Neobrutalist Android GUI for gallery-dl**
</div>

---

## 📸 Screenshots
<div align="center">
  <img src="docs/images/Home.png" width="19%" />
  <img src="docs/images/History.png" width="19%" />
  <img src="docs/images/Files.png" width="19%" />
  <img src="docs/images/Files2.png" width="19%" />
  <img src="docs/images/Settings.png" width="19%" />
</div>

## ✨ Features

*   **Native Android UI:** Beautiful, bold **Neobrutalism** UI built entirely in Jetpack Compose.
*   **Powered by gallery-dl:** Uses the official Python `gallery-dl` library under the hood via Chaquopy.
*   **Background Downloads:** An application-scoped `DownloadCoordinator` owns the queue, so downloads keep running when you leave the app. A Foreground Service keeps the process alive (with a Cancel action, and Android 15/16 `dataSync` timeout handling).
*   **Smart Queue & History:** Items stay `QUEUED` until they actually run; the History tab shows active / completed / failed / cancelled downloads with high-contrast status badges.
*   **Deduplication Archive:** gallery-dl's SQLite `--download-archive` skips already-downloaded posts; manage or clear entries in the Archive Manager. The archive is only committed after files reached your folder.
*   **Share Intent Support:** Send URLs directly from your browser to GDL Android using the native Android share menu.
*   **Storage (SAF):** On first launch you grant access to a folder (suggested: `Download/GDL`) via the Android folder picker; downloads are copied there through the Storage Access Framework.
*   **WebP Compression:** Optionally convert new downloads (or your existing library) to WebP; originals are only deleted after the converted file is verified.
*   **Engine & App Updates:** Update the bundled `gallery-dl` engine from PyPI (SHA-256 verified, hot-swapped without reinstalling) and check GitHub releases for new app versions (installer is launched manually after download).
*   **Built-in Gallery:** View all your downloaded images in a fast, newest-first grid using Coil, or browse the raw folder structure.
*   **In-App Authentication:** HTTPS-only WebView login that exports cookies for the site's registrable domain (e.g. `accounts.pixiv.net` -> `pixiv.net`); also supports pasting Netscape `cookies.txt` (including `#HttpOnly_` rows). Cookies are excluded from Android cloud backup, and are carried over when using local `.gdl.bkp` Settings Backup & Restore.
*   **Settings & Updates:** Customize your app's theme and download paths, and check for new releases directly within the app.


## 🛠️ Technology Stack

*   **UI:** Jetpack Compose, Material 3
*   **Language:** Kotlin, Python 3.12
*   **Python Integration:** [Chaquopy](https://chaquo.com/chaquopy/)
*   **Architecture:** MVVM (Model-View-ViewModel)
*   **Dependency Injection:** Hilt / Dagger
*   **Image Loading:** Coil
*   **Navigation:** Compose Navigation (Type-Safe Serialization)

## 📦 Requirements

*   Android 8.0 (API 26) or higher.
*   Android Studio Ladybug (or newer) if building from source.

## 🚀 How to Build from Source

1. Clone the repository:
   ```bash
   git clone https://github.com/RenX86/GDL-Android.git
   ```
2. Open the project in Android Studio.
3. You must have **Python 3.12+** installed on your host machine (Windows/Mac/Linux) and available in your system PATH, as Chaquopy requires it to compile the python wheel during the Gradle build.
4. Sync Gradle and press **Run**. Chaquopy will automatically download and bundle the `gallery-dl` package.

## 📁 Project Structure

*   `app/src/main/python/gallery_dl_wrapper.py` — The Python script that interfaces with the gallery-dl library, intercepting logs and download progress.
*   `app/src/main/java/.../python/GalleryDlBridge.kt` — The Kotlin singleton that launches the Python interpreter and talks to the wrapper.
*   `app/src/main/java/.../data/DownloadCoordinator.kt` — Application-scoped download queue (survives Activity/ViewModel destruction).
*   `app/src/main/java/.../service/DownloadService.kt` — The Foreground Service that keeps Android from killing the app during long downloads (handles `onTimeout` on Android 14/15+).
*   `app/src/main/java/.../data/CookieExporter.kt` and `util/OriginAndUrlValidator.kt` — Netscape cookie export and URL / registrable-domain validation (pure JVM, unit tested).
*   `app/src/main/java/.../ui/` — Jetpack Compose screens (`HomeScreen`, `HistoryScreen`, `FileBrowserScreen`, `ArchiveManagerScreen`, `SettingsScreen`, `WebViewLoginScreen`, `UpdateSheet`), the `NeoMarkdown` renderer and the `theme/` Neobrutalism design system.

## 🤝 Contributing

Contributions are welcome! If you have suggestions or want to add support for new features, feel free to open a Pull Request.

## 📝 License

This project is open-source and licensed under the **GNU GPLv3** license. (Note: The underlying `gallery-dl` library is licensed under GPLv2).
