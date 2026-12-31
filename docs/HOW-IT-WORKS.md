# How Pluck works

A plain-language guide to the app: what each part does and where it lives in the code. No
programming knowledge needed. File paths are inside `app/src/main/java/app/music/pluck/`.

## The big picture

YouTube Music has no way in for apps without an account, and no official way to play its music
in another app. Pluck instead talks to YouTube Music the way its own web player does, in two
parts, as most YouTube Music apps do:

- **YouTube Music's own API** ("InnerTube", which music.youtube.com uses) for the catalog:
  suggestions, artist pages, albums and radio. Pluck has a small client for it. Because it asks
  YouTube Music rather than YouTube, only music comes back.
- **NewPipe Extractor**, a library made by the NewPipe project, for search and for the audio:
  it turns a song into a playable, audio-only file.

YouTube changes how songs are delivered now and then, which breaks the extractor until NewPipe
releases a fix. Pluck is built so that fixes arrive without anyone touching the code: all the code that
talks to the extractor is in one place (`extract/`), and GitHub Actions updates, tests and
releases the app by itself (see "Keeping up with YouTube" below). This works the same way as in
Siphon, Pluck's sister app for video.

There's no account. Your library (liked songs, playlists, history, saved albums, followed
artists and past searches) is kept on the phone, in a database that goes with Android's backups.

## Screens

The app keeps a stack of screens, with Home at the bottom (`ui/Navigation.kt`, shown by
`ui/PluckApp.kt`, which is Siphon's frame). Opening a screen puts it on top, sliding in on a
spring; Back takes it off, and the back gesture shrinks the screen as it's dragged (predictive
back). A covered screen keeps its scroll position and typed text, and search results,
albums and playlists keep every song that had loaded (`ui/KeptLists.kt`), as they do when the
phone is turned. The three tabs can be swiped
between, and tapping the open tab again takes it back to the top
(`ui/components/ScrollToTop.kt`). Settings rows are Siphon's (`ui/components/Rows.kt`).

| Screen | What it's for | File |
| --- | --- | --- |
| Home | The search bar (with the Settings gear) above the Home, Explore and Library tabs | `ui/PluckApp.kt`, `ui/components/SearchPill.kt` |
| Home tab | Your Listen again, On repeat, albums and artists, then rows made from your music | `ui/home/HomeTab.kt`, `ui/home/ShelvesState.kt`, `data/ForYou.kt`, `data/Taste.kt` |
| Explore tab | YouTube Music's new releases, charts, trending and mixes | `ui/explore/ExploreTab.kt` |
| Library tab | Liked songs, Recently played, automatic playlists, playlists, saved albums, followed artists | `ui/library/LibraryTab.kt` |
| Liked songs, Recently played | The songs, with Play and Shuffle | `ui/library/SongListScreen.kt` |
| Automatic playlists | Songs Pluck picks from what's played and liked | `ui/library/AutoPlaylists.kt`, `data/AutoPlaylist.kt` |
| Settings | Save data, radio, history, and About | `ui/settings/SettingsScreen.kt`, `player/PlayerPrefs.kt` |
| One of your playlists | Its songs, which can be moved or removed; rename or delete it | `ui/library/MyPlaylistScreen.kt` |
| Search | Suggestions while typing, then results with filters | `ui/search/SearchScreen.kt`, `ui/search/SearchState.kt` |
| Album or playlist | Cover, title, songs, Play and Shuffle | `ui/collection/CollectionScreen.kt` |
| Artist | Picture, songs, albums, Play and Shuffle | `ui/artist/ArtistScreen.kt` |
| Now playing | Big artwork, the heart, seek bar, all the controls, the queue; drag it down to close | `ui/player/NowPlayingScreen.kt` |

Under every screen except Now playing sits the **mini player** (`ui/components/MiniPlayer.kt`)
while something is queued: artwork, title, artist, play/pause, next and close, with a thin
progress line. Close stops playback and empties the queue, with a message whose
Undo puts it back where it was. Tapping it opens Now playing, and so does dragging it up.

A long press on a card (`ui/components/ItemMenu.kt`) offers a song's menu, and for a suggestion
Not interested, which hides that song, album, playlist or artist, or everything by a song's artist
(`data/NotInterested.kt`). What's hidden is left out of Home's and Explore's rows and of radio, but
still shows in searches, on artists' pages and in the library. Settings lists it, to undo any.

