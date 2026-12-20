# 📝 GDL-Android Roadmap & Ideas

This file is a living document to drop ideas, track upcoming features, and plan out the future of GDL-Android. 
Whenever you get a cool idea, just drop it in here so it stays with the code!

## 🚀 Upcoming Features / Ideas
- [x] **Auto-Install Updates:** After downloading the APK via the update checker, the user taps "Open Installer" to confirm the install (the installer is intentionally not launched automatically).
- [x] **Per-Site Authentication:** Create a dedicated UI to manage logins and cookies for specific sites (Twitter, Pixiv, etc.) individually.
- [x] **Download History:** A visual history log showing past downloads, separate from the active queue.
- ~~[ ] **Scheduled Downloads:** Allow users to queue up downloads that only trigger when on Wi-Fi or charging.~~
- ~~[ ] **Bulk Import:** A way to paste a massive list of URLs and have the app queue them all up automatically.~~
- ~~[ ] **Advanced gallery-dl Config:** A dedicated text field in settings for power users to pass raw, custom command-line arguments (e.g., `--write-metadata`, `--range`, `--chapter-filter`).~~
- ~~[ ] **In-App Fullscreen Gallery:** Upgrade the current gallery grid so tapping an image opens a beautiful fullscreen viewer with pinch-to-zoom and swipe gestures.~~
- ~~[ ] **Notification Quick Actions:** Add "Pause", "Resume", and "Cancel" buttons directly inside the Android foreground service download notification.~~
- ~~[ ] **Media Scanner Trigger:** A button to manually force Android to scan the download folder so new images immediately show up in external gallery apps.~~
- ~~[ ] **Quick Settings Tile:** Add an Android notification shade drop-down tile to quickly open the app or start a download directly from your clipboard.~~
- ~~[x] **Settings Backup & Restore:** Export/import settings, saved cookies (`cookies.txt` + User-Agent), and the deduplication archive (`.gdl.bkp` ZIP, with backward-compatible v1 JSON import).~~
- ~~[x] **WebP Support:** Add Cwebp Module in app to convert images to webp format to save space.~~
- ~~[x] **Smart Duplicate Detection:** Implemented via gallery-dl's SQLite `--download-archive` (post-ID based deduplication). Perceptual hashing (pHash) was not implemented.~~

## 🤖 Automations Ideas (Future)
- [ ] **Scheduled Downloads / Subscriptions:**
  - Allow users to "Subscribe" to a profile/URL instead of a one-time download.
  - Add a "Subscriptions" tab to manage saved URLs.
  - Use `gallery-dl`'s `--download-archive` feature to only fetch new posts.
  - Implement a manual "Sync All Now" button as phase 1.
  - Implement Android `WorkManager` for daily/weekly background syncing (phase 2).
  - Add conditions like "Download on Wi-Fi only" or "Download while charging".
  - Add Feature To share Files By QR.
  - Add Yt-dlp.
---
