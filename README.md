# Pluck

A YouTube Music player for Android 16 and up, audio only, built with Jetpack Compose and
Material 3 Expressive, with the same look as Siphon, Gallery, Contacts and Dialtone: wallpaper
colours, Google Sans Flex and the same bottom bar.

No account and no Google services. Pluck reads YouTube Music the way a browser does and plays
only the sound. Everything it shows comes from YouTube Music's own catalog, so results are
music: no vlogs, reactions or other plain-YouTube videos.


## Screenshots

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Home, made from your own music"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Now playing"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Library, with automatic playlists">

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Most played this month"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="Home in dark mode"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="200" alt="Search, with the mini player">

Taken on an emulator by the Screenshots workflow (`.github/workflows/screenshots.yml`).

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

- The app's frame and theme, the same as Siphon's: the search bar (with Settings at its end)
  above the Home, Explore and Library tabs, which can be swiped between, and tapped again to go
  back to the top; screens that slide on springs, and predictive back.
- **Search:** YouTube Music's suggestions while you type, then results for songs, music
  videos, albums, artists and playlists, with more loading as you scroll.
- **Album and playlist pages:** cover, title, artist and every song (long playlists keep loading
  as you scroll), with Play, Shuffle and Download all, under a big title that shrinks as you
  scroll, as in Siphon.
- **Artist pages:** YouTube Music's artist page: picture, audience, top songs (with Show all for
  every song of theirs) and a row of their albums and singles, with Play and Shuffle.
- **Playback:** background play with notification, lock-screen and headphone controls; a mini
  player at the bottom of every screen; a full now-playing screen with seek bar, shuffle,
  repeat and the queue (jump to a song, drag it to a new place, or remove it). Dragging Now
  playing down shrinks it back into the mini player; dragging the mini player up opens it. The
  notification has a heart for the song playing.
- **The queue stays:** close the app or restart the phone and the queue is there again, at the
  same spot in the same song. Closing the mini player with its X offers Undo.
- **Automatic playlists** in Library, kept from what you play and like: Most played this month,
  Most played ever, and Liked, not played lately.
- **Not interested:** press and hold a suggestion on Home or Explore to hide it, or everything by
  that artist, from suggestions and radio. Settings lists what's hidden.
- **Icon shortcuts:** press and hold Pluck's icon for Search, Keep listening and Liked songs.
- **Synced lyrics** from LRCLIB, following the song as it plays (plain lyrics when there are no
  timings).
- **Sleep timer:** after some minutes, or at the end of the song.
- **Even sound:** volume levelling from YouTube's own loudness figure for each song, and an
  equalizer with the phone's presets or your own levels.
- **Less data:** songs heard recently are kept (up to 512 MB), so replays start at once and use
  no data.
- **Downloads** for offline listening: any song, album or playlist, fetched in the background
  when there's a connection (or only on Wi-Fi), with their own list in Library, where the ones
  still waiting can be cancelled.
- **Home-screen widget** with what's playing, previous, play/pause and next.
- **Android Auto:** Liked songs, Recently played, Downloads and your playlists to browse and
  play in the car.
- **Sturdier playback,** as in Siphon: when YouTube says "too many requests" or asks to confirm
  you're not a bot, Pluck waits and tries again (and plays a recently heard song from the song
  cache if it's still refused); a song stuck loading, or whose address stops working part way
  through, is looked up again and carries on from the same spot. A song that fails is looked up
  once more, then skipped; after three failures in a row playback stops and says why, and
  pressing play tries again.