A long press on the app's icon offers Search, Keep listening (plays the queue from where it was)
and Liked songs (`Shortcuts.kt`).

Messages at the bottom of the screen (such as "Added to queue") come from `ui/Messages.kt`.

The look (wallpaper colours, Google Sans Flex, page and card colours) is in `ui/theme/Theme.kt`
and the bottom bar in `ui/components/BottomBar.kt`, both the same as in Siphon, Gallery,
Contacts and Dialtone. Page headers, Play and Shuffle buttons and the loading spinner are in
`ui/components/PageParts.kt`.

### Search

While you type, YouTube Music's suggestions show under the field, asked for a quarter of a second after
you stop typing. The arrow at the end of a row copies it into the field to keep editing.

Searching shows results with chips for Songs (the default), Videos, Albums, Artists and
Playlists. More results load as you near the end of the list. If YouTube can't be reached or
refuses, the screen says which (no connection, blocked for a while, the page changed) with a Try
again button (`ui/components/ErrorState.kt`).

Result rows (`ui/components/MusicRows.kt`) show a song's artwork, title, artist and length; an
album or playlist's cover with what it is and who made it; an artist's picture and subscribers.
Artwork is loaded and cached by Coil. Numbers are shortened the phone's way ("1.2M", "34K";
`ui/components/Counts.kt`), and lengths written as "4:13" (`data/Formatting.kt`).

Tapping a song plays it with radio after it. Every song's menu (the three dots) offers Play
next, Add to queue, Start radio and Go to artist.

### Albums, playlists and artists

Album and playlist pages load the first part of their songs, then more as you scroll. Shuffle and
Download all load the rest first. Albums
number their songs and show the album cover beside each. Play plays from the top, Shuffle in
random order, and tapping a song plays the list from it.

Artist pages are YouTube Music's own: the artist's picture and audience, their top songs and a
row of their albums and singles. Albums opened from there are YouTube Music album pages too. In
the rare case YouTube Music lists no songs for an artist, Pluck searches for the artist's name
and keeps only the songs credited to them (`extract/ArtistMatch.kt`).

### Home and Explore

Explore shows YouTube Music's own Explore page and, after it, its Home page for someone without
an account (trending playlists, new and trending songs, mixes), as rows ("shelves") of songs,
albums, playlists and artists.

Home is made from the user's own music. First come Listen again, On repeat, their albums and the
artists they follow, then rows put together on the phone, since YouTube Music gives no
recommendations without an account (`data/ForYou.kt`): songs from the radio of a few of their
songs, more from their top artists, artists like those and playlists they're in (both from the
artists' pages), playlists of up to two genres, and songs like up to two of their own playlists.
Who their top artists are comes from what they follow, like, play and add to playlists
(`data/Taste.kt`). YouTube Music doesn't say what genre an artist is, so genres are read from the
names of the playlists they're in. The rows are made again when Home opens if they're more than
three hours old, or ten minutes if the top artists have changed. Until something has been played,
liked, saved, followed or added to a playlist, Home says there's nothing yet.

Each tab's rows are kept on the phone (`data/ShelfCache.kt`, like Siphon's list cache), so the app opens showing
what it showed last time, with no spinner and even offline; if that copy is stale (for
Explore, half an hour old), a fresh one loads behind it and replaces it (`ui/home/ShelvesState.kt`). Pulling a
tab down loads it again. Tapping a song plays it with radio after it; albums,
playlists and artists open their page. YouTube Music's own playlists ("RDCLAK…") are read from
YouTube Music like albums are.

## Your library

Everything you keep is in `data/`: the tables are in `Entities.kt`, the database (pluck.db) in
`PluckDatabase.kt`, the queries in `Daos.kt`, and `Library.kt` is what the screens and the player
use. Each entry keeps the song's title, artist and artwork, so the library shows and plays without
going online first.

- **Liked songs:** the heart on Now playing, or Like in any song's menu. Liked songs show a small
  heart in lists.
