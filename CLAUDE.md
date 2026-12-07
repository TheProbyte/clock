# Chime: house rules

Chime is a personal clock and alarm app for one person on one Android phone (Pixel, Android 13+), sideloaded. It
lives in TheProbyte/clock. It is Bloom's (TheProbyte/kade-launcher), Vault's (TheProbyte/vault), Notes'
(TheProbyte/notes) and Crate's (TheProbyte/files) sibling: same look, same code habits. Read this before changing anything.

## Build

- GitHub Actions is the only compiler that ships. Every push runs `testReleaseUnitTest` and builds; pushes to
  the default branch are also signed and published as `build-N` (versionCode = run number, versionName `0.1.N`,
  the file `Chime-0.1.N.apk`).
- Gradle never sees the signing key. The `build` job makes an unsigned APK with no secrets; the `release` job
  signs it with `apksigner` (key from repo secrets `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`),
  deletes the key, and publishes with `gh`. Never commit a keystore, never add a fallback key, never add
  signing to Gradle.
- No third-party actions. GitHub's own actions are pinned to commit SHAs (keep the `# vX` comment).
- Every dependency is checked against `gradle/verification-metadata.xml`. After changing dependencies,
  regenerate it: `./gradlew --write-verification-metadata sha256 testReleaseUnitTest assembleRelease assembleDebug`.
  The wrapper is pinned by `distributionSha256Sum`.
- Fonts (Fraunces, Outfit, Space Mono, Righteous, Space Grotesk; all OFL) live in `app/src/main/assets/fonts/`.
- CI boots an emulator and screenshots every screen over made-up alarms, timers and a stopwatch on every push
  (job `screens`, artifact `screens`, plus `crashes.txt` and `frames.txt`); started by hand (workflow_dispatch) with
  `shots`, it photographs only those. The hooks live only in `app/src/debug` (`DebugHooks`: `Store.useDemo`, memory
  only; `DebugRing`: rings a made-up alarm or timer, `--es what ring_alarm|ring_timer|stop`, with the screen off first,
  so the shot is the ringing screen as it comes over the lock screen); release builds get the no-op in
  `app/src/release`. Add new screens to `.github/screens.sh`.
- Local check (if an Android SDK is around): `./gradlew testReleaseUnitTest assembleRelease`.

## Code

- Plain Kotlin, one module, package `com.theprobyte.clock`. No Jetpack Compose, no AndroidX, no XML layouts.
  No dependencies at all (JUnit and org.json for JVM tests only).
- Custom Views drawn on Canvas. Paints, RectFs and Paths are made once and reused. Redraw only while
  something is moving (`Spring` + `Motion.run`), or once a second while something counts. Use `Motion`'s springs
  and `Buzz` kinds (ChimeApp.kt: SOFT, TICK, LONG, CONFIRM, REJECT, RISE), never new constants.
- Comments say what the person sees. Text lives inline (no strings.xml beyond the app's name), in a short,
  warm, plain voice: sentence case, no exclamation marks, numbers as digits. No dialogs: use the undo pill.
- Every number that ticks or changes in place uses tabular figures (`fontFeatureSettings = "tnum"`).
- Commits: small, one change each, message says what changed for the person using it.

## Rules (these are not style; don't bend them)

- Never miss an alarm:
  - The next alarm is booked with `AlarmManager.setAlarmClock` (`Book.all`, `USE_EXACT_ALARM`), with the alarm
    clock icon's tap opening the alarms. Every change books again; so do a restart (`LOCKED_BOOT_COMPLETED` and
    `BOOT_COMPLETED`), a new time or time zone (`TIME_SET`, `TIMEZONE_CHANGED`), an update (`MY_PACKAGE_REPLACED`)
    and every start of the app.
  - Everything that rings is direct boot aware and everything it reads (alarms, timers, settings, the crash log)
    lives in device-protected storage (`Disk`), so alarms ring after a restart before the phone is unlocked.
  - Ringing is `RingService`: a foreground service (`systemExempted`, falling back to `mediaPlayback`), a wake
    lock, the sound on the alarm stream (`USAGE_ALARM`) rising gently from about -40 dB (`Sounds.riseVolume`),
    vibration as an alarm, and a notification whose full-screen intent brings `RingActivity` over the lock screen.
  - If the chosen sound can't play, the phone's default alarm sound plays; if that can't either, Chime's own
    chime (made in memory, it needs no file); if nothing can play, vibration alone. While it rings the alarm stream
    goes to its loudest (Settings › Ringing › Always loud, `prefs.loud`, on unless turned off; a Spotify song's media
    volume too), or with that off an alarm stream at 0 is raised to half; either way it's put back after.
  - After Settings' ring length (10 minutes) it stops by itself and leaves a "missed" notification.
  - A timer that has rung is done with: stopped (or rung out), it goes (`RingService.stopAll`, `Timers.reset`).
  - Settings › Ringing for sure (`Sure`) says what Android must allow (notifications, the full-screen ringing
    screen) and opens the page to allow it; home shows a card while either is missing.