- **Queue:** play next, add to queue, start radio and go to artist from any song's menu.
- **Library,** kept on the phone: liked songs (the heart on the now-playing screen, or Like in
  any song's menu), your own playlists (add songs from their menu; rename, reorder, delete),
  recently played, albums and playlists you save, and artists you follow. Past searches show
  under the search field. Import a YouTube or YouTube Music playlist by pasting its link, and
  export the whole library to a file (and import it again on another phone) from Settings.
- **Home** is made from your own music: Listen again, On repeat, your albums and artists, then
  songs, artists, playlists and genres like them, and songs like your own playlists. It's worked
  out on the phone, with no account. Until you've played, liked or saved something, it says so.
- **Explore:** YouTube Music's new albums and singles, charts, trending songs, videos and
  playlists, and mixes.
- **Fast starts:** Home and Explore are kept on the phone and show at once on launch (a fresh
  copy loads behind them when they're stale), recent albums, artists and searches are kept in
  memory, and the launch window matches the app's colours instead of flashing black.
- **Settings:** save data (smaller audio), keep playing with radio, even out volume, show or
  hide music videos, the equalizer, clear the song cache, export and import the library, keep
  or clear the history and past searches, the playback log (what went wrong when songs stopped
  or skipped, to copy and share), and the version, YouTube support version, source code and
  licences.
- **Now playing** can be dragged down to close it, as Siphon's video page can.
- **Radio:** a song played on its own is followed by YouTube Music's radio for it, and whenever
  the queue's last song starts, more radio is added after it, so music keeps going (unless
  repeat is on).
- Builds, releases and keeping up with YouTube's changes, all in GitHub Actions (below).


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

YouTube changes its pages often, and NewPipe Extractor releases fixes for that. Pluck picks
these up by itself, exactly as Siphon does (the same workflows):

- **Updates:** every three hours a GitHub Actions job (`extractor-update.yml`) looks for a new
  extractor release. Ones that change nothing for YouTube (only SoundCloud, Bandcamp and so on)
  are skipped. Each other one is built, unit-tested and run against the real YouTube Music; if
  everything passes, it's written into the build and a release goes out. If it fails, an issue
  points at what changed, and it's tried again on the next run.
- **Nightly check:** every night the latest release is run against YouTube Music. If it's broken
  and the extractor's development branch already has a fix that passes, Pluck ships that commit
  as a hotfix release. If nothing passes, it opens a "YouTube support is broken" issue. The check
  covers Pluck's own YouTube Music client too; a change there that breaks it opens the same issue,
  since that fix is made in Pluck itself.
- **Other libraries:** GitHub's Dependabot (`.github/dependabot.yml`) opens updates on Monday
  mornings; they merge themselves once the build and an emulator walk-through pass
  (`dependabot-merge.yml`) and ship with the next release. Updates of the GitHub Actions
  themselves need a token for that (see CONTRIBUTING.md), and otherwise wait for a person.

No outside service or app is needed: it's all GitHub Actions and Dependabot, which are built
into GitHub.

Releases only happen when the live YouTube Music tests pass and the release APK, shrunk by R8,
gets through a walk-through on an emulator (every tab, Settings, a search and a song playing, losing the connection, and being closed in the
background, `scripts/ci/smoke-test.sh`) without crashing. The same check runs for a shrunk test build: Build
APK → Run workflow with "Shrunk test build" ticked. YouTube won't give songs' audio to GitHub's
servers, so on those the tests check everything except playback; to check playback as well, run
them on a computer at home (CONTRIBUTING.md, "Where the live tests run"). Earlier releases stay
on the Releases page. CONTRIBUTING.md has the details.

## Permissions

- **Internet:** to reach YouTube Music.
- **Foreground service and wake lock:** to keep playing with the screen off or the app in the
  background. The playback notification is a media notification, which Android shows without
  asking for the notification permission.
- **Network state:** to carry on by itself when a lost connection comes back.
- **User-initiated jobs and notifications:** downloads keep going after you leave the app, with a
  notification saying how many songs are left. Android asks about it at the first download; they
  download either way.
- **Modify audio settings:** for the equalizer and volume levelling, which change only Pluck's
  own sound.

## Zapstore

Pluck is set up for [Zapstore](https://zapstore.dev), the Nostr app store. `zapstore.yaml` is
the listing: where releases come from (each GitHub release's signed `pluck-release.apk` and its notes)
and the text the store shows.

Releases reach Zapstore through **Actions › Zapstore publish**, run from a phone after each
release. It needs a signer app that holds your Nostr key, such as Amber or nsec.app:

1. In the signer, make a bunker connection and copy its `bunker://` link.
2. Here, under **Settings › Secrets and variables › Actions**, add it as a secret named
   `SIGN_WITH`. The same link works for every app and every run.
3. Open **Actions › Zapstore publish › Run workflow**, give your `npub` and run it. Keep the
   signer open: it asks you to approve the connection, within three minutes, then each
   signature.

The first run also claims the app for your key, signing Zapstore's claim with the release key
from this repository's secrets; the key never leaves the run. A claim lasts about two years.
The run builds Zapstore's own publishing tool, zsp, with one added file that signs the claim and a
small patch that keeps a relay that is down from blocking the request to your signer (both in
`scripts/ci/zapstore`). The listing shows on zapstore.dev a few minutes after a run. **Dry run** checks everything
(listing, APK, claim) without a signer and sends nothing.

**Zapstore claim** does the claim alone, for the **Claim this app** button on zapstore.dev:
paste the message it asks you to sign into **Actions › Zapstore claim › Run workflow**, then
copy the `signature:` and `cert:` lines from the run's summary back into the claim dialog.

## License

GPL-3.0-or-later, because NewPipe Extractor is GPL. See LICENSE and NOTICE.