- **Playlists:** your own, made in the app. Add to playlist (in a song's menu or on Now playing)
  opens a sheet of your playlists with ticks, and New playlist
  (`ui/library/PlaylistDialogs.kt`). A playlist's songs can be moved to the top, up, down or to
  the bottom, or taken out; the playlist can be renamed or deleted. This works as in Siphon.
- **Recently played:** each song that starts playing is recorded, with how many times it's been
  played (used for On repeat on Home) and, for about a year, when. Songs can be taken out, or the
  history cleared.
- **Automatic playlists** (`data/AutoPlaylist.kt`): Most played this month (the last 30 days),
  Most played ever, and Liked, not played lately (not in the last 30 days). They're worked out
  from the history and liked songs each time they're shown, up to 50 songs each, and are listed
  once they have five.
- **Saved albums and playlists, followed artists:** the bookmark on an album or playlist's page,
  and Follow on an artist's.
- **Past searches:** shown under the search field (all of them when it's empty), each with a
  cross to forget it.
- **Importing a playlist** (`ui/library/ImportPlaylistDialog.kt`, `ui/library/PlaylistImport.kt`): Import on the Library tab
  takes a YouTube or YouTube Music link (`collectionUrlFromLink` in `extract/MusicJson.kt` finds
  the playlist or album in it), reads every song a part at a time, and makes one of your own
  playlists of them.
- **Library files** (`data/LibraryFiles.kt`): Export library in Settings writes liked songs,
  your playlists, saved albums and playlists and followed artists to a JSON file you pick;
  Import library adds one back (nothing already here is removed, songs already liked keep their
  dates, and a playlist that's already here with the same songs isn't added twice). History isn't included.
- **Downloads** (`data/Downloads.kt`): a song's best audio file fetched for offline listening
  into the app's own files, in pieces like streaming (`data/PieceFetcher.kt`), by a
  job that waits for a connection, or for Wi-Fi if Settings says so (`data/DownloadJob.kt`). It's
  one the user asked for as far as Android is concerned, so it may carry on after they leave the
  app, with a notification. Downloading 25 songs or more is asked about first, and the Downloads
  page can cancel the ones waiting. If YouTube stops accepting a song's address part way, a fresh one is
  looked up. A dropped connection, or YouTube blocking, puts the song at the back of the
  queue for later, up to five times; one that can't be downloaded is listed on the Downloads page to try again. A file is only kept if
  all of it came. The index of downloads is a JSON file beside them, with a second
  file of how each song went since it was last written. If it's ever damaged, it's made again from
  the songs' files.

Raising the database's version needs a migration that keeps everyone's library; the layout of
each version is kept in `app/schemas`.

## Playing music

Playback runs in `player/PlaybackService.kt`, a media session service: it keeps playing with the
screen off or the app in the background, with controls in the notification, on the lock screen
and on headphones and watches. Android Auto connects to it too: it offers a tree of Liked songs,
Recently played, Downloads and playlists (automatic ones and yours) to browse, and playing one
queues the whole list. Asked by voice to play something, it plays the best match with radio after
it. Other apps can't read the library through it. The notification has a heart that likes the song playing, and follows
likes made in the app.
The home-screen widget (`player/PlayerWidget.kt`) shows what's playing and sends previous,
play/pause and next to it, starting it again if Android has closed it. Play on headphones or in a car carries on with the last queue even after Android
has closed Pluck (`player/ResumeReceiver.kt`). The screens talk to it through a connection (`player/PlayerConnection.kt`) and
follow it through `player/PlayerState.kt`, which also has the queue actions (play a list, play
next, add to queue, shuffle, repeat).

With shuffle on (`player/QueueOrder.kt`), the song playing comes first and every other song in the
queue plays once after it. Play next still plays next, and songs added to the queue play last.

A queued song carries only its id, title, artist and artwork (`player/QueueItems.kt`). The
address of its audio is looked up just before it plays, or a little before the song ahead of it
ends (`player/ResolvingAudioSource.kt`), because YouTube's addresses stop working after some
hours. The best file of the song's own sound is chosen (`extract/AudioChoice.kt`) and fetched in
small pieces, shaped the way NewPipe's own player shapes them for whole audio files: POST
requests numbered per file, with the part wanted in a Range header (`player/AudioSourceFactory.kt`,
`extract/StreamRequests.kt`).

A downloaded song plays from its file without asking YouTube. Otherwise the audio goes through
a 512 MB cache of recently heard songs (`songCache` in `PluckApplication.kt`, keyed by song and
format, not by YouTube's changing addresses), so replays start at once and use no data. The last
address found for each song is also kept (`data/AudioMemory.kt`), so a cached song can play with
no connection.

When YouTube answers "too many requests", the request is retried after a wait
(`player/YouTubeRetryPolicy.kt`, from Siphon). YouTube sometimes stops accepting an audio address
after about the first megabyte (a minute of music); when that happens the song is looked up
again at once and the rest is loaded from the fresh address, while what's already loaded keeps
playing (`player/FreshAddresses.kt`). A refused address isn't asked again. When it asks to confirm we're not a bot (it does
now and then after several songs), the song is asked for again after 3 and then 8 seconds, and a
song in the song cache plays from there. If a song fails to load or play, or stays loading for
15 seconds (not counting the waits above), its address is looked up again and it carries on from the same spot; if it fails
again it's skipped. Pressing play after an error, or moving to another song, really tries again:
a failed lookup is started afresh rather than the old failure being reported again. The error
shown is the real reason when the lookup failed, or the player's error number otherwise. If
three songs in a row fail, playback stops and says so instead of skipping through the queue.
When YouTube is blocking, a song plays from the song cache only if all of it is there. If the
connection goes (`player/Connection.kt`), the song waits for up to ten minutes, saying so, and
carries on when it's back, unless it's been paused or another app is playing by then. What goes
wrong is written to the playback log (`data/PlaybackLog.kt`, Settings → Playback log), which can
be copied to report a problem.

Each song's loudness, from YouTube's player answer (asked for only when levelling is on, after the
song is found, so it never holds a song up), evens out the volume: loud songs are turned
down and quiet ones up a little (`player/AudioEffects.kt`, which also runs the equalizer). The
sleep timer (`player/SleepTimer.kt`) pauses after some minutes or at the end of the song.

Lyrics come from LRCLIB (`extract/Lyrics.kt`), a free, open collection with timings, which are only
used if they're for a version as long as the song; the lyrics
view (`ui/player/LyricsView.kt`) follows the song's position. Queue songs can be dragged to a new
place (`ui/player/QueueList.kt`). Dragging Now playing down shrinks it towards the mini player's
artwork, and letting go there closes it; dragging the mini player up does the reverse, Now playing
following the finger. It can be caught on the way, and always ends up at one or the other
(`ui/ScreenPull.kt`).

Music videos are marked as such when YouTube says so, and Settings can hide them from search,
shelves and radio.

The queue is kept on the phone (`player/QueueMemory.kt`): its songs, shuffled order and repeat mode
in a file written when they change, and the song and position in it every ten seconds while
playing and whenever it pauses or skips. When the service starts, the queue is put back paused at
that spot, without loading anything until it's played. Emptying it (the mini player's Close)
forgets it.

The service also keeps the queue going:

- If YouTube refuses a song's address because it expired, the address is looked up again and
  the song carries on where it stopped.
- If YouTube won't play a song at all and there's another after it, that one plays instead.
- When the last song to play starts, YouTube Music's radio for it is added after it (what
  YouTube Music's own "up next" fills with). Songs already in the queue aren't added again.
  Radio isn't added while repeat is on. If it can't be fetched, it's asked for
  again while the song plays. Plain YouTube's suggested videos are never used, since
  they aren't all music.

## Talking to YouTube

Everything the app asks of YouTube goes through one list of questions, `extract/MusicSource.kt`:
search, suggestions, an album or playlist, an artist, radio, and a song's audio. The answer to
each is one of the app's own types (`extract/Models.kt`), never the extractor's.

`extract/NewPipeMusicSource.kt` answers those questions. Search, playlists found by search and
the audio go through the extractor, and `extract/Mapping.kt` turns its types into the app's.
Suggestions, artists, albums and radio go through `extract/YouTubeMusicApi.kt`, which sends
requests to YouTube Music's API, and `extract/MusicJson.kt`, which reads its answers. That
reader looks for each piece by name wherever it sits in the answer, so small rearrangements on
YouTube Music's side don't break it. The client doesn't hard-code which version of the web
player it is: it asks the extractor, which works that out from YouTube Music itself. Only files
in `extract/` use the extractor (CI checks this), so when an extractor release changes its API,
only they need fixing. `extract/HttpDownloader.kt` sends the extractor's requests, and `extract/YouTubeIds.kt`
and `extract/Images.kt` work out song ids from addresses and which size of artwork to load.

Recent answers (albums, artists, playlists, searches, suggestions, radio) are kept in memory for
10 to 30 minutes (`extract/CachingMusicSource.kt`, Siphon's CachingVideoSource for music), so
going back to something seen a moment ago shows it at once. A song's audio address is never kept
there, since it stops working after some hours.

The window behind the app (before its first screen draws, and Android's launch splash) is the
wallpaper's neutral colour, close to the app's own background, so opening Pluck doesn't flash
black (`res/values/themes.xml`, `res/values-night/themes.xml`).

When something goes wrong, the error says which kind (`SourceException` in `MusicSource.kt`):
no connection, YouTube blocking for a while, a song that can't be played, or a page the
extractor couldn't read.

## Keeping up with YouTube

| Part | What it does | File |
| --- | --- | --- |
| Test builds | Every push builds a "Pluck Dev" APK | `.github/workflows/build.yml` |
| Live tests | Checks the real YouTube Music still works | `app/src/test/java/app/music/pluck/extract/LiveYouTubeMusicTest.kt`, `.github/workflows/live-tests.yml`, `scripts/ci/live-tests.sh` |
| Extractor updates | Every three hours, adopts and releases a new extractor release once the live tests pass, or opens an issue (closed by itself once that version or a newer one is in use). Releases that change nothing for YouTube are skipped | `.github/workflows/extractor-update.yml`, `scripts/ci/extractor-changes.sh`, `.github/workflows/auto-release.yml` |
| Other libraries | Dependabot opens updates weekly; they merge once the build and emulator walk-through pass (updates of the GitHub Actions need the `MERGE_TOKEN` secret) | `.github/dependabot.yml`, `.github/workflows/dependabot-merge.yml` |
| Emulator walk-through | Every tab, Settings, a search and a song playing, losing the connection, being closed in the background and a download, on the shrunk APK, before any release | `scripts/ci/smoke-test.sh` |
| Nightly check | Tests the latest release; ships a hotfix from the extractor's development branch if one works, or opens an issue | `.github/workflows/youtube-check.yml`, `scripts/ci/extractor-at.sh`, `scripts/ci/warm-jitpack.sh` |
| Releases | Bumps the version, writes notes, builds, signs, checks it opens, publishes | `.github/workflows/release.yml` |
| Screenshots | By hand: opens the app on an emulator, saves each main screen and pushes the pictures to the `screenshots` branch for a look before they're used | `.github/workflows/screenshots.yml`, `scripts/ci/screenshots.sh` |
| Zapstore claim | Signs Zapstore's claim message with the release key, by hand from the Actions tab, so the Zapstore listing can be tied to this key | `.github/workflows/zapstore-claim.yml` |
| Zapstore publish | By hand after each release: builds Zapstore's zsp tool with one added file that signs the app's claim with the release key and a patch that keeps a relay that is down from blocking the signer, then publishes the newest release to Zapstore, signed through a bunker from the `SIGN_WITH` secret | `.github/workflows/zapstore-publish.yml`, `scripts/ci/zapstore/ci_proof_signer.go`, `scripts/ci/zapstore/zsp-signer.patch` |
| Signing | Gives the signing password only to the build commands, not to the actions around them | `scripts/ci/with-signing.sh` |
| Code descriptions | Fails the build if code lacks a plain-words description | `scripts/check-docs.py` |

## Other files

| File | What it's for |
| --- | --- |
| `PluckApplication.kt` | Makes the HTTP client, the YouTube Music source, the library, the song cache, downloads, the sound effects and the sleep timer once, for the whole app |
| `ui/settings/EqualizerScreen.kt` | The equalizer's presets and band sliders |
| `res/layout/widget_player.xml`, `res/xml/widget_player_info.xml` | The home-screen widget's layout and size |
| `res/xml/automotive_app_desc.xml` | Tells Android Auto Pluck is a music app |
| `MainActivity.kt` | The window everything is drawn in |
| `res/values/strings.xml` | Every piece of text the app shows |
| `res/drawable/ic_launcher_foreground.xml` | The launcher icon: a guitar pick with a note cut out |
| `version.txt` | The version code and name |
| `CHANGELOG.md` | What changed in each release |
| `zapstore.yaml` | The Zapstore listing: where releases come from, and the text the store shows |
| `fastlane/metadata/android/en-US/images/phoneScreenshots/` | The screenshots shown in the README and on Zapstore, picked from the Screenshots workflow's run |