- The ringing screen is the simplest screen: the time, huge; what's ringing; Snooze big and low; Stop as a
  slide (`SlideToStop`). Back doesn't stop it.
- Times: alarms are wall-clock times in the phone's zone, worked out afresh at each booking (`Next`): a time in
  a spring-forward gap rings when the clocks land (2:30 → 3:30), a time that happens twice rings the first time,
  skip passes over exactly one ring, a snooze rings first. Timers and the stopwatch run on `elapsedRealtime`
  (a changed clock can't move them) with a wall-clock copy for after a restart. All of it has JVM tests
  (`NextTest`, `ModelTest`, `WordsTest`, `CitiesTest`); a change to `Next`, `Timer` or `Stopwatch` needs a test.
- Internet is for updates (`Updater`: this repo's GitHub releases, as Notes does) and the weather (`Weather`: Open-Meteo,
  api.open-meteo.com only, no account; the person asked for it, December 2026). The only thing that goes with a weather
  request is a place to 2 decimals: the bundled city of the phone's time zone, or, once the person allows rough location
  (ACCESS_COARSE_LOCATION, asked for only from the weather room, never needed), the phone's last known rough location.
  Chime never sends anything else. Kite (the sibling browser), only while signed with Chime's own key, may read now's sky
  from Chime's provider (`PaneLink.kt`, path `weather`: the sky's kind, day or night, the temperature, when it was fetched),
  for its new tab page; Pane reads its timers there too.
  A Spotify song as a sound (`Spotify.kt`) is only its link, handed to the Spotify app when it rings (the one
  package in `<queries>`); if Spotify isn't playing within 10 seconds, the phone's alarm sound rings instead.
- `allowBackup="false"`. Crash logs (`CrashLog`) hold stack traces only.
- Thumb first: everything you press lives in a `Page`'s bottom dock or low on the screen; the top is for reading.
  Deleting is a tap, never a hold (the person asked, December 2026: holding felt slow), and the pill always
  brings it back. Where a tap did nothing but a hold showed details, a tap shows them too (`Hold.attach(v, tap = true)`).

## Where things are

