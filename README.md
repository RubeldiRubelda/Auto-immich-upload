# Auto Immich Upload

Native Android app for bulk-uploading DJI camera footage from an external USB/SD storage device to an Immich public album.

## Getting started

1. Download the APK from the latest successful **Android APK** [Actions run](https://github.com/RubeldiRubelda/Auto-immich-upload/actions).
2. Connect the camera in file transfer / mass-storage mode, or use a USB-C card reader.
3. In Immich, share an album publicly and enable **Allow uploads**.
4. Paste the album share URL (e.g. `https://photos.example.org/share/your-key` or `https://photos.example.org/s/custom-slug`) into the app. Enter its password if required. For a direct LAN/VPN connection, a private IPv4 HTTP URL such as `http://192.168.1.100:2283/s/custom-slug` is also supported.
5. Use **DCIM auswählen** in Android's system file picker to select the camera's DCIM folder; selecting a readable storage root containing DCIM also works. On Android's external storage provider, a DCIM subfolder is accepted and only that subtree is scanned.
6. Tap **Bulk-Upload starten** and confirm the destination is public. Keep the camera connected until the transfer completes.

The app recursively scans DCIM for videos; optionally include supported photos. DJI LRF preview files, subtitles and non-media files are not uploaded. Files are streamed in their original format, without creating a temporary copy or converting the video.

## Reliability and limitations

- Foreground data-sync service with persistent notification, cancellation and a partial wake lock. Android 15+ has a six-hour background data-sync allowance per 24 hours. Force-stopping, rebooting, USB removal and some vendor battery policies can interrupt uploads.
- Successful file transfers are recorded locally per destination using document URI, file size and modification date. Reopen and start the bulk upload again to skip recorded files and retry failures. The current file restarts from the beginning; there is no byte-range resume.
- Files with unavailable modification date or size are sent again. Immich's duplicate detection can avoid an extra stored copy. Clear the local history if media were deleted on the server or if a reused camera card contains files with indistinguishable metadata.
- Up to three attempts for transient failures; permanent HTTP errors are listed, not silently marked successful.
- Uses Android Storage Access Framework; no broad storage permission. MTP/PTP cameras must be exposed by a document provider or used with a USB card reader. The folder selection is remembered, but Android may require granting access again after reconnecting.
- Supports the Immich v2 public album flow (upload then add to album) and v3+ public upload flow (automatic album association); v3+ password login uses the server-issued cookie. Tested against API definitions, not a live server. Use an up-to-date Immich server.
- HTTPS is recommended; TLS certificates must be trusted by Android. Explicit HTTP links are supported only for literal private IPv4 addresses (RFC1918 and the 100.64/10 Tailscale/CGNAT range); HTTP is not TLS-encrypted. Use only across a trusted LAN or active VPN. The app does not establish or verify a VPN tunnel. HTTP redirects are deliberately not followed; use the final canonical share URL. No API key is necessary. The password is held in memory during the job; the URL is stored in private app settings and app backup is disabled.
- Uploads preserve file modification timestamp (creation time is approximated from it); server metadata extraction can read embedded DJI timestamps. Nothing is deleted from the camera.
- Debug APK is for testing. Debug builds may use different signing keys across runners, requiring uninstall before updating.

## Build

Requires JDK 17, Android SDK 35, Android Gradle Plugin 8.8.2 and Gradle 8.10.2.

```sh
gradle :app:assembleDebug :app:lintDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions builds and lints on push or pull request and uploads the APK artifact.
