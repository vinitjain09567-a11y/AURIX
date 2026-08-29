# Pulse v3.4 – Unified Music + Video Navigation

Pulse v3.4 is based on the compile-fixed v3.3 project.

## v3.4 changes

- Startup order remains clean: Pulse logo/name splash with **By Developer Vinit Jain**, then the first-run guide, then player selection.
- Rebuilt the tutorial as a compact **4-page Music + Video Quick Guide**:
  - Music 1/2: library and basic playback
  - Music 2/2: EQ, lyrics, lighting and immersive tools
  - Video 1/2: library, favorites, folders, resume and fullscreen playback
  - Video 2/2: working video tools and direct player switching
- Music Settings now includes **Switch to Video**. It opens Pulse Video directly without closing the whole app.
- Video Settings now includes **Switch to Music**. It returns directly to the Music Player using the existing MainActivity rather than requiring a full app restart.
- Video Settings gained a real **Playback** panel for default speed, repeat-current-video and sleep timer.
- Video Settings also exposes the compact Music + Video tutorial.
- Video settings continue to show only controls that have a real implementation in the video side: Library view, Inside lighting, Outside lighting, 10-band audio effects, Playback, Appearance, Immersive controls, Rescan, player switch, tutorial and About.
- Music-only features such as Offline Lyrics are intentionally not copied into Video Settings.
- About screens updated to **v3.4**.
- `versionCode = 26`, `versionName = "3.4"`.

## Existing features retained

All working v3.3 Music + Video features remain, including automatic offline lyrics for music, Media3 playback, library/search/favorites, EQ, edge lighting, appearance, immersive controls, video resume/fullscreen, and the v3.3 compile fixes.

## Build note

The source was checked for Kotlin parser/syntax errors after the v3.4 edits. A full Android Gradle APK build was not run in this environment because this project archive does not include the Gradle wrapper JAR/scripts. Open it in Android Studio, let Gradle Sync complete, then build the APK.


## v3.5 branding update
- App launcher icon replaced with the supplied AURIX neon A/play/waveform artwork.
- Startup splash uses the supplied full AURIX / PLAY EVERYTHING artwork.
- App label and primary visible branding updated to AURIX.
- Developer credit remains: By Developer Vinit Jain.
- Version: 3.5 (versionCode 27).