| File | What it does |
|---|---|
| `MainActivity.kt` | The one activity for everything but ringing: a stack of `Screen`s on the house springs (`Way`: SLIDE, RISE, FADE), back gestures, the system pickers (`launchForData` for the ringtone picker), `note` (the pill), `takeIntent` → `Intents.take` |
| `ChimeApp.kt`, `Prefs.kt` | Start-up (channels, booking), `Buzz` kinds, `CrashLog`, `BuildInfo`; settings in device-protected storage (`Disk`): snooze, rise, always loud, ring length, week start, 12 or 24 hours, timer presets, the timers' sound, your Spotify songs (`songs`, `keepSong`), the kept weather (`weatherJson`, `weatherAt`), cities, your city (`homeCity`), look, the room home opens on |
| `Model.kt` | `Alarm` (time, days as bits Monday = bit 0, name, sound, snooze, gentle, vibrate, `skip`: the one ring skipped, `snoozedTo`), `Days` (in words, in the week's order; 3 or more in a row as a stretch, "Mon–Thu"), `Next` (when an alarm rings next; `between` for the band), `Timer`, `Stopwatch` (laps, `extremes`: fastest and slowest); all plain JVM, as JSON |
| `Store.kt` | Alarms, timers and the stopwatch in memory, written by one background writer in order (temp file, fsync, rename) to device-protected storage; every change books again and tells the screens (`listen`); `useDemo` for screenshots |
| `Book.kt` | `Book.all`: the soonest alarm to `setAlarmClock` (with the ids due then), the 2-hour notice, the soonest timer (`ELAPSED_REALTIME_WAKEUP`); tidies stale skips and snoozes; `afterRestart` |
| `RingService.kt` | `Ringing` (what's ringing now, `Rung`s), `RingService` (rings, snoozes, stops, times out as missed), the receivers: `RingReceiver`, `TimerReceiver`, `SoonReceiver`, `BootReceiver`, `ActionReceiver` (Dismiss early, +1 min, Stop, Lap, Pause) |
| `Sounds.kt` | Chime's own sounds (chime, dawn, marimba, beeps), made on the phone as PCM; `Ringer` (the sound, its fallbacks, the gentle rise; a Spotify song: the media volume up to half and rising, a play press at 4 s, the phone's sound at 10 s if still quiet, Spotify paused and the volume put back after) |
| `Spotify.kt` | `Spotify` (links read into `spotify:track:…`, tested in `SpotifyTest`; opening it in the Spotify app, play and pause as media keys; `ringing`: the ringing screen opens it too and comes back over it); `SoundPick` (the sound menu for alarms and Settings' timers' sound: the phone's, Chime's own, your named Spotify songs, another Spotify song (paste its link and name it, kept with your songs; Try in Spotify), the phone's sounds); Settings › Ringing › Your Spotify songs changes or forgets them |
| `Notify.kt` | Notifications: ringing (full-screen intent), the 2-hour notice with Dismiss early, missed, timers running, the stopwatch |
| `Alarms.kt` | What can be done to alarms (`Alarms`: turn, skip next, dismiss early, state in words) and timers (`Timers`: start, +1 min, reset, `doneWords`) |
| `Intents.kt` | Being the phone's clock app: `IntentsActivity` takes SET_ALARM, SET_TIMER, DISMISS_ALARM, SNOOZE_ALARM, DISMISS_TIMER (quietly with `EXTRA_SKIP_UI`); SHOW_ALARMS and SHOW_TIMERS open MainActivity; Chime's own `*_INSIDE` actions from its notifications; `com.theprobyte.clock.SHOW_WEATHER` (Pane's weather): the weather room, asked again as it opens (`HomeScreen.askAgain`: the page lifts and the sun rises as if pulled; not within 2 minutes of the last answer) |
| `Sure.kt` | Settings › Ringing for sure: the checks and how to allow each |
| `HomeScreen.kt` | Home, low like Notes' board: the room's title to read at the top; a `Room` (in order: alarms, weather, stopwatch, timers, world clock) fills the rest; swipe left or right between rooms, live: the next room is built beside the page as the finger asks for it (`makePeek`, in `PeekFrame` under the page) and the two move together with the sky blending (`Scene.blend`); a swipe caught while landing lands first (`landing`), so the next is from the room you see; the dock's pill follows the room on screen (`shown`), never leads it; let go past a third, or flicked, it carries on and the room's views move into the page as they are (`land`, nothing built again); the dock's pills and Back slide the same way (`slideTo`); nothing scrolls or rests lower unless it must (`SpringScroll.stretchy` off); the dock: Settings and the five rooms in one glass track (`GlyphPill`s in a `PillRow`). New things are made inside the room: an empty room's `EmptyMark` (`asks`: lit, with a +) or an `AddTile` (Bits.kt, dashed) beside what's there. A room can move on in place (`Room.update`) instead of being built again. Behind it all, `Scene` (Scene.kt): each room's own moving sky (alarms: the hour's light, clouds by day, stars by night; weather: the real weather outside, `Weather.sky`; stopwatch: rings from the face, `Room.focus`; timers: rising embers; world: the northern lights), fading into the next room's as you swipe, worked out from the time (nothing made per frame), moving only while home is on top (no shooting stars); embers stay behind: they fade out before they reach the timer dial; the stopwatch's rings and the embers ease faster and slower as things start and stop (phases, never a jump). Panels over it are Pane's frosted glass: `Frost` (Theme.kt) keeps each sky small, blurred and dimmed, and `Glass` draws it through itself, lined up with where it sits, under a dark veil, grain and a light top edge (plain glass where there's no sky). Arriving, only the first time each room is seen since Chime started (`seen`; after that it's simply there until Android closes Chime), `Room.opening` lets things draw themselves in (`reveal`: the band, the dials' ticks (a slow eased wave round, `Motion.Glide`, `Ticks.arrive`), the weather's line and bars; the dock rises the first time only). Holding things says more about them: a `MenuPop` with a `Facts` header (Bits.kt) over its rows. `AlarmsRoom`: "Next 24 hours", the `Band` (always 5 AM to 5 AM; the sun's path as one wave, from `Cities.here` and `Cities.sunTimes`: dashed, solid up to now, over a faint horizon by day and just under it by night, warm above and cool below; the sun at now, or the moon by night; sunrise and sunset where they cross; alarms as dots on the horizon with their times under them, tomorrow morning's before now, a skipped one hollow; timers as teal dots; tap or hold it for the day's light and what rings, New alarm, Skip the next; drawing in, the sun travels along the day easing in and out (`Motion.Glide`) and stays as now's marker, growing into the sun by day, dimming under the moon by night; nothing fades over it), "sleep for 7 h 20 min if you go now", the alarms as cards two across with New alarm's tile (the next one lit; each line always there and one line, so nothing jumps; `OnDot` turns one on or off and `update` changes the cards in place, words fading over; hold: when it rings and how, then skip the next one, turn off, change, Delete with undo) |
| `EditorScreen.kt`, `TimeDial.kt` | An alarm, new or changed, rising from the bottom over its own `Scene`: the sky of the hour being set (`hourIs`: dawn's rose, day, dusk, stars, the sun or moon where it'll be). `TimeDial` (outer ring hours in the day's colours with a sun or moon knob, inner minutes lit as they pass, the time in glass; turned with the thumb and flicked to spin, landing on a minute), the days in frosted glass (`DaysRow`: tap a day, or slide across them: every day passed turns as the first did; Once, Weekdays, Weekends, Every day under it, `show`), name, and four `OptionTile`s: sound (`SoundPick`), snooze (each tap the next length, hold for all), gentle rise, vibration; the dock: back (leaves it as it was, the pill offers Save), Delete (a tap, undo on the pill), Save |
| `TimersRoom.kt` | Timers. Near the thumb the big `TimerDial`, and under it 4 chips: 5, 10, 15 and 20 minutes (`LENGTHS`; a tap starts one on the dial). With nothing on it the dial sets a new timer (turn the ring, once round an hour, up to 12 h, flicked to spin, landing on a minute; a thumb going sideways across the ring, anywhere but the knob, is let go to home's swipe; tap the middle to start it on the dial; hold the middle for `TimerSheet`: a keypad low in a sheet, digits filling from the right, a name, Start). With a timer on it (`Timers.onDial`, memory only) the dial is that timer, as the stopwatch's face is: its ring draining with a dot at its end, ticks going out, the time big in even cells; tap to pause or go on (done: stop), hold for its details; the two modes fade into each other (`mode`) and a new timer's ring winds up (`wind`). Swipe it up (or start another) and it goes up as glass into its bar (`TimerGhost`, between `State`s: the disc spreading into the bar, the ring shrinking to the bar's, the time sliding right; swiped by hand it follows the finger, spread as far as the finger has gone (`Acts.drag`, `spread`), the dial bare under it, and let go it carries on from there (`fly`) or sinks back (`dragEnd`); the real bar shows under it as it lands; `lift`, `arriving`). The bars above the dial: a slim glass row each (`TimerFace`: a small ring draining round the time left with play or pause in it, brick in the last 10 seconds and once done; tap to pause or go on, a done one to stop; `EndTap` at its end, +1 while it runs turning into a cross (delete, undo) while it waits), kept by id in the order made and changed in place (`TimerRow.update`; one coming or going fades and the rest glide, `Motion.flip`); hold a bar: how long is left, when it ends, then rename, reset, Delete (a tap, with undo) |
| `StopwatchRoom.kt` | The stopwatch: `LapsView` at the top (the newest 4 in a panel of fixed height whose glass fades in with the first lap, a new one sliding in; tap for all in a sheet; fastest teal, slowest brick once there are 3), then `WatchFace` low near the thumb, the only thing tapped to start and pause (glass; 60 ticks lit round, a mustard tail behind the second's dot, the hour's minutes as a teal ring growing from nothing, hundredths smaller, every digit in an even cell (`Cells`, Bits.kt) so it never shifts; its light fades in and out with `live`, nothing pops; `windBack`: Reset is still: over a slow even `Glide` the dot, its tail, the lit ticks and the minutes' ring fade out where they are (never lighter first), the time drifts up as it fades and 0:00.00 rises into its place, the line under it with it, the laps fading with their panel; nothing runs back), and one small glass button beside it fading in: Lap while running, Reset while paused (undone with the pill); hold the face for the laps' fastest, slowest and average and Copy the times. It moves on in place (`update`), so nothing jumps, and draws its time into kept letters (nothing made per frame) |
| `Weather.kt`, `WeatherRoom.kt` | `Weather`: Open-Meteo's forecast (now, 48 hours, 6 days; `parse` is plain JVM, tested in `WeatherTest`), `place` (your city if picked and the phone's clock is on its time, else the phone's rough location named after the nearest bundled city, else `Cities.here`), `refresh` (kept for 30 minutes; host checked, no redirects; trouble in words), `demo` for screenshots. `WeatherRoom`: now (big, its sky drawn, feels like, high and low, wind; tap or hold for more, with Your city and Use where you are; it never counts up as the room comes in), the weather at your next alarm, `HoursView` (12 hours: skies, a temperature line, rain chances; tap an hour), `DaysView` (5 days, tap one for its own; low to high as bars on the week's scale, now as a dot); the place, alone, as the room's quiet word. Swipe the room up to ask again (`Room.pull`, HomeScreen's `lift`): the page follows with less and less give, and `PullSun` rises from behind the dock, its 12 rays lighting as you pull, glowing (a tick) past `PullSun.LINE`; let go there and the page glides (gentle) to rest a little up, the sun riding with it (always at the page's lift, never on its own track), its turning easing up to speed and its rays starting to breathe; the answer: turning and breathing ease off and it sinks with the page as it fades, and the room changes in place, the new crossfading over the old (`rebuildSoftly`, the old in the overlay), nothing built in again; asked again while an answer is on its way, it hears that answer (`Weather.waiting`); `WeatherArt` draws every sky (sun, moon, clouds, rain, snow, a bolt, fog) |
| `WorldRoom.kt`, `Cities.kt` | The world clock: your cities (Settings keeps their ids), each a card with a `SkyDot` (the sun as high as it is there, or a moon and stars), its time, hours ahead or behind, tomorrow or yesterday, and a `DayLine` (its day: daylight, night, now, sunrise and sunset), then Add a city; hold: its date, sunrise, sunset and daylight, then move up or down, take away (undo); `CityScreen` adds one, found by typing in the dock. `Cities.ALL` is bundled (name, state for the US and Canada, country, zone, where it is); `here` (the phone's zone's city, nothing asked for), `home` (your city: Settings › Days and hours › Your city or the weather's menu, `CityScreen(pick = true)`; used only while the phone's clock is on its time, `sameClock`), `sunTimes` |
| `RingActivity.kt` | The ringing screen and `SlideToStop` |
| `SettingsScreen.kt` | Settings as in Vault and Notes: the hub (the next alarm and Updates as cards, a glass tile per page, `SettingsIndex` search in the dock) and `SettingsPageScreen` per `SettingsPage` (Ringing, Days and hours, Ringing for sure, Look, Feel, Updates, Help) |
| `Words.kt` | Times in words ("in 7 h 20 min", "6:30 AM", "4:12", "12:48.3"), 12 or 24 hours as Settings or the phone says, `Help.GESTURES` (Settings › Help: add new gestures there) |
| `Updater.kt` | Notes' own updater, pointed at this repo |
| `Dial.kt` | Vault's dial (a timer's countdown: `Countdown`) |
| `Theme.kt`, `Ui.kt`, `Motion.kt`, `Spring.kt`, `Sheet.kt`, `Glyphs.kt`, `UndoPill.kt`, `Bits.kt`, `Smoothness.kt` | The house kit, from Notes: `Motion.gentle` (things coming in as a page opens: `Motion.enter`, the dock rising, the weather's sun), Bloom's palette (or the wallpaper's), fonts, `Glass`, `Lens`, `Page` (frosted dock, pull down to rest lower), `SpringScroll`, `Sheet`, `HoldPill`, `MenuPop` (with `Hold.attach`, and a `header` view on top), `Press` (a press shows only once a finger rests 90 ms, `down`/`up`, so a swipe passing over a card lights nothing), `RoundButton`, `PillRow`, the undo pill, `EmptyMark`, the smoothness meter. Chime's own glyphs: TIMER, STOPWATCH, VIBRATE, SUN, MOON, SKIP, SNOOZE, FLAG, MUSIC |

## Kotlin traps (each one broke Bloom at least once)

- In a class with `init {}`, properties declared below the block are still null/0 while it runs. Declare above.
- Two properties that refer to each other need explicit types ("recursive problem").
- `super.x()` inside a lambda: wrap it in a private method.
- An EditText reports its selection while it's still being built: listeners are set after.
- `ViewPropertyAnimator` keeps `startDelay`: always `setStartDelay(0)`. A replaced animation never runs `withEndAction`.
- Back needs `android:enableOnBackInvokedCallback="true"` (it's set).
