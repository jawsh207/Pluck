# Pluck

A YouTube Music player for Android 16 and up, audio only, built with Jetpack Compose and
Material 3 Expressive, with the same look as Siphon, Gallery, Contacts and Dialtone: wallpaper
colours, Google Sans Flex and the same bottom bar.

No account and no Google services. Pluck reads YouTube Music the way a browser does and plays
only the sound. Everything it shows comes from YouTube Music's own catalog, so results are
music: no vlogs, reactions or other plain-YouTube videos.

## Where the music comes from

Pluck works the way most YouTube Music apps do, in two parts:

- **The catalog** (suggestions, artist pages, albums, radio) comes from YouTube Music's own
  internal API, the one music.youtube.com uses, through a small client built into Pluck.
- **Search and the audio itself** come through
  [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor), which runs YouTube
  Music's search and turns a song into a playable audio-only file. That's the part YouTube
  changes most often, and NewPipe's releases fix it quickly; Pluck picks those up by itself
  (below).

## Why "Pluck"?

Pluck is the audio companion to [Siphon](https://github.com/jawsh207/Siphon), the YouTube app.
Where Siphon *siphons* the video data from YouTube for playback, Pluck *plucks* just the music
out, taking only what it needs and leaving the picture behind. The name also nods to the plucked
string, one of the oldest ways of making music. The launcher icon is a guitar pick with a note cut
out of it.

## Status

Early. Done so far:

- The app's frame and theme, with the search bar above the Home and Library tabs.
- **Search:** YouTube Music's suggestions while you type, then results for songs, music
  videos, albums, artists and playlists, with more loading as you scroll.
- **Album and playlist pages:** cover, title, artist and songs, with Play and Shuffle.
- **Artist pages:** YouTube Music's artist page: picture, audience, top songs and a row of their
  albums and singles, with Play and Shuffle.
- **Playback:** background play with notification, lock-screen and headphone controls; a mini
  player at the bottom of every screen; a full now-playing screen with seek bar, shuffle,
  repeat and the queue (jump to a song or remove it).
- **Queue:** play next, add to queue, start radio and go to artist from any song's menu.
- **Library,** kept on the phone: liked songs (the heart on the now-playing screen, or Like in
  any song's menu), your own playlists (add songs from their menu; rename, reorder, delete),
  recently played, albums and playlists you save, and artists you follow. Past searches show
  under the search field.
- **Home** is built from your listening: Listen again, On repeat, your albums and the artists
  you follow.
- **Now playing** can be dragged down to close it, as Siphon's video page can.
- **Radio:** a song played on its own is followed by YouTube Music's radio for it, and whenever
  the queue's last song starts, more radio is added after it, so music keeps going (unless
  repeat is on).
- Builds, releases and keeping up with YouTube's changes, all in GitHub Actions (below).

Next: caching songs for instant replays, synced lyrics and volume levelling.

Android Auto may come in a future update. The playback service is already the kind Android Auto
connects to, so it can be added without changing how playback works.

## How playback works

Tapping a song queues it with its title, artist and artwork only. The audio file's address is
looked up from YouTube just before the song plays (and a little before the previous one ends),
because YouTube's addresses stop working after some hours. If one expires anyway, say after a
long pause, Pluck looks it up again and carries on from the same spot. A song YouTube won't play
is skipped. The audio is fetched in small pieces, the way YouTube's servers require, as the
best-quality file of the song's own sound (Opus where offered).

## Building

There's no need to build locally: every push to `main` builds a test APK ("Pluck Dev", app id
`app.music.pluck.dev`) in GitHub Actions. To build yourself, use JDK 21 and the Android SDK,
then `./gradlew :app:assembleDev`. Unit tests: `./gradlew :app:testDebugUnitTest`. The live
YouTube Music tests: add `-Plive`.

Signing uses four repository secrets: `DEV_KEYSTORE_BASE64` and `DEV_KEYSTORE_PASSWORD` (key
alias `pluck-dev`) for test builds, `RELEASE_KEYSTORE_BASE64` and `RELEASE_KEYSTORE_PASSWORD`
(alias `pluck`) for releases. Without the dev key, test builds use a throwaway key; releases
refuse to build without the release key.

## Keeping up with YouTube

YouTube changes its pages often, and NewPipe Extractor releases a fix each time. Pluck picks
these up by itself, the same way Siphon does. The nightly check also covers Pluck's own YouTube
Music client; if YouTube Music changes in a way that breaks it, the check opens an issue, since
that fix is made in Pluck itself:

- **Updates:** Renovate (install the Renovate GitHub app on this repository) checks for new
  extractor releases every hour. Each one is built, unit-tested and run against the real
  YouTube Music; if everything passes, Renovate merges it and a release goes out. If it fails,
  the pull request stays open with a comment pointing at what changed.
- **Nightly check:** every night the latest release is run against YouTube Music. If it's broken
  and the extractor's development branch already has a fix that passes, Pluck ships that commit
  as a hotfix release. If nothing passes, it opens a "YouTube support is broken" issue.
- **Other libraries:** Renovate updates them weekly and merges minor and patch updates that
  pass; they ship with the next release. Major updates wait for a person.

Releases only happen when the live tests pass and the release APK opens on an emulator without
crashing. YouTube won't give audio to GitHub's servers, so on those the tests check everything
except playback; to check playback as well, run them on a computer at home (CONTRIBUTING.md,
"Where the live tests run"). Earlier releases stay on the Releases page. CONTRIBUTING.md has
the details.

## Permissions

- **Internet:** to reach YouTube Music.
- **Foreground service and wake lock:** to keep playing with the screen off or the app in the
  background. The playback notification is a media notification, which Android shows without
  asking for the notification permission.

## License

GPL-3.0-or-later, because NewPipe Extractor is GPL. See LICENSE and NOTICE.
