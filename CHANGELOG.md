# Changelog

What changed in each release, newest first. Each section becomes that release's notes.

## 0.2.0

A Home made from your own music, a queue that's still there after a restart, automatic playlists,
and a heart in the notification.

Home and Explore:
- Home is made from what you play, like, save and follow: more from your artists, artists and
  playlists like yours, and your genres. Until there's something to go on, it says so
- YouTube Music's own rows (trending playlists, new songs, mixes) moved to Explore
- Not interested: press and hold a suggestion to hide it, or everything by that artist, with Undo.
  Radio leaves it out too, and Settings lists what's hidden

Library:
- Automatic playlists: Most played this month, Most played ever, and Liked, not played lately.
  Each shows up once it has five songs. The monthly one starts from each song's last play

Player:
- The queue comes back after you close Pluck or restart the phone, at the same spot
- A heart in the notification likes the song playing
- An X on the mini player stops the music and closes it, with Undo
- Drag the mini player up to open Now playing, which can no longer get stuck part way

Everywhere:
- Press and hold Pluck's icon for Search, Keep listening and Liked songs

## 0.1.5

_Automatic release._

Updates YouTube support (NewPipe Extractor v0.27.2).

- Update NewPipe Extractor to v0.27.2
- Explain publishing to Zapstore in the README
- Add a Zapstore publish workflow
- Add screenshots, and bring the README up to date
- Fill the screenshots with real content
- Add a Screenshots workflow
- Set up the Zapstore listing and a claim workflow

## 0.1.4

Fixes songs failing to play at all.

- Parts of songs are asked for the way NewPipe's player does. YouTube had started sending the
  whole file when Pluck asked for a part, which made every song fail with an error.
- The song cache is cleared once, in case it kept broken pieces. Recently played songs load
  again the first time; downloads are kept.

## 0.1.3

Fixes songs stopping about a minute in.

- When YouTube stops accepting a song's address part way through (usually about a minute in),
  Pluck looks the song up again at once and carries on from a fresh address while what's
  loaded keeps playing, instead of asking again with the refused one until the music ran out.

## 0.1.2

Fixes the player skipping through songs when they won't play.

- If three songs in a row fail, playback stops and says why, instead of skipping on. Pressing
  play tries again.
- When YouTube is blocking for a while, a song plays from the song cache only if all of it is
  there, so expired addresses aren't tried.
- Audio requests are numbered for each song, as YouTube's own players do.
- New in Settings: Playback log, a record of what went wrong when songs stopped or skipped, to
  copy and share.

## 0.1.1

Fixes songs stopping after a few have played.

- When YouTube asks to confirm you're not a bot, Pluck waits and asks again, and plays a recently
  heard song from the song cache if it's still refused.
- A song that fails is looked up again once, then skipped, so the music keeps going.
- Pressing play or skipping after an error now really tries again.
- The message under the song says why it couldn't play.
- Fewer requests to YouTube per song: loudness is only asked for when Even out volume is on.

## 0.1.0

The first release of Pluck: YouTube Music, audio only.

- **Home, Explore and Library** tabs, with YouTube Music's own Home and Explore so it's never
  empty, and your listening on top once you've played something.
- **Search** with suggestions, and results for songs, albums, artists and playlists.
- **Album, playlist and artist pages,** with Play, Shuffle and Download all.
- **Playback** in the background, with the notification, lock screen, headphones, a mini player,
  Now playing with the queue (drag to reorder), synced lyrics, a sleep timer, and radio that
  keeps the music going.
- **Your library** on the phone: liked songs, your own playlists, recently played, saved albums
  and followed artists. Import a YouTube playlist by its link; export and import the whole
  library from Settings.
- **Downloads** for offline listening, and a cache of recent songs so replays use no data.
- **Even out volume** and an **equalizer**.
- **Home-screen widget** and **Android Auto**.
- Option to hide music videos.
