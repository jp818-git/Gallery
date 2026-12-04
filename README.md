# Gallery – Android Studio Project

Offline media viewer for images and videos, implemented from `PRD.md` (v1.0).
Kotlin · Jetpack Compose · Material 3 · Media3 · Coil 3 · Package `com.gallery.offline` · minSdk 26 · **no INTERNET permission**.

## Open & run
1. Android Studio → **Open** this folder, let Gradle sync (JDK 17).
2. Run the `app` configuration on a device/emulator (API 26+).
3. Open Settings (gear) › Folders › **Add folder** and pick a folder (internal storage or SD card).
   Note: Android 11+ does not let apps be granted the storage root or `Download`; pick e.g. `DCIM`, `Pictures`, `Movies`.

## PRD coverage
| PRD area | Implementation |
|---|---|
| Folder trees via SAF, persisted, recursive | `MediaRepository` (`OpenDocumentTree`, `takePersistableUriPermission`, `DocumentsContract` walk) |
| Only selected folders; no MediaStore / broad permission | Repository is the only media source; manifest has no permissions |
| Revoked / unmounted storage | Tree shows an "unavailable" card with Remove |
| Pictures grid, viewer, pinch zoom, swipe, share, delete, rename, properties (swipe up or ⓘ), EXIF | `GalleryApp.kt`, `Viewers.kt` |
| Multi-select, select all, bulk share/delete | Long-press → `SelectionBar` |
| Videos grid, duration overlay, Media3 playback, seek, share, delete | `Viewers.kt` (`PlayerView` controller) |
| Secure Folder: PIN (PBKDF2) + optional biometric, AES-256-GCM via Keystore, verify-before-delete, restore to original folder, permanent delete | `SecureVault.kt`, `SecureScreens.kt` |
| Light / dark / system, newest first, Folder/Pictures/Videos + gear | `Theme.kt`, `GalleryViewModel` |
| Phone + tablet | Adaptive grid; `NavigationRail` at ≥600dp |

## Known limitations
- Rename/delete/restore depend on the document provider granting write access.
- Secure Folder handles images only (per PRD); decryption is in-memory per image.
- Hidden folders (names starting with `.`) are skipped during scanning.
- Versions in `build.gradle.kts` come from the Phase 1 README; adjust if sync reports a mismatch.

## Recycle Bin
Settings › Recycle Bin › *Enable Recycle Bin*. When on, deleted pictures/videos are copied into app-private storage (verified) and then removed from the source folder. Restore returns them to their original folder; the bin can be emptied manually and items older than 30 days are purged automatically on app start.
