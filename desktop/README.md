# Findroid Desktop

A TV-first Jellyfin client built with Tauri, Rust, and React. It lives alongside the Android app and uses the same Findroid palette and typeface.

## Run locally

Install Node.js 22, Rust with rustup, and the Tauri desktop build prerequisites. On Linux, WebKitGTK also needs GStreamer plugins for your media formats. Install the libav and good plugin sets for H.264 and AAC media. See the [Tauri prerequisites](https://v2.tauri.app/start/prerequisites/).

```sh
cd desktop
npm ci
npm run tauri dev
```

Build the Linux x86-64 Debian package on a Linux x86-64 machine:

```sh
npm run tauri build -- --bundles deb
```

The package is written to `src-tauri/target/release/bundle/deb/`. For a standalone binary on the build machine, run the same command with `--no-bundle` in place of `--bundles deb`.

## Using the TV interface

- Use arrow keys to move the focus ring, Enter to select, and Escape to go back. F11 toggles fullscreen.
- Connect with your Jellyfin credentials or authorize a Quick Connect code from a signed-in Jellyfin client.
- Browse movies, series, seasons, episodes, collections, and cast. Search supports an on-screen keyboard.
- Home includes resume, next up, Watch Later, and latest titles. Reorder or hide shelves under Settings → Home.
- During playback, use the timeline and transport buttons to seek, and the controls for quality, audio, subtitles, and speed. Move focus or the pointer to bring back the controls.
- Text subtitle settings apply to the player and its settings preview. Image subtitles depend on Jellyfin’s ability to burn them in.
- Open a title’s details to download it, or open Downloads to play it offline. Offline decoding depends on the desktop’s media engine and the original file’s codecs.
- Jellyfin permissions apply to playback, downloads, and library scans.

## Storage and playback

Rust makes Jellyfin API calls and keeps account tokens in a user-local file written with restrictive permissions. The local media bridge listens only on loopback and uses a per-launch random URL prefix. It forwards byte ranges and HLS, and restricts media requests to the configured account’s Jellyfin host and media endpoints.

Findroid uses the desktop webview’s video engine. Jellyfin provides HLS transcoding when needed and allowed by the server. The included Linux build uses system WebKitGTK and GStreamer.
