# Changelog

All notable changes to OBS Director (plugin and Android app). The project follows
[Semantic Versioning](https://semver.org) and the format of [Keep a Changelog](https://keepachangelog.com).

## [Unreleased]

## [0.50.0] - 2027-01-02

### Added
- Phone: **layers in Clip Studio**. The timeline has a lane for each layer: text at the top, video and photos in the middle, audio
  below. A video's sound has its own lane and is linked to it, and so are its captions: they move and are cut together until you
  unlink them. Each sound has its own level, fades, mute and “only this”, and any layer can be hidden.
- Phone: **Add video** in Clip Studio puts more videos after yours, and **Move** changes their order.
- Phone: **captions in other languages**. Each language is a separate download, and translating is done on the phone. Add one on the
  **Captions** page and correct it there. In Clip Studio it is a layer of its own, with its own look, colours, place and size. The
  Queue page shows the downloads and the translating too.
- Phone: **Settings › Licences** shows the notices of what the app carries.

### Changed
- Phone: a translation that fails says why and what to do. An export with a missing or unreadable file says which, by name, and
  doesn't start.
- Phone: when several sounds play at once in Clip Studio, they are turned down together where they would distort.

## [0.49.0] - 2027-01-01

### Added
- Phone: a **Queue** page with everything going on in the background: videos being extracted or sent to the phone, OBS sound
  syncing, captions and waveforms. It shows what is working now with its progress, what waits and why, what needs you with
  **Try again** or **Dismiss**, and what was skipped. Several things waiting for the same reason are one line. A passing failure
  is tried once more by itself.
- Phone: **change the order the PC makes its videos in**. On the Queue page drag a waiting video, or use **Move up**,
  **Move down** or **Make this next**, with Undo. The PC app’s own list is the same one, so they always agree. Only the
  controller can change it, and the video being made now is finished first.
- Phone: a **Playing** button beside the tags on Recordings, when you have scrolled away from what is playing. It takes you back
  to it, and the row flashes.

### Fixed
- Releases come out by themselves after a merge again.

## [0.48.0] - 2026-12-30

### Changed
- Phone: captions are **generated**, not “written”: the button is **Generate**, and it starts at once, also while a clip plays, a
  video is on its way or power saving is on. It keeps going when you leave the app or the screen is off, with its progress and
  **Cancel** in the notification.

### Fixed
- Phone: captions no longer just say they are waiting. The clip’s page says why, such as “Waiting until you stop monitoring”,
  with **Generate now** where you can go ahead anyway.

## [0.47.0] - 2026-12-29

### Added
- Phone: **automatic captions**. The phone listens to each new clip and writes its captions in British English, on the phone
  itself: no sound is sent anywhere. It takes one 490 MB download, over Wi-Fi unless you say otherwise; other languages are an
  extra download in Settings. Captions are written when you aren’t monitoring. An older clip gets them with **Write**.
- Phone: a **Captions** page to correct them, with the sound and, when it is on the phone, the video. Words it wasn’t sure of are
  amber. Change the words, move a line’s start or end, split, join, add or delete lines, with Undo. Thin lines on the waveform
  show where each caption begins and ends.
- Phone: Clip Studio has a **Captions** tab: ten looks shown on your own video, your own colours for the text, background,
  spoken word and edge, and their place and size. They follow the clip’s cuts and go into the exported video.
- Phone and browser: **Tighten** on a clip’s page cuts out the quiet at its start and end and the long pauses, after you have
  listened, with Undo. Tightened before the video is on the phone, it is one download: the PC is asked for the new cut.
- Phone and browser: sharing a clip or a video can send the clip’s note with it. You can change it for that share only, and it is
  copied as well, for apps that leave it out.

### Changed
- Phone and browser: a clip’s page is calmer. The picture is uncovered, tags sit beside the time, files are one line that opens,
  **Delete clip** is under ⋮, and the bar with Edit note, Edit audio, Clip Studio and Share stands apart from the tabs.
- Phone and browser: the tabs at the bottom are shorter. **Send to Clip Studio** is now **Clip Studio**.

### Fixed
- Phone and browser: a clip changed while its video was on its way no longer gets the video of the old start and end.

## [0.46.0] - 2026-12-28

### Changed
- Phone and browser: a session with several OBS recordings has one clip list line, not one for each. **Send** sends every list
  that needs it, and **Clip list** shows the recordings, each with its own list.
- Browser: a video made before its clip was edited says **Doesn’t match the sound**, with **Update** and **Download as it is**.

### Fixed
- Phone: **Update** on a clip whose sound was edited no longer opens Clip Studio. The PC extracts the video again with the new
  start and end, it comes to the phone by itself, and it takes the old one’s place, which stays until then. A video with words
  or photos from Clip Studio on it is asked about first, and that work is kept in Clip Studio.
- Phone and browser: **Track subject** looks closely for the person you tap every time. Often it didn’t, and could lose them.
- Phone and browser: a clip changed since the clip list was last sent is extracted with its new start and end, not the old ones.
- Browser: a tap is no longer lost when the page refreshes itself while your finger is still on the button.

## [0.45.1] - 2026-12-28

### Fixed
- Phone and browser: the spectrum is accurate. A note is one narrow peak at its own frequency and true level, in place of a
  wide block with a flat top, at every step of Averaging. Low notes are read over a longer stretch, high ones over a shorter.

## [0.45.0] - 2026-12-28

### Added
- Browser: Clip Studio's Canvas has **3:4**, upright, for feed posts.
- Browser: a session’s card, **Clip info** and the player say whose sound it is, with **Sync**, **Cancel** or
  **Try again**; a thin line under the waveform shows OBS’s parts, with an **OBS sound** legend.
- Browser: **Delete this session** says what goes and what stays on the PC, with Undo.
- Browser: once an OBS recording’s sound is saved here, it goes into the session itself, as one
  continuous sound; the browser’s own stays where OBS wasn’t recording.
- Browser: sound lost in a Wi-Fi drop is filled in from the OBS recording.
- Browser: Settings has a Spectrum page with an Averaging slider, a Speed slider and a live example.
- Browser: Save as copy asks for the copy’s name, and that name shows wherever the clip’s does.
- Browser: deleting clips that have Clip Studio projects names them first and asks: Delete or Keep.
- Browser: every session and clip gets its waveform soon after the page opens, or says why there is none.

### Changed
- Phone and browser: in the spectrum’s full screen, the controls and the clip’s name are two thirds as tall.
- Phone: waveforms are made for every clip and session soon after the app starts, newest first.
- Phone: where there is no waveform, words say why: being made, no sound on this phone, or unreadable.
- Browser: Track subject now follows a person as the phone does: it knows them by their looks, through misses, camera cuts and pans.
- Browser: Canvas starts with **Fill/Fit** and **Track subject**, then a line, then the shapes; the row scrolls.
- Browser: Track subject looks up to twice as often, and looks through videos again that were looked through before.
- Browser: every session has its own card on **Recordings**, with everything a recording had and **Play** for
  the whole session; a recording a session holds has no card of its own.
- Browser: **Save sound to this browser** on Recordings is now **Sync**.
- PC app: **Settings** lists its pages under Videos, OBS and phones, This PC, and Keeping and help,
  with OBS and Updates on their own pages and **Look and text** in place of Appearance.
- PC app: **Text size** and **Extra time before and after** are sliders, with the value in words.
- Browser: Settings is grouped under four headings like the phone’s, and amounts are sliders.
- Browser: Clip that can save the last 10 seconds to 2 minutes.
- Browser: the player shows the spectrum only; the RTA and Waveform switch is gone.
- OBS plugin: every word in its windows, boxes and dock is OBS’s own text size (times and days a little
  smaller), and follows it; keys are about the height of OBS’s own.
- OBS plugin: **Tools** has one line, **OBS Director**; **Open OBS Director app** is the button in its window.

### Fixed
- Phone and browser: the spectrum’s dB numbers are true: levels per 1/3 octave, a full-level tone reads
  0 dB, and Averaging changes only the detail.
- Phone: sessions that OBS recorded get their own waveform.
- Browser: playing hours of a session no longer needs gigabytes of memory, and starts at once.
- Browser: a session whose sound is all OBS’s keeps its card and Play; a copy the browser cleared can be
  synced again.
- Phone: Track subject aimed too far to the right when the person was close to the camera. Videos are looked through again once.
- Browser: at large text, the lines of a question’s title no longer run into each other.
- Phone and browser: deleting a session of one minute says “1 minute”.
- Browser: **Delete all recordings and clips** says that recordings and their sound go too.
- OBS plugin: no window or box is taller or wider than the screen leaves free; the window opens as tall
  as it needs and the rest scrolls.

## [0.44.0] - 2026-12-28

### Added
- Phone: a thin line under a session’s waveform shows which parts are OBS’s sound, with an **OBS sound** legend.
- Phone: **Settings › Spectrum**: an **Averaging** slider (1/3 octave to Off) and a live example picture.
- Phone: **Save as copy** asks for the copy’s name, and that name shows wherever the clip’s does.
- Phone: a switch for **Ask for a note after each clip**.
- Phone: when an OBS recording is synced, its sound goes into the session itself: one continuous
  sound, with the phone's own where OBS wasn't recording. Sessions already on the phone get it too.
- Phone: minutes lost in a Wi-Fi drop are filled in from the OBS recording.
- Phone: Clip Studio's Canvas has **3:4**, upright, for feed posts.

### Changed
- Phone: every session keeps its own card on **Recordings**, with its sync line and everything a recording had.
- Phone: **Clip info** says whose sound a clip has, with **Sync**, in place of the repair row.
- Phone: **Settings** is in ten pages under four headings, with sliders for amounts.
- Phone: the **RTA | Waveform** switch is gone from the player; it shows the live spectrum.
- Phone: OBS’s sound in the session replaces repairing single clips, so **Use the OBS copy for** is gone. Clips repaired before keep their sound.
- Phone: the downloaded OBS copy goes once its sound is in every session it belongs to.
- Phone: Canvas starts with **Fill/Fit** and **Track subject**, then a line, then the shapes; the row scrolls.
- Phone: Track subject looks twice as often, so looking through a video takes more work than before.

### Fixed
- Phone: sessions that vanished behind their synced recording are listed again.
- Phone: deleting a clip with Clip Studio projects now says they go with it, and asks first.
- Phone: **Clip that** of more than a minute is no longer called “last 1 min”.
- Phone: deleting a clip from Monitor no longer says it can be undone.
- Phone: the browser address no longer breaks into letters on narrow screens with large text.
- Phone: times in an OBS recording now count how the copy lines up, so sound and video match.
- Phone: Track subject knows the person by the colours they wear, after a miss, a loss or a cut.
- Phone: it jumps to someone else far less often, though people dressed alike can still be mixed up.
- Phone: a tap chooses the person for every shot from that part on, not only the shot tapped in.
- Phone: Track subject sees a cross-fade from one picture to another as a cut.
- Phone: on someone close up, the crop goes to their face, not the middle of their arms.

## [0.43.0] - 2026-12-28

### Added
- Phone: a **Videos** page lists every video on the phone, newest saved first, and the PC's finished ones to Download. Open it from the **Videos** key on Recordings or Settings › Files.
- Phone: **RTA | Waveform** on the player's picture, full screen too: the waveform glides under a fixed
  playhead; drag to move, pinch from 5 seconds to the whole clip.
- Browser: a **Videos** page, opened from the top of Recordings: every finished video on the PC, under the day it was made.
- Browser: an **RTA | Waveform** switch in the player and full screen. Drag the waveform to move, pinch or wheel to zoom.
- OBS plugin: the list of videos now says when each one was made.
- PC app: **a message from a phone or browser pops up** with **Got it** and **Reply**, unless it was seen in the OBS dock. Settings › Messages from phones.
- OBS plugin: tells the PC app of messages to the desk; while the app is closed, OBS’s tray icon shows them.
- PC app: **Videos › By date made | By recording** chooses how videos are grouped.

### Changed
- Phone: waveforms are made ahead and kept, so they are there when a page opens. They are also made while you listen or browse.
- Phone: where a recording’s sound isn’t on the phone, its waveform shows a thin dim line, not silence.
- Phone: on **Recordings**, each recording now has its own ring round it and its clips, in the day's
  colour, with a gap between. The full date stands above them, once.
- Phone: **one floating Start clip button** on Monitor: tap to start or end; **hold 1 second** for Clip
  that. Its messages show beside it. Holding Stage mode's Start clip does the same.
- Browser: one floating **Start clip** button. Hold it for 1 second to save the last 30 s (Clip that).
- Browser: in Recordings, each recording and its clips has a ring of its own, under the date.
- PC app: Videos are listed by the day they were made: Today, Yesterday, then full dates.
- PC app: on Sessions each recording has its own ring round it and its clips; no ring round the day.

### Fixed
- Phone: videos that vanished after the recordings list was rebuilt are back with their clips, or are listed in **Videos**.
- Phone: a video whose working file was lost is copied back from OBS Director › Videos.
- Phone: playing no longer waits while waveforms are being worked out.
- Phone: recordings’ waveforms are no longer flat where their sound is on the phone.
- Phone: sessions from a rebuilt list are part of their recording again, where the times agree.
- Phone: the full player no longer redraws its whole page on every frame while it is open.
- Browser: waveforms are kept beside the saved sound, so they are there at once after a reload, with no tap.
- Browser: a tap on play no longer waits behind the reading of waveforms.
- Browser: a recording’s waveform also draws its saved AAC file; what isn’t known is a thin dim line.
- Browser: sound saved while OBS recorded stays with its recording after the page is closed or reloaded.
- PC app: a recording’s waveform is made once and kept, so the clip editor draws it at once.
- OBS plugin: the lock a crashed PC app leaves behind no longer counts as the app running.
- PC app: a finished video that moved into the videos folder, or to another drive letter, is still shown; ones that are gone are counted.

## [0.42.0] - 2026-12-27

### Added
- Phone: **a restore file, saved by itself** in OBS Director › Backup after changes: your recordings, clips, notes, times and Clip Studio projects, not the sound, with smaller copies of the projects’ photos. Earlier versions are kept beside it, and a file with clips the app lacks is never written over.
- Phone: **Restore my clips** in Settings lists the files found; tap one to get back what is missing. An empty or unreadable Recordings page offers it too.
- Phone: a restored clip with no sound on the phone offers to **get its sound from the PC**.

### Changed
- Phone: Troubleshooting has one log button, **Save the log**; its message has **Send**.
- Browser: Troubleshooting has one log button, **Save the log**; its message has **Send** where the browser can share.

### Fixed
- Phone: **Clip info** no longer shows only its bottom bar, stretched over the whole page.
- Phone: the log is offered for sending when it can't be saved.
- Browser: on an installed iPhone or iPad page, the log that can't be shared is shown with **Copy**.
- Phone: Track subject no longer sometimes refuses to export a part it has already looked through.
- Phone: recordings got back from a lost list have their right dates and order, their clips are with their session again and play, and lost waveforms are drawn again while the phone is idle.

## [0.41.0] - 2026-12-27

### Added
- Phone: **Track subject** on a video's Canvas tab keeps a person in frame when a new shape cuts the picture; tap someone else to follow them instead. It all happens on the phone.
- Phone: **Clip Studio opens on the clip's list of projects,** on its video or its sound, the one worked on last first. Tap one to carry on, or **New project** to start another. Projects can be renamed and deleted (with Undo).
- Phone: **Clip info** shows how big the clip's sound is, and its video if it has one, and where each file is: its folder and name on the phone, the app's own storage, or the PC. Hold the text to copy it. For a clip saved to the phone before this version, the folder shows once it is saved again.
- PC app: a clip with a finished video shows **the video's size and where the file is**, and each tile on Videos shows its folder.
- Browser: **the clip page says how big the clip is and where it is:** the size of its sound when shared, and for a video its size, its folder and its file name (the folder only on the controlling device).
- Browser: **the player shows the sound's spectrum** where the large waveform picture was, from 10 Hz to 30 kHz with 90 dB of level. It follows the clip playing, not the live mix.
- Browser: **Spectrum smoothing** in Settings, Listening, from Very slow to Very fast.
- Browser: **the player's spectrum opens in full screen,** with the keys and the waveform over its lower part, see-through, and a key that slides them away to the side and back.
- Phone: a **Center playhead** key in Edit audio puts the playhead in the middle of the sound, at the same zoom.
- Phone: while a clip or a recording's sound plays, **the full player shows a live spectrum of the sound** in a wide box, from 10 Hz to 30 kHz over a 90 dB range, in place of the artwork.
- Phone: **Settings, Listening, Spectrum smoothing** sets how fast the spectrum falls back, from Very slow to Very fast (Medium to start with).
- Phone: **the player's spectrum can fill the screen:** Full screen at its top left turns it to landscape, with the player's keys and waveform in a see-through panel at the bottom that can be put away to the side.
- Browser and PC app: **Center playhead**, a new key beside Whole clip in the audio or clip editor. It keeps the zoom and puts the playhead in the middle, also near the start or the end of the recording.
- Browser: **Track subject** on a video's Canvas tab keeps a person in frame when a new shape cuts the picture; tap someone else to follow them instead. It all happens in the browser.

### Changed
- Phone: a Clip Studio project comes back with the tab, playhead and timeline zoom you left, and the project's name is at the top.
- Browser: **Clip Studio now lists a clip's projects,** on its sound or its video, with the one you worked on last first. Press **New project** to start another; rename or delete one from its ⋮ (with Undo). Projects you made before are in the list with their work, and each comes back with its playhead, tab and timeline zoom.
- Browser: in Clip Studio, the **Fill** key is lit while the picture fills the frame, like the other chosen keys.
- Phone: **Edit audio opens with the playhead where you were listening or watching,** not at the clip's start.
- Browser: **Edit audio opens with the playhead where you were listening,** also when you were watching the clip's video, and at the clip's start once it has played to the end.
- Phone: on **Recordings**, each date is now written in full above its ring ("Sunday, 27 December 2026"), with "Today · 2 recordings · 1 clip" under it, and the ring goes round that date's recordings only. The month heading and the date tile are gone.
- PC app: **each date on Sessions now has its date in full above its ring**, with "Today" or "Yesterday" and how many recordings and clips under it. The ring goes round that date's recordings only, and the month headings are gone.
- Browser: **each date in Recordings is headed by the date in full** above its ring, which now goes round that date's recordings only. The month headings and the date tile are gone.
- Phone: in Edit audio, **the playhead comes into view as soon as you press Play** (or hear an end or a cut-out), and stays in sight while the sound plays, also after you scroll away. While nothing plays, the view stays where you put it.
- Browser and PC app: **pressing Play in the editor brings the playhead into view at once,** if it had been scrolled out of sight.
- Browser and PC app: **while the editor plays, the playhead stays in sight.** Scroll away to look, and the view goes back to it once you let go.

### Fixed
- Phone: the recordings list can no longer come up empty after the phone restarts, and nothing is cleared away while it can't be read; earlier copies of it are kept.
- Phone: **lost recordings and clips are put back** from those copies, the sound still on the phone and, once connected, the PC's lists. Clips found from sound alone have no note, and their place in the recording may be approximate.
- Phone: **work no longer goes missing from Clip Studio** once the clip's video has arrived, or after you chose a booth clip: every project you had is in the list.
- Phone: words, photos, music and cuts on a video stay when the video is fetched again, also in another size.
- Phone: if Clip Studio can't save your work it now says so, and tries again.
- Phone: words still being typed in Clip Studio's word box are kept when you leave: the box opens with them again.
- Phone: photos and songs still coming into a Clip Studio project now arrive when you leave meanwhile, and a video being saved is finished.
- Phone: Clip Studio projects of clips you still have are no longer cleared away when a recording changes.
- Browser: work done on a clip's sound in Clip Studio no longer seems to vanish once the clip's video is there.
- Browser: Clip Studio keeps a change made just before the page is reloaded, or a drag still under way when you switch to another app.
- Browser: if Clip Studio can't save your work, it now says so, and the browser asks before you close or reload the page while it still isn't saved.
- Browser: words still being typed in Clip Studio are kept, and so are photos or a song still loading when you close it.
- Browser: Clip Studio in a second tab, a rename, or something added during an export can no longer overwrite your work or mark it as exported.
- Browser: a song that can't be played in this browser stays in its Clip Studio project.
- Browser: Edit audio's waveform no longer stays partly blank.
- PC app: **every extracted video shows its picture** on Videos and Sessions, and so does the clip being extracted. The pictures were made, but the installed app couldn't open them.
- PC app: the clip editor no longer moves under a held mouse or a turning wheel while it plays.
- PC app: while the clip editor is stopped or paused, Undo, Redo and letting go of a handle no longer jump the view to the playhead.

## [0.40.0] - 2026-12-27

### Changed
- Phone: **the app no longer closes itself when you switch to another app** or open recent apps. It stays open and connected, on the page you left, like any other app. A clip's video waits paused, where it was. Swiping the app away still closes it, unless it is listening, clipping, playing or saving.

### Fixed
- **A recording with a long pause counts to when OBS stopped it,** in the phone app and the browser as in the PC app. A recording that starts within 10 minutes of that, past midnight too, stays in the same session in all three.

## [0.39.0] - 2026-12-26

### Added
- Phone: a **Set up this phone** screen asks once for everything the app needs, with **Allow all**, and **Settings, Permissions** shows the same list any time. Android no longer asks for notifications by itself when the app starts.

### Changed
- Phone: **everything you save goes in one OBS Director folder** at the top of the phone's storage, in Videos, Clips, Sessions, Clip lists, Clip Studio and Logs. Files already saved in Movies, Music and Download are moved there. Until you allow access to the phone's storage they go to Download › OBS Director. A session's own sound can now be saved to the phone from its share sheet.

## [0.38.0] - 2026-12-26

### Added
- **Save as copy in Edit audio** (phone and browser): saves the part you chose as a new clip and leaves the original as it was, so you can make several short clips from one long one.
- **Pull down on Recordings to refresh** (phone and browser; in the browser also Refresh in the ⋮ menu). The PC is asked again for its recordings, videos and booth lists. If it isn't connected, the app says so and shows what is on this device; the phone first tries the PC you used last.

### Changed
- Phone: **Play on a recording starts at once,** also before the PC's copy of its sound is on the phone: the phone plays what it heard itself (when that is at least half of the recording). Saving the PC's copy is still in the recording's ⋮.
- Browser: Play on a clip starts sooner.
- Phone: the app opens faster with many long sessions, and waveforms are drawn as soon as they show.
- **Recording headers no longer say "Morning", "Afternoon", "Evening" or "Night".** In the phone app and the browser they show the time, the length and the number of clips. In the PC app they show the time and the number of clips; where the file name says more than the date and time, those words are the heading.
- **A service that passes midnight stays one session** when OBS starts a new file within 10 minutes of the last one ending, in the phone app, the browser and the PC app.
- **One ring goes round a whole day's session** in Recordings, with all its OBS recordings joined inside it, instead of a ring round each open recording. The date's heading counts "recordings". In the phone app, the browser and the PC app; in the PC app an open recording keeps its tinted head.

### Fixed
- **A clip that runs from one OBS recording into the next is listed once,** in the one that holds most of it, not in both.
- Phone and browser: the first moments of a new OBS recording are no longer saved under the name of the recording before. Sessions already saved that way are put right.
- Phone: a waveform that isn't known is a flat line, no longer made-up bars.
- Browser: Share on a clip's video, from its page or from the player, opens the box that asks the size. It did nothing.

## [0.37.0] - 2026-12-26

### Changed
- Edit audio (phone and browser) and the PC app's video editor: each end of a clip is a thin line with a small bar to hold, in place of the thick handle.
- Edit audio: with a finger, press and hold a bar until it lifts, then drag it. A quick drag moves the playhead instead, so an end no longer moves by accident.
- **Extract video starts at once,** also while OBS records. The "now or after the service" choice is gone. A video only waits while OBS is streaming, and says so. In the PC app, a session's key is "Extract all".

### Fixed
- **A playing clip or video pauses when another app starts playing,** on the phone and in the browser, like other players. On the phone also when a call comes in or headphones are pulled out.
- Phone: a paused clip's page no longer says "Playing…", and Play carries on where it stopped.
- Browser: headphone keys and the lock screen control what is playing.
- PC app: a clip from a plain MP4 that is still being recorded says why it waits.
- PC app: a clip extracted while OBS records no longer loses its last moment when OBS hasn't written it yet.
- Browser: messages are no longer hidden behind a clip's page or the player.

## [0.36.0] - 2026-12-26

### Changed
- **Clip Studio is simpler, on the phone and in the browser:** five tabs instead of seven, one Export button, and slimmer empty rows. The thumbnail is chosen when you export. On the phone, Export asks whether to replace the video on the phone or make a separate file.
- **The PC app uses the same names as the phone:** Services is now Sessions, Waiting list is Video queue, Made videos is Videos, and Making now is Extracting.
- **The clip bar and Stage mode say when a clip would be sound only,** on the phone and in the browser, because OBS isn't recording or the recording is paused.
- **A clip of which nothing was recorded says "This clip has no video"** and no longer offers Extract again, unless you change its start or end. On the phone and in the browser, that button is no longer red on other failures.
- Browser: with large text on a small phone, the clip keys share the width and take less height.

### Fixed
- Browser: exporting a video that was split, or had a part cut out, no longer stops early.
- Browser: you can no longer make an empty clip, with no sound and no video. It says why and offers Listen.
- Browser: "To this device" no longer turns green before anything is downloaded.
- Browser: the PC's name is no longer cut off at the top of Monitor.
- Browser: screen readers and voice control hear the words shown on buttons.
- Browser: Clip Studio no longer disappears when you press Escape several times, and an export that can't finish now says so instead of waiting for ever.
- Browser: Clip Studio's zoom keys no longer cover the timeline, and Ctrl+Z works straight after adding words.
- Phone: replacing a video always keeps the full size and includes your latest music, sound and picture changes.
- Phone: words and photos you only exported as a separate file are still there when you open the clip again.
- Phone: messages in Clip Studio, such as a failed save, can now be seen.
- PC app: screen readers now say which rows can be pressed, what they hold and how their video stands.
- PC app: it no longer tells you to press a button "on the PC".

## [0.35.0] - 2026-12-25

### Added
- **The browser version catches up with the phone app:** the Video queue on Recordings, Download when ready, one Clip list for each recording with marker files for DaVinci Resolve, Premiere Pro and Final Cut Pro, and five text sizes in Settings.
- **"Video didn't work", on the phone, in the browser and on the PC:** when a clip's video fails on the PC, you are told once, with the exact reason and where in the recording, and taken to the clip. It reaches whoever asked for the video, and the controller.
- **A video that lacks part of its clip says so,** with how much is missing and why. Before you ask for a video, the app tells you if part of the clip was never recorded.
- **Text size in the PC app:** five steps in Settings, from Smallest to Largest, applied at once.
- **The PC app shows a service's clip list files:** it says when they were saved, and the ⋮ menu goes straight to the one for DaVinci Resolve, Premiere Pro or Final Cut Pro.

### Changed
- **Services in the PC app** groups each date in its own coloured box, with every service as a card inside, and describes videos in the same words as the phone, such as "Extracting 45%", "In the queue · 3rd" and "Video ready". "Try again" is now "Extract again".
- **The PC app's editor** has three large keys, Start here, Cut out and End here. Cut out takes a part out with one press, and you drag its ends to fit. The clip's length stands large, Whole recording and Whole clip switch the view, the sound is drawn with finer bars, and "Bring back" is now "Put back".
- **Recordings in the browser** has a coloured box for each date, with each session as a card inside it. A clip's start is shown as its place in the recording.
- **Extract in the browser** asks only when to start; Download asks which size, with real sizes.
- **Edit audio in the browser** is redesigned like the phone's: Start here, End here and Cut out at the playhead, drag the ends, fine-tune by a second or a tenth, hear the join, and undo. The sound is drawn with finer bars.
- **"My clips to the booth" in the browser** offers "Only when I send the list" or "Automatically".

### Fixed
- **Clips at the end of a recording no longer fail.** The extra seconds added around a clip ran past the recording's end, and the PC then called the recording damaged, or the video the wrong length.
- **A gap or a damaged stretch in a recording no longer loses the whole video.** What was recorded is made, and it says what is missing and where.
- When a video can't be extracted, the PC now says exactly why, where in the recording, and what you can do.
- **Sound no longer runs ahead of the picture** when a recording has short drop-outs in its sound.
- A clip that OBS is still recording waits and is extracted by itself, while other videos carry on.
- Phone and browser: if the booth list can't be got, the clip list files are left alone, so other people's accepted clips aren't lost.
- Phone and browser: removing the last clip on the booth also empties the files beside the recording, when lists are sent automatically.
- Phone and browser: a change made while the clip list is being sent is sent too, and an older list can't overwrite a newer one.
- PC app: a clip already in the queue no longer offers to extract it again. A clip changed while its video waits keeps its place in the queue, and stays paused if it was, wherever you ask from.
- PC app: a finished video whose file is gone says "Video not found" instead of doing nothing on Open.
- PC app: a full disk can no longer wipe the waiting list or settings files.
- PC app: the keyboard stays on its row when the row's buttons change.
- Browser: clip list files use the recording's real frame rate.
- Browser: Recordings responds faster when there are many sessions.

### Removed
- Browser: "Export as" in Settings, and sending a single clip to the booth: a clip list goes for a whole recording.

## [0.34.0] - 2026-12-25

### Added
- **Text size on the phone:** five sizes under Settings › This phone, from Smallest to Largest, on top of the phone's own.
- **Video queue on the phone:** a line at the top of Recordings shows what the PC is extracting and what waits, and a clip in the queue says where it stands.
- **Download when ready:** while a video is still waiting or being extracted, choose its size and it comes to the phone by itself.
- **Marker files for Premiere Pro and Final Cut Pro**, beside DaVinci Resolve's: each marks your clips, by name, on the whole video.

### Changed
- **Recordings on the phone tells dates and sessions apart better:** each date is one box in its own colour, with each session as a card inside it, headed by its time and the part of the day. Two dates next to each other never look alike.
- **The sound is drawn with finer bars** on the phone.
- **You choose a video's size when you download it, not when you extract it.** The sizes fit the video: its own size first, then only smaller ones, with one suggested.
- **"Video ready" on the phone opens that clip**, with Download in sight.
- **One "Clip list" on the phone** replaces "Clip lists" and "Send to PC": send it to the PC or share it as a real file. It says when the PC's list is older than the phone's and updates it with one tap.
- **A clip's start is said as its place in the recording** everywhere on the phone.

### Fixed
- **The same video can no longer be extracted twice.** Changing when a waiting video starts changes that one job. Update both the phone app and the PC side for this; with an older PC app the phone asks only once and can't change the time.
- **A video that didn't work says why in one plain sentence**, on the phone and in the PC app, instead of pages of technical wording; that is now behind Details.
- **The PC checks each piece of a video as it makes it**, so damage in a recording is found and said. When its drive is full, the video waits and carries on by itself once there is room.
- **The PC never writes over a video:** an earlier video of the same clip is renamed "(earlier 1)", and another clip that would get the same name is saved as "(2)".
- **Dragging along a session's sound** lands where the finger is, also on narrow phones.
- **A tap on a "Video ready" notification opens its clip** also after Android has closed the app.
- **Deleting every clip of a sent recording reaches the PC:** the phone says the PC's list is older, and updating it saves an empty one. A list sent before this update says so once.
- **A clip still running while the app is updated is kept.**
- **Marker files are safer:** they are written without freezing the screen, a broken character in a name can't spoil them, a clip doesn't run past the end of the recording, and a stretch missing from the middle of a clip is marked "Leave out".
- **"Download when ready" brings only the clip as you asked for it.** After a change to its start, end or cut-outs it offers Extract again. With no room on the phone it says so and tries again.

### Removed
- **Chapter markers in the OBS recording**, on the phone and in the browser: clips are trimmed afterwards, so a mark inside the video would keep the old times. The clip list beside the video marks them.
- **"Put on the list" for a single clip** on the phone: a clip list goes for a whole recording.

## [0.33.0] - 2026-12-25

### Changed
- **Edit audio on the phone is new, and simpler.** The sound stays still and shows your whole clip with both ends; drag an end, or move the playhead and tap **Start here** or **End here**. **Cut out** takes a part out at once. Tap an end or a cut-out to move it by a second or a tenth and hear it. No more tabs.

## [0.32.0] - 2026-12-24

### Changed
- **The browser version matches the phone's new Recordings:** each session is its own card with its date, day, time and a colour for the day, under a heading for each month.
- **Services in the PC app matches too:** each service is a card with its date, day, time and the same day colours, so two services on one day can be told apart. The Waiting list, Made videos, Users and notifications show the time as well. Your files and folders keep their names.
- **OBS is closed** no longer takes a bar across the PC app: the bottom line says it, and Open OBS is a button at the top of the page.
- **Not connected to OBS** is one slim line in the browser too, and is gone from Settings.
- **Clip to Clip Studio is now called Send to Clip Studio** in the browser too.

### Fixed
- **Tapping the connection in Settings in the browser** opens a box about the PC you are on, with Change name and Disconnect, or Try now while it is reconnecting. Before, nothing happened.

## [0.31.0] - 2026-12-24

### Changed
- **Recordings on the phone shows each session as its own card**, with its date, day and time, under a heading for each month. The date has a colour for the day: blue for Sunday, teal for Saturday, violet for weekdays, and today's is filled bright. An open session has a line in that colour down its clips. Clips made on one day without an OBS recording share a card, and search shows its results in the same cards.
- **Not connected to OBS** is one slim line on the phone, and is gone from Settings, where the connection card already says it.
- **Clip to Clip Studio is now called Send to Clip Studio** on the phone.

### Fixed
- **Tapping the connection in Settings on the phone** opens a box about the PC you are on, with Change name, Choose another PC and Disconnect, or Try now while it is reconnecting. Before, it opened the search for a PC.
- **Videos no longer get long, stretched pictures** in Recordings on the phone. Wide and tall videos have the same size of picture.

## [0.30.0] - 2026-12-24

### Added
- **Clip Studio is one editor for sound clips and extracted videos**, on the phone and in the browser. The picture is on top, the timeline under it and the tools under your thumb. Tap a word, a photo or a part of the video to choose it, drag its ends, or move it. Every change is saved by itself, so you can leave and carry on later.
- **Search in Settings**, on the phone and in the browser.
- **Next clip without a note** in Edit note saves this note and opens the next clip that needs one.
- **Act on an alert from Desk:** tell the desk, open Stream and PC, or start the recording, straight from the alert.
- **Connecting to another PC asks first** on the phone when a running clip or recording would end.

### Changed
- **Every page has a new look**, on the phone, in the browser, in the PC app and inside OBS. The pages share one style and the same names.
- **Edit audio** is rebuilt in the same style as Clip Studio, with the playhead fixed in the middle and the start and end as handles you drag.
- **The audio and video players are one player.** Only the picture changes when you switch between Sound and Video. When a clip ends the player stays, and offers the next clip in the session.
- **Recordings is one list.** A session opens in place and shows its sound and clips; the separate session page is gone, and everything it did is in the list.
- **Clip info** starts with the clip's picture and one main button. The less used actions are behind ⋮.
- **Monitor** shows the recording, its last ten minutes with the clips marked, and the latest clips on one page. **Stage mode** fills the screen. **Stream and PC** is one page that starts by saying whether anything is wrong.
- **Desk** groups messages from the same person, folds clips marked in a row, and lets you try again when a message didn't go.
- **Every small box** (connecting, the PIN, the name, Edit note, Extract video, Download, QR code, the guide, updates) uses one style. In the browser, Back closes the box and stays on the page.
- **PC app:** Services, Waiting list, Made videos, Users, Settings and the notifications are redesigned. The video editor has the picture, the sound, the cut-outs and the quiet parts on one page, with one main button: Save and extract video.
- **Inside OBS:** the desk panel shows who is connected on top and the newest message right above the quick replies. The OBS Director window has the code to scan, the allowed devices and this PC's settings on one page.

### Fixed
- **Saving a note no longer undoes a star, a trim or cut-outs** made while the note was waiting.
- **Tapping End or Clip that twice** no longer makes a second clip.
- **Saving a video keeps the old one** until the new one is safely in place.
- **An end marker made while the connection was down** now goes into the OBS recording when the connection is back within a minute. Before, it was lost.
- **The PIN box says when the PC stopped answering**, instead of waiting for ever. In the browser, connecting can always be cancelled, and a cancelled connection no longer comes back by itself.
- **With OBS closed or the connection lost**, old figures are no longer shown as if they were live.
- **Browser: a half-written note** is still there after the page is reloaded.
- **Desk shows when a clip was marked**, so a long clip no longer looks out of order.
- **Phone: the tab names** no longer break in the middle of a word at the largest text size.
- **Phone: a failed update download** no longer shows its error on the next version's box.
- **Undo after deleting or removing from the list** brings the sound back too.
- **PC app:** the window no longer stands still while a video is checked or the graphics card is tested. Switching the graphics card off works at once. The time left is right after a pause. Adding a person's clip list adds the one you clicked. A clip changed on another device while its editor was open is no longer overwritten without asking.
- **OBS:** closing the box that asks to let a device in now means Deny.

## [0.29.0] - 2026-12-21

### Added
- **Clip Studio is rebuilt** on the phone and in the browser. Seven categories along the bottom: Canvas (9:16, 1:1, 16:9 and the new 4:3), Trim (trim the ends, or cut out a middle part), Picture and video, Sound, Words, Thumbnail and Export. Five layers, top to bottom: Words, Photos or videos, Video, the clip's own sound, Music. Tap a layer's name to add a layer above or below it, or to delete it. Words are boxes on the timeline: add them at the playhead, drag their ends, edit or delete them. Undo and Redo sit at the top. Zoom the timeline with the buttons, or pinch it. Drag a chosen photo in the frame to choose its crop. Play works as soon as there is sound, with no photos needed. Choose a thumbnail, and pick full size or WhatsApp size when you export.
- **Switch between the video and audio players** from the same moment, both ways, on the phone and in the browser.

### Changed
- **A clip's page is redesigned** on the phone and in the browser. At the top is a card for the clip: its video (with a play button), or its sound as a waveform, then its name, time, star and tags, the Play video and Play audio buttons, and the amber Update line inside the card. Under it, the actions sit in rounded groups, each with a round icon, a short line under its name, and an arrow or a status: editing; the video; sharing and the booth list; and Delete clip on its own. It keeps full-width rows in one order: Play video, Play audio, Sync its audio to repair (phone), Edit note, Edit audio, Clip to Clip Studio, Extract video using clip, Download extracted video to this phone, Share, Delete clip. Save or Cancel in Edit audio comes back to it. It shows the video when there is one, and an amber line with Update when the video no longer matches the sound. Share asks Save video or Audio only. Extract video again shows only when the sound changed or the video failed.
- **The video player now looks and works like the audio player**, on the phone and in the browser. It has the same sheet, title lines, progress line, back 5 s / Play / forward 5 s keys and status line. Switch to audio is where Switch to video is, and the same row of buttons is under it. Only the picture changes when you switch.
- **Both players have the same buttons.** At the top are Mini player (or swipe the sheet down) and Stop playing. Under Switch to video or Switch to audio are four tiles: Edit audio, Clip to Clip Studio, Edit note and Share. In the browser the video now keeps playing in a mini player above the tabs; tap it to open the player again.
- **Edit audio is redesigned** on the phone and in the browser. Above the session strip, the playhead's time always shows, even outside the clip, with how far it is before, after or into the clip; beside it is how long the clip is. Undo, Redo, Reset, Cut out and the zoom sit in one bar, and Start, End and the nudge buttons sit in one card. Times show only what they need ("0:42", "12:09", "1:04:32"), and the ruler labels are short ("15s", "20m", "1h"). The bar under the controls is gone.
- **A new release comes out automatically after every merge**, with the next version number picked from this list (a new feature or change: the next minor version; only fixes: the next patch).
- **Put on the booth list**, once a clip's video is made, now says it isn't needed for the video. It only adds the clip to the list the editors get.
- **Edit note:** no microphone. Chosen tags sit in a row that starts with +, and the box for a new tag shows only after + is pressed.
- **"Clip to video" is now "Clip to Clip Studio"**, and "Save to phone" is now "Save to phone storage".
- **Sessions with clips are kept**, with all their sound, until you delete them. Only sessions without clips have an auto-delete day.
- **Recordings stay in date order**, newest first, on the phone, in the browser and in the PC app. Clips outside an OBS recording sit at their own time, with no group at the end.

### Fixed
- **Edit audio: zooming out now always covers the whole recording.** The view stays inside the recording, so the window on the session strip no longer stops growing at one edge. Near either end, dragging moves the playhead line instead.
- **Browser: closing a file picker without choosing a file** no longer closes Clip Studio or the dialog it was opened from.

## [0.28.0] - 2026-12-20

### Added
- **Booth PIN.** Set a 4-digit PIN in Tools › OBS Director or on the PC app's Users page. A new phone or browser must enter it before OBS asks anyone to press Allow, and Allow is still needed after it. Five wrong tries lock that address out for 5 minutes. Phones and browsers already allowed are never asked.
- **Automatic backups.** Once a day the PC app backs up its settings, the allowed phones and browsers, the PIN, users, clip lists and the videos waiting to be made (not the videos or recordings themselves) to Documents › OBS Director backups, or a folder you choose, and keeps the last 14. Settings › Backups has Back up now and Restore from a backup…. After a reinstall the PC app offers to put the newest backup back, and the plugin gets its allowed devices back too.
- **The PC app works while OBS is closed.** Phones and browsers OBS already allowed can still send clip lists, ask for videos and download them. The browser version keeps working on the same address. Start clip and Clip that are greyed out until OBS opens, and the status card says OBS is closed.
- **When the PC app starts** is now a choice in its Settings: when Windows starts, when OBS starts (both quietly in the taskbar), or only when opened.
- **The plugin can open the PC app**, and the PC app can open OBS and update OBS Director.
- **Mini video player** on the phone: full screen, a small pill above the tabs, or picture-in-picture when you leave the app. The browser has a Mini player button.

### Changed
- **One name for each video action everywhere:** Extract video using clip (Extract video on small buttons), Clip to video, and Edit audio. A clip's actions follow the same order on the phone and in the browser.
- **Extract and Download:** after Extract it now you choose whether to send the video to this device when it's ready or later. Download appears once the video is extracted, in 720p, 1080p or Original, and file names end with the quality.
- **Only one copy of each video is kept.** The extracted video stays until someone deletes it. Smaller copies made for sending go once sent, or after a day. A phone that already has a clip in the same or a better quality doesn't download it again.
- **Listening** turns off while you edit a clip and comes back when you return to Monitor.
- **Clip Studio** layers are ordered Words, Photos, Video, Sound, and the real sound waveform is used everywhere.
- **Sessions and logs:** empty sessions are kept until their auto-delete day; logs go to OBS Director › Logs with Save the log.
- **Settings** are regrouped on the phone and in the browser.

## [0.27.1] - 2026-12-20

### Fixed
- **Phone app: sharing a video the PC made no longer closes the app.** Share and Save to phone on a video in Recordings or on a session's page crashed the app, because Android wasn't allowed to read the app's videos folder. Videos made in Clip Studio had the same problem. Both now share, and any file the app can't share shows a message instead of closing the app.
- **Phone app: turning listening off no longer can close the app** at the moment the speaker stops.

## [0.27.0] - 2026-12-20

### Changed
- **The OBS plugin's windows now look like the PC app.**
  - **Tools › OBS Director** is laid out in three cards: connecting a phone or browser (with Copy and QR code), the phones and browsers allowed to connect (round icons, a star for the controller, red Remove buttons), and recordings and updates (with a switch for the daily check).
  - **The desk chat dock** uses OBS Director's blue instead of green: your messages in blue, others' in grey with a round initial in their colour, a green dot while someone listens, and a round message box and send button.
  - **"Allow this phone to connect?"** has a round phone or computer picture and a blue Allow button. Enter still means Deny, so a stray key lets nobody in.
  - **"An update is out"** has a green download picture and a blue Download button; "Skip this version" is quieter so it isn't pressed by accident.

## [0.26.1] - 2026-12-20

### Added
- **The browser link, with a QR code, in the phone app, the PC app and the OBS plugin.** Anyone on the booth's network can open the link to use OBS Director in a browser, or scan its QR code with a phone's camera.
  - **Phone app:** Settings shows "Connect in a browser" under the connected PC, with Copy and QR code.
  - **PC app:** the Users page starts with a "Connect in a browser" card, with Copy and QR code.
  - **OBS plugin:** Tools › OBS Director has a QR code button beside the "In a browser" link.

### Changed
- **Calmer light mode and a clearer dark mode in the PC app.** Light mode uses the soft neutral greys and blue of Windows' own apps, so it sits quietly beside them. Dark mode is a charcoal grey with lighter cards, so the window and its cards stand out even on a true black desktop. Cards have a thin border in both.

## [0.26.0] - 2026-12-20

### Added
- **Light and dark mode in the PC app.** Settings has a new Appearance card with "Light or dark": Same as Windows (the default), Light or Dark. The choice is kept, and the whole app changes at once: every page, the clip editor, the pop-up notices and the window's title bar. Set to Same as Windows, it follows Windows when Windows switches. The level colours and the state colours have light versions that stay readable on white.

### Changed
- **One colour for each level, the same in the phone app, the browser and the PC app.** A session is blue, a clip lavender, a video teal, and words in Clip Studio peach. Day headings are plain white. Red, amber and green only ever mean a state: a session turns red only while OBS is recording it, no longer just because it is today's.
  - **Recordings:** blue session tiles; lavender sound pictures on clips; a teal frame around a clip that has a video.
  - **Session page:** a blue "Session" label, a lavender "Clips" label and clip numbers, and a teal edge on the video box.
  - **Clip Studio:** the Video lane and the Picture tools are teal, the Sound lane and its tools lavender, the Words lane, its tools and its tab peach.
  - **PC app:** each session in Services gets a blue tile, clip numbers are lavender, and video pictures are teal.

## [0.25.1] - 2026-12-20

### Fixed
- **Session and recording names are back to what they were before 0.25.0.** Recordings and the session page in the phone app and the browser show each recording's OBS name again (for example "2026-12-20 10-00-00"), and sessions OBS didn't record show their time, instead of names like "Sunday morning".

## [0.25.0] - 2026-12-20

### Changed
- **The phone app now looks like the approved mock-ups**:
  - **Recordings** groups each session in its own card under a day heading, with the session's length and clips, and clip rows with a small sound picture.
  - **The session page** looks like the mock-ups for the controller, for listeners ("My clips") and for sessions OBS didn't record.
  - **The clip player** shows a big headphones circle in Audio only, sound bars, a seek line, a large play button, Video / Audio only, and Edit audio or Edit video.
  - **Settings › Files** is a page of its own, showing where everything is saved and how much each folder holds.
  - **Clip Studio's panels** (words, photos, cutting parts out, a longer sound, What's in this video) share one mock-up layout.
- **The browser** matches the phone: Recordings, the session page, and Clip Studio with its panels.
- **The PC app**: the side bar, the status strip and the Settings rows are sized as in the mock-ups.

### Fixed
- The browser's Lower third panel showed the word "null" under Shows.

## [0.24.0] - 2026-12-19

### Added
- **Photos over the video in Clip Studio** (phone): add photos from the phone or stills from the OBS recording, and show each one in one of three looks: **full screen**, **in a corner** (drag it to any corner, pinch to resize, or pick Small, Medium or Large) or **beside the speaker** (the video slides over and the photo sits next to it). Each photo shows for a few seconds or a part you choose, with a slow zoom and a fade in and out (both on by default). Photos have their own lane under the video; drag a block to move it or its ends to change how long it shows. If the sound changes and a part is cut out, you choose for each photo in that part whether it moves to the cut or is left out.
- **Clip Studio in the browser**: open an extracted video from its clip card in the session page to add words (title, lower third, text) and photos (from the computer or from the recording) in the same three looks, then **Save and download** the finished video at 720p or full size. What you added is kept in the browser so you can come back to it.

## [0.23.0] - 2026-12-19

### Added
- **A page for each session**, in the app and the browser: tap an OBS recording to see its length, how many clips it has and how many are extracted, a strip of where the clips fall, and a button to send the clip list to the PC (or why you can't yet). Each clip is a numbered card with **Edit**, **Make video**, **Extract video** (now, or after the service) and **To phone** (720p or full size), each showing its state as it goes: waiting, a percentage, extracted, on the phone.
- **Videos on the phone**: a video brought to the phone shows as a box on the clip's card and as a thumbnail in the lists. Tap it for Watch, Play audio, Edit in Clip Studio, Share or Delete. The player switches between **Video** and **Audio only**. A **Videos** view in the ⋮ menu lists them all by session.
- **Clip Studio on the real video**: open a video in Clip Studio to add a **Title**, a **Lower third** (with names it remembers) or **Text**, each for the first few seconds, the whole clip, or a part you choose. **Save** replaces the video; **What's in this video** lists everything added, with **Start again** to go back to the video as it came.
- **When the sound changes after a video is made**: the video box turns amber with *The sound changed · Save it again*. Clip Studio shows the parts that were cut out in red and saves without them, and for parts that are now missing it can **fill them in** from the PC, use **a still picture**, or **leave that part out**.
- **Sessions with no clips** show in Recordings as a dashed row, kept until the day they'd be deleted anyway, with **Delete this session**.
- **An OBS Director folder** for what you save: Settings, Files, **Saved files go to** lets you pick it once (with Videos, Clips, Sessions, Clip lists and Clip Studio inside). Until then saves go to Movies, Music or Download, in an OBS Director folder. Working files stay in the app's own storage.
- **Users on the PC**: the PC app has a Users page listing every phone and browser, when it first joined, and the clip lists each listener has sent. The booth chooses who may send lists.

### Changed
- **Clip Cutter is now OBS Director** on the PC, with a side bar, the Users page, pop-up notices, a status strip, and the look of the approved mock-ups. It can use the graphics card to make videos.
- **Listeners**: a phone or browser that isn't the controller listens and makes its own clips; it sends its list to the booth only when the booth allows it, and nobody sends lists until a controller is chosen. Only the controller asks the PC for videos.
- Tags show on clip rows only when **Show tags** is on in the ⋮ menu.

## [0.22.0] - 2026-12-19

### Added
- **Desk ticks like WhatsApp**, in the app, the browser and the OBS dock: one grey tick while a message is on its way, two grey once the OBS PC has it, and two blue once someone has seen it: the OBS dock, or any other phone or browser with Desk open. Long-press your own message in the app (click it in the browser) for **Message info**: who has seen it, and when, and when it reached the desk.
- **Name this phone** on the first connection: before connecting the first time, the app (and the browser) asks what to call it in OBS, filled in with the device's own name, with suggestions such as Camera 1 or Sound desk. **Keep the default name** goes ahead as it is. It asks only once; the name can still be changed in Settings, Connection.

### Changed
- **Recordings is one view**: the Clips and OBS tabs are gone. Clips show under the OBS recording that holds them, with a "Not in an OBS recording" group for the rest. A ⋮ at the end of the search bar switches to **All clips** (the old list by day), shows or hides **tags** (now shown in every view), and holds **Save sound to this phone**; in the browser it also has **Select clips**.
- The big page titles on Monitor, Recordings, Desk and Settings are gone, so each page starts with what's on it. Screen readers still hear the page's name.

### Fixed
- The clip editor's strip of the whole session counts the session's length again (00:00:00 at its start), as it did before 0.21.0; the times under the sound still count from the OBS recording.

## [0.21.0] - 2026-12-19

### Changed
- **The clip editor, redesigned**, in the app and the browser:
  - every time counts from the start of the OBS recording that holds the clip (00:42:10), as Clip Cutter and the PC's files count, instead of the time of day; where OBS wasn't recording, from the start of the session;
  - the playhead is a fixed line in the middle and the sound scrolls under it as it plays. Drag the sound to move through it, or tap a moment to bring it to the line;
  - a counter under the sound says how far into the clip you are (00:00:08 / 00:00:48), counting only what the clip keeps, with a bar;
  - **Start | End** is one pill with both times in it: choose an end, then −1 s, −0.1, Set here, +0.1 and +1 s move it. Choosing an end no longer moves the playhead;
  - the ends are plain handles, drawn over the playhead so it never hides one: the end being moved is ringed, the other is fainter;
  - the play controls are named: Start, Back 5 s, Play, On 5 s and 3 s before the end. In the browser, Home and End go there too;
  - the row for cutting is always there, so the sound no longer jumps down when cutting starts; the scissors are off, with a word why, while the playhead is outside the clip;
  - Set here is quieter, so Save is the one blue button once something changed;
  - on a computer the editor uses the whole width, with a taller sound.

### Removed
- The **Hear the start** and **Hear the end** buttons: Start and 3 s before the end put the playhead there, and every nudge plays 3 s at that end.

### Fixed
- The browser's nudges now leave out cut-out parts when they play, as the app does, and nudges play 3 s in both.
- A cut-out is at least 0.3 s in both the app and the browser, and both say the same when a clip is saved, cut or brought back.
- 3 s before the end, and what a screen reader hears as the clip's length, now leave out the cut-out parts.

## [0.20.0] - 2026-12-19

### Added
- **Clip Studio is a timeline editor**, in the app and now in the browser too (a clip's **Video** button):
  - a live preview in the chosen shape, with Play, before anything is made;
  - a timeline with a ruler and a fixed line in the middle: the photos, each as wide as it shows, the clip's sound and the song. Tap a photo to choose it, drag its blue edges to change its length, hold it and drag to move it, **+** to add more. In the browser, photos can also be dragged in from the computer, and Space plays;
  - **Music**: a song under the clip's sound or instead of it, with its volume, where it starts, fades in and out, and lowered while someone speaks;
  - **Time frame** (Trim): make the video of part of the clip, Start, Length and End in 00:00:00, without changing the clip itself;
  - the **Export** sheet: the file name (the title and the day, changed as you like; a name already used gets (2)), the shape and a **WhatsApp size** switch with the file's size before and after;
  - after exporting, **Your video** plays right there, with Share and Keep editing.
- In the browser the video is made in the browser as it plays through once, so nothing is sent anywhere. It's an MP4 where the browser can make one (Chrome, Edge, Safari), otherwise WebM, and goes to Downloads.

### Changed
- Clip Studio's shapes are now 9:16, 1:1 and 16:9, with WhatsApp size as a separate switch that keeps the shape and makes a smaller file. The Made for presets, and the 4K archive size, are gone.

## [0.19.0] - 2026-12-19

### Added
- **Edit a clip on the PC.** Clip Cutter's Services tab has **Edit clip…**: the recording's picture at the playhead, frame by frame, the sound's outline, Start, Length and End to the millisecond, handles that land on pauses, Play with sound, cut-outs, Tighten, silences offered to cut out, and Undo. Saving puts the new times on the booth list, and every phone and browser gets them.
- **Clip Studio, more ways to make the video:**
  - drag the lines on a strip under the photos to give each photo its own length;
  - **From the recording**: the PC takes about eight pictures across the clip from the OBS recording;
  - **Dissolve** between photos (or Fade through black, or Cut);
  - make the video of any accepted clip on the booth's shared list, not only your own;
  - **Made for** presets: Reel, Square, YouTube, WhatsApp (a small file) and 4K archive.

### Fixed
- "Changed by …" on the booth list showed on every clip in the browser, and never in the app. It now shows only when a clip's maker changed it after it was accepted.

## [0.18.0] - 2026-12-18

### Added
- **One booth list for each recording.** The PC now keeps the official clip list of every OBS recording. The controller's clips go straight on it; everyone else taps **Suggest to the booth** on a clip (or sets Settings › Booth list to Automatically), and the controller accepts or dismisses it. An OBS recording's sheet shows the list with who made each clip, and marks clips that overlap or are the same (80% or more). The controller can **Join** two clips, **Keep only this** one, or **Put aside**. Numbers come from the PC, so they never clash. The .edl and .csv beside the recording are the official list and are saved again whenever it changes.
- **Cut out the middle of a clip.** In the clip editor, the scissors mark where a part to leave out begins, and **To here** where it ends. Cut-outs show hatched grey, are skipped when the clip plays, are left out of the shared sound, and each has **Bring back**. The lists gain a `cut_out` column, and the length is what's kept. In the app and the browser.
- **Clip Cutter**, a separate Windows program installed with the plugin, makes the real video of a clip from the OBS recording at full quality, into Videos › OBS Director. Ask for it from a clip (**Get the real video**) or the booth list (**Make video**), now or after the service. It works through a waiting list you can reorder, pause, retry and cancel, keeps going after OBS closes, picks up where it left off after a restart, and can run with Windows, keep the PC awake and shut it down when done. When a clip changes after its video was made, the list says **Changed since the video** and offers **Make it again**.
- **Video requests wait for the controller** by default (Settings › Videos others ask for: Wait for my approval, or Made straight away). The controller is told of each one and approves or declines it from Recordings. Whoever asked, and the controller, hear when a video is ready.
- **Clip Studio** in the app: turn a clip's sound and up to 20 photos into a video for social media, 9:16, square or 16:9, with fill or fit, a slow zoom, fades and a title. Saved in Movies › OBS Director, ready to share.

## [0.17.0] - 2026-12-18

### Changed
- **Only the controller sends the clip list.** The .edl and .csv saved beside an OBS recording now come from one device: the one chosen with Make it the controller in Tools › OBS Director. Phones and browsers no longer overwrite each other's lists. While every device may control, nobody's list is saved, and the OBS Director window says so.
- Everyone can still clip, and share or save their own clip list from an OBS recording's sheet.

### Added
- **Clip list on the PC** setting (controller only): Automatically, or Only when I send it. With the second, an OBS recording's sheet has **Send to PC** (app) or **Send clip list to the PC** (browser). Other devices see "Controller only".
- When a device becomes the controller it sends its whole list; when it stops being the controller it stops sending.

## [0.16.14] - 2026-12-18

### Changed
- **Clip editor, new head:** Start, Length and End sit in three small tiles at the top; tap Start or End to choose the end you're moving. A bracket on the whole-recording strip marks the clip, with a dot on that end. Undo, Redo, Reset and the zoom float together under the strip. Save stays faint until you change something.
- **Times in hours, minutes and seconds** across the clip editor: the length reads 00:02:09, and the ruler runs from 00:00:00.
- The Share button has left the clip editor; share a clip from its sheet.

### Added
- **Clip that**: one tap under Start clip saves the last 30 seconds as a finished clip, for when the moment has already happened. In the app, the browser and Stage; Settings chooses 15 s, 30 s or 1 min.
- **Still clipping?**: a clip left running for 10 minutes vibrates and asks, with Keep going. Settings chooses 5, 10 or 20 minutes, or never.
- **Clips on the recording**: an OBS recording's sheet shows the whole recording as a strip with a mark for each clip; tap one to open it.
- **First-run steps**: the first time you connect, three short steps (connected, listen, clip) show once. Settings (or Help in the browser) shows them again.

## [0.16.13] - 2026-12-17

### Changed
- Page titles are smaller (28 px, 24 px on a phone) and line up with the cards' left edge.
- Browser on a phone: the Stage button sits in the top bar beside the ?, so Monitor starts a row higher.
- Browser on a wide screen: the recording runs across the top, with Clip on the left and Listen, the numbers, the live picture and saving on the right, so the two columns end together.
- App: the Clip button sits in the Clip card; the floating one shows only once that card has scrolled away, so it never covers the latest clips. The latest clips share one colour, and the first-time Back tip is a quiet grey card.
- App: the dropped-frames figure turns amber only when frames are really being lost (0.1% or more).

## [0.16.12] - 2026-12-17

### Changed
- Monitor: the Clip card sits above Listen, so Start clip stays on screen with Listen on. In a wide browser window Monitor uses two columns.
- Stage: says "Start clip" with the next clip's name, has a Cancel clip button while a clip runs, and shows the level only while Listen is on.
- The stream time is plain text with a small Live dot; red is kept for the recording.
- Help opens from a ? in the header and is grouped into "Something's wrong" and "How do I…". Keyboard hints are hidden on touch screens.
- Volume reads in dB. The duck setting reads "When you play a clip, lower the mix"; holds are 1 s or 2 s.
- Search finds clip names, clip numbers ("clip 4") and clock times. Tags show in sentence case with a tick when chosen, and bulk tagging can add a new tag.
- Recordings: a lighter Delete, a clearer "Save sound" chip, fewer export buttons, "Last seen recording" while offline, and a select count that fits small phones.
- Player says "0:48 left" and "Stop and close"; the note prompt names its one-minute timer.

### Fixed
- Screen readers can use the hold buttons and the voice note button, and keyboard focus stays put after Start clip, End clip and Select.
- Status lines wrap instead of cutting off; Recordings no longer redraws every second when nothing records.

## [0.16.11] - 2026-12-17

### Changed
- Red is kept for the recording alone. A running clip's End is blue with the scissors (Stage mode too), the player's Stop reads "Stop playing" in the neutral colour, and ending the stream is a smaller outlined hold above the dropped-frames chart. In the app and the browser.
- The volume slider sits inside the Listen row and shows only while Listen is on, with the Wi-Fi line and the delay under it.
- One name for saving sound to the device: "Save sound to this phone" (or "this browser") on Monitor, Recordings and Settings. Alert settings read "Warn if…".
- Without a connection the clip line says "No connection to" the PC instead of "Reconnecting" or "Waiting for sound".
- Tags that differ only in capitals are one tag; a new tag takes the spelling already in use.
- Browser: Tag selected clips in one go from the select bar; OBS recordings are named by their start time; the player shows one playhead; sizes over 1 GB show in GB. The iPhone look has a calmer backdrop.

### Fixed
- App: status and advice lines wrap to two lines instead of cutting off; the Recordings tabs and Search again have full 48 dp touch areas; timers tick only while something runs; the OBS sheet no longer reads the disk while drawing.
- Browser: the clip editor kept its scroll position and focus after a nudge or a zoom; at 200% zoom long titles wrap.

## [0.16.10] - 2026-12-17

### Changed
- The recording card is calm while OBS records (a red outline, the red REC pill and Stop); full red is kept for Stopping. In the app and the browser.
- Listen and its level sit right under the recording card on Monitor; volume and Wi-Fi are lower down.
- Help answers the questions that come up during a service; "No sound arriving" and Offline open their answer.
- Browser: Forget this browser, Delete all clips and Remove from list ask in the page's own dialog, with the counts; Forget this browser moved to Storage.
- Browser: Select sits beside the Recordings title and has Select all; the tag chips show the three most used, the rest under More tags; tag suggestions are Sermon, Worship, Prayer, Announcement and Testimony.
- Browser: sheets have a Close button; desktop pages keep a reading width; Settings has fewer, merged groups.
- Stage mode: a larger status line, the next clip's name on the Clip key, and times that fit large text.

### Added
- Undo after cancelling a running clip, in the app and the browser.
- Browser: L and S keys, arrow keys in tab bars, a skip link, a clear button in search and in the no-results card.

### Fixed
- Browser: the clip editor kept moving keyboard focus to its title after every key press.
- Browser: at 200% zoom the Settings tab fell off the bar and editor keys were cut off; text follows the browser's text size.
- Browser: messages covered the tab bar on phones.
- Browser: a clip's length read "3 s" in one place and "0:02" in another.
- Browser: a paused clip's row showed Stop.
- App: Monitor and Stage redrew the whole screen 4 times a second; the OBS list read the disk while drawing.
- App: Disconnect and Hear the start/end were under 48 dp; the star didn't say whether it was on to TalkBack.


## [0.16.9] - 2026-12-17

### Changed
- Monitor puts clipping first: in the browser the Clip button, its status line and the latest clips sit right under the recording, so there's no scrolling to make a clip; the app moves its status line and latest clips up the same way (its Clip button still floats at the bottom right).
- The browser's ready Clip button is the primary colour, flat grey while it waits for OBS, and red only while a clip runs.
- Clips are named "Clip 7 – Drum fill" everywhere on screen, in the app and the browser; the OBS file's stamped name is only for exported and shared files.
- Dropped frames turn amber only once the last minute crosses the alert level in Settings.
- "While a clip plays, the mix" is now a three-way choice (drops 80%, drops 90%, goes silent) instead of a slider that looked empty at 80%.
- Browser: Select on the Clips tab stars or deletes several clips at once (with Undo). Delete all clips moved to Settings › Storage, asks with the count in the page's own dialog, and can be undone.
- Browser: Enter sends on Desk with a keyboard (Shift+Enter for a new line); Stage is a labelled button; a ? on Monitor opens the guide; Live picture is one row while it's off; This device moved to Settings › Storage.
- Browser: the clip sheet no longer repeats the note and shows tags as chips; clip rows end with ›; export rows show a download sign; "Mix clips" alert is now "Mix too loud"; "Replay the connect step" is "Reload the page".
- Liquid Glass: the recording card and End clip are a clear red, the background colour behind the glass is calmer, and section labels are in sentence case.
- App: the Delete all clips link at the end of the clip list is gone; Settings › Storage keeps it, behind its confirmation.

### Fixed
- Browser: typing in the clip search no longer redraws the page in a loop on every key.
- Browser: the search placeholder and the meter's off state are readable (4.5:1), and Start clip's spoken name no longer runs the file path into it.
- Browser: long settings values wrap onto a second line on a phone instead of being cut off; the page log says "1 line".
- Liquid Glass (browser on Apple devices): filled buttons, muted text and the recording card's words now pass 4.5:1 contrast; lists and recording cards blur once per group, not once per row, so scrolling is smoother.
- Browser: the editor's tool pills, Undo/Redo, zoom keys and the filter chips have 48 px touch areas.
- App: Back on Monitor no longer disconnects or closes the app. While monitoring, Back twice stops it; otherwise Back leaves the app like any Android app. Hold the app mark (or use the menu) to disconnect or close.
- App: rows with text grow with large font sizes instead of cutting the text off.
- App: the clip editor's tool pills, Undo/Redo and zoom keys, and the player's Stop, have 48 dp touch areas.
- App: snackbars and the Undo bar use the theme's inverse colours.

## [0.16.8] - 2026-12-16

### A roomier clip editor
- **The clip's whole name** now has the top bar to itself, with Close and Save, on up to three lines. Undo, Redo, Reset and Share moved to a row of their own under it.
- **A shorter sound**, so the rest of the editor isn't crammed.
- **Only the pill moves an end.** The line of the kept part above and below each pill now moves the playhead, and the pills are thinner (10 wide, 56 high).
- **More times on the ruler:** labels sit as close as they fit, with short ones like ":25" between the full times, so zooming in shows finer times instead of gaps.

### The browser version catches up with the app
- **Sync when it stops, in the browser:** while OBS records, Monitor has a switch to bring that recording's sound into the browser as soon as OBS stops, and the OBS tab has **Auto-save to this browser** for every recording. Each OBS recording's row now says where its sound is and has one button, as in the app: ⬇ save it here, a progress ring with × while it comes over, ▶ play it once it's here, or ↻ try again. Its sheet has Play and Share sound. A recording that stopped while the browser was away is saved when it connects again. Removing a recording whose sound is saved here asks first.
- **Day headings with the session's details:** over each day's clips, the PC, how long the session ran and where its OBS copy is, with a red dot and "Live session" while OBS still records it.
- **The whole recording's sound in the editor:** the browser now reads the recording's sound quietly in the background as the editor opens, what's on screen first, so the strip across the top and every zoom level show real sound everywhere, not just where you've been.

## [0.16.7] - 2026-12-16

### More in the clip editor
- **Undo and Redo** at the top of the editor step back and forward through every change to the clip's ends. In the browser, Ctrl+Z and Ctrl+Shift+Z work too.
- **Hear the start / Hear the end:** a button under the nudge keys plays just the edge you're working on, the first or the last 3 seconds of the clip, then stops.
- **Feel the ruler:** dragging the playhead gives a light tick at each labelled time on the ruler, when Vibration is on.
- On short screens, such as an iPhone in Safari, the sound gives up a little height so every control fits.

## [0.16.6] - 2026-12-16

### The clip editor, easier to use
- **Move the playhead by dragging** anywhere on the sound or the ruler under it. Only the two handles change where the clip starts and ends, so you can't move the clip by accident.
- **The waveform is the real sound:** it's read from the recording itself, so its peaks and quiet gaps line up with what you hear.
- **A detailed ruler** under the sound: labelled times with a mark every second, half second or tenth of a second, depending on the zoom.
- **The whole recording strip runs across the page,** marked with the recording's length from 0:00 to its end. The zoom buttons moved up beside the clip's length. The strip's window has a handle on each side: drag one to see more or less, or the middle to move along.
- **Play stops at the end of the clip** when you start inside it, with the playhead left there. Press Play again to hear the clip from the start.

## [0.16.5] - 2026-12-16

### The browser version matches the app
- **The same Material You look as the Android app:** the same colours, the Roboto Flex typeface (now served by the plugin), the bottom bar with its pill, red recording card, the Stream · Dropped · Disk left strip, clip cards with their tags, Material switches and sliders, and grouped rows.
- **The same clip editor:** thick rounded bars with the kept part on a lighter panel, big pill handles, a thin playhead, times under the sound, Start/End with −1 s, −0.1, Set here, +0.1, +1 s, a big play button at the bottom, and zoom that keeps the clip in the middle.
- **One Share** in the clip sheet and the editor (it saves your edit first), with Preparing… while it works, and **Delete clip** now asks first.
- **Liquid Glass on Apple devices:** on an iPhone, iPad or Mac the browser version shows Apple's Liquid Glass look instead: see-through blurred panels over soft colour, Apple's type, green switches, white play buttons and a floating tab bar. Settings, This device, Look lets you pick either look on any device.

## [0.16.4] - 2026-12-16

### The clip editor's new look
- The sound in the editor now looks like your sketch: thick rounded bars, grey outside the clip and blue inside, a lighter rounded panel behind the part you keep, a big blue pill at each end, and a thin lilac playhead.
- The times sit under the sound, about three at a time, without ticks. Drag along them to move the playhead.
- Zooming in or out, with the buttons or a pinch, keeps the part you keep in the middle, even near the start or end of the recording.

## [0.16.3] - 2026-12-16

### A clearer clip editor
- **One timeline in one kind of time:** the times under the sound are times of day, like the Start and End times, at round steps that never crowd or get cut off.
- **The whole recording** shows as a thin line at the top, with the clip and the part you're looking at. Tap or drag it to move around.
- **Each end has its time on a flag** at its foot, and the playhead shows its time at the top.
- **Pick Start or End, then nudge it:** −1 s, −0.1, Set here, +0.1, +1 s. Picking an end takes the playhead there.
- **Play controls sit at the bottom,** where your thumb is. Long clips get a margin either side so you can see what's just outside them.

### Sharing and playing
- **One clip plays at a time.** Starting a clip while another was still loading could play both; now only the latest plays.
- **Edit carries on.** Open the editor while a clip plays, and it carries on from the same moment.
- **Play clip** shows Loading…, then opens the full player.
- **Export is now part of Share:** the share sheet's first option is **Save to phone** (Music › OBS Director). Both always use the clip as last saved; the editor's Share saves first.
- **The log** has Save to phone too (Download › OBS Director).
- **Buttons that take a moment** (Share, the log, a clip's play button) show a spinner, and a second tap does nothing.
- **Deleting a clip asks first,** from a swipe or its sheet. Undo still follows.

## [0.16.2] - 2026-12-16

### More of the app in Material You
- **The OBS tab** has cookie buttons coloured by state, the length on the first line and the state in words under the name. A recording's sheet has a large toned cookie, its state in a tinted card, one big Play or Save button, and Share sound and Clip lists side by side.
- **Monitor's chips are now one status strip:** Stream, Dropped and Disk left, joined in a single pill. Tap Stream to open Stream and PC.
- **Connect to OBS** is redesigned: each PC is a row with a coloured cookie and its state in words, and typing an address is a pill with a Connect key. Without a connection, the strip at the top says "Not connected to OBS" with a Connect button.
- **Stream and PC** and **Stage mode** match the rest of the app.
- **Note and tags:** the note is a pill with the microphone inside it, a new tag has its own Add button, and Cancel and Save sit side by side.

### Quicker with clips
- **Swipe a clip** right to star it, or left to delete it (with Undo). TalkBack offers both as actions.
- **The player bar floats** above the tabs as a pill with a small wavy progress line, and rises in when a clip starts.
- **Opening the player,** its artwork grows out of the bar's small one.
- **On the lock screen:** while a clip plays, its name, its sound as a picture, and Back 5 s, Play/Pause and Stop show on the lock screen and in the notification shade.

## [0.16.1] - 2026-12-16

### A new look for the clip sheet
- **The sheet a clip opens is now Material You,** like the player: a small cookie with the clip's sound beside its name, the recording it's from and when, and the star as a round button.
- **Its tags** show as labels under the name. The note isn't shown twice, since the name already holds it.
- **Play clip** is one large blue button.
- **Where its sound comes from** sits in a tinted card with an icon: amber when it needs syncing, green once repaired, blue while repairing.
- **Edit, Note, Share and Export** are one row of four joined buttons, with Delete clip below.

### A tidier clip list
- **Each clip is three short lines:** "Clip 7", its time and its length on the first, its note on the second, and its labels under them. The play button's colour backs up the labels: purple when choppy, grey with the clean OBS sound.
- **Each day's heading says the rest once:** the PC, how long the recording ran, and where its OBS copy is. A red dot and "Live session" show while OBS still records.
- **"Not in OBS"** is a label on a clip that no OBS recording has.

### A shorter sound in the clip editor
- **The sound is now a short window,** so the Start and End controls sit right under it.
- **Play, back 5 s and forward 5 s** moved into the floating toolbar, next to zoom and a Share or Export menu.
- **Go to the start and to the end** flank the playhead's time under the sound, and **Reset** sits beside the length once something has changed.

## [0.16.0] - 2026-12-16

### A new look: Material You
- **The whole Android app now follows Material You,** built from one fixed blue so it looks the same on every phone. The OBS meter keeps its own green, yellow and red.
- **Big screen titles,** softer and rounder cards, tonal row icons in Settings, and switches with a tick in them.
- **The new Roboto Flex font,** in four weights.
- **Monitor:** the OBS recording card turns red while OBS records, with a larger time. A floating **Clip** button sits at the bottom right and says **End** with the time while a clip runs. Your latest clips are a row of cards, each with a small picture of its sound; tap one to play it.
- **Recordings:** a search pill, Material filter chips, and round "cookie" play buttons. The row that's playing turns blue.
- **The player** has a large cookie with the sound in it, a wavy progress line you can tap or drag, big back, play and forward keys, and Edit, Share, Note and Stop together underneath.
- **The clip editor** has a larger length, a squircle Play button, start and end cards that light up for the end you touched last, and a floating toolbar: Reset, zoom, Share and Export.
- **Desk:** rounder bubbles, a pill-shaped message box and a square send key.

### New
- **More filter chips on Recordings:** **All** and **Has a note** join Starred and the tags you use.
- **Speak to search:** hold the microphone in the search box on Recordings or Settings and say what you're looking for.
- **Badges on clips:** **Choppy** when a clip's sound has gaps, and **OBS sound** when it has the clean sound from OBS. Up to three tags show on each row too.
- **Note and tags from the player:** a **Note** button opens the clip's note and tags right in the player.
- **Speak a Desk message:** hold the microphone in the message box and say it.
- **Your clips in the Desk timeline:** clips you made show between the messages, at the time you made them. Tap one to play it.
- **Search in Settings,** by a setting's name or its value.
- **A connection card at the top of Settings** shows the PC, whether you're connected and the plugin version. Tap it to connect.

## [0.15.3] - 2026-12-16

### Fixes
- **Less memory when a clip gets the clean OBS sound.** The clip's sound is now put together and saved 10 seconds at a time, instead of the whole clip being held in memory several times over. A long clip could take the app close to Android's 256 MB limit for it while recording. Saving the clip list also writes straight to the file now, rather than building it all in memory first.
- **"Android closed the app last time" only when something went wrong.** Updating the app, or Android clearing it away while it sat idle (after it had closed itself, or with nothing running), no longer brings the warning up at the next start. Crashes, and the app being stopped while it was listening or recording, still do.
- **A clip whose session sound is gone is mentioned once in the log,** not again at every start.

## [0.15.2] - 2026-12-15

### Disconnect and close from the top bar
- **Hold the app's mark** (top left) to disconnect from the PC; keep holding and the app closes. A ring round it fills as you hold, white until it disconnects and red until it closes, and letting go stops it. A tap says how it works.

### Fixes
- **"Couldn't line up the OBS copy…" no longer repeats.** It's said once, when lining up actually fails, instead of every few seconds while recording.

## [0.15.1] - 2026-12-15

### Back to 0.14.0
- **Everything is as it was in 0.14.0.** 0.15.0 changed and removed things in the app that weren't wanted, so this release brings 0.14.0 back exactly, under a higher number so that phones on 0.15.0 are offered it as an update.
- **Back in the app:** Share and Export in the clip editor, the live picture and this phone's storage on Monitor, the how-to text on the screens, the Settings list and the clip rows, as they were in 0.14.0.
- **Gone again:** the "calmer, clearer look", the Android 17 target with its Nearby devices permission, and the layout that follows the window size. The app targets Android 15 (API 35) again, as in 0.14.0.
- Your clips, notes, tags and settings stay as they are when you update.

## [0.14.0] - 2026-12-14

### The browser version catches up
- **The clip editor gets the whole screen** in the browser too, as in the app: Close and **Save** at the top (Save lights up once something has changed), the length with what it was, the sound as tall as the window allows, the transport, and a card for each end with **−0.5 s**, **Here** and **+0.5 s**. Reset, Share this edit and Export this edit sit along the bottom.
- **Drag an end** and its time shows in a bubble; drag the whole clip and it shows its length and start. The grips are bigger and round.
- **Zoom with two fingers**, a trackpad pinch, or − and +. Playing follows the playhead and the view pages along with it.
- **Closing with unsaved changes asks first**: Discard, or Keep editing. Escape works the same way.
- **A simpler player bar:** a thin progress line, the name, "Live mix lowered 80% · 0:12 / 0:45", Play/Pause and ×. **Click it for the full player**: the clip's sound with a knob to drag, the time gone in large figures and the time left, back and forward 5 seconds round a large Play/Pause, how the live mix is set, and **Edit**, **Share** and **Stop**. An OBS recording's AAC file saved in the browser gets a plain bar and can be shared from there.

### Under the hood
- **Newer build tools for the app:** Gradle 9.9, the Android Gradle Plugin 9.5 and Kotlin 2.5, compiled against Android 17 (API 37.1), with current Compose, AndroidX, coroutines and serialization libraries. The app still targets Android 15 (API 35), so it behaves as before.
- **Times follow a language change straight away**, and three small fixes the newer checks asked for (how the app finds its own window, and how a clip row reads the PC name).

## [0.13.2] - 2026-12-13

### A clearer player
- **The sound is bigger and easier to grab.** Drag anywhere on it and the time shows in a bubble over your finger; the playhead has a knob to show it can be moved.
- **Where you are is shown in large figures**, with the time left beside it.
- **Edit, Share and Stop are one row of pills** instead of big tiles, and how the live mix is set has its own quiet line.

### An easier clip editor
- **Each end has its own controls.** Under the sound, Start and End each get a card with −0.5 s, **Here** (to the playhead) and +0.5 s, so there's no longer a selected end to keep track of.
- **Dragging an end shows its time** in a bubble at the top of the sound, and dragging the whole clip shows its length and start.
- **Bigger, rounder handles**, and the length in large figures at the top with the zoom in one pill beside it.
- **A short how-to sits inside the sound** until the first change, so the controls get the room.
- App only for now.

## [0.13.1] - 2026-12-13

### Calmer colour, in the app and the browser version
- **Colour now means something.** It's kept for status (recording, live, a warning), for figures and for the one main button. The navigation, section labels, setting icons and values, tabs and the clip and player buttons are plain grey and white, so a red or amber figure stands out at once.
- **The navigation has plain icons** in the browser version, instead of a coloured square for each page, and the current page is shown in grey, not blue.
- **Section labels are grey and in normal case** ("Today", "Connection"), not coloured capitals.
- **Settings rows have plain grey icons**, without the coloured squares.
- **Stream and PC shows its figures as one strip** that fills the width. A figure is coloured only when it needs a look (amber) or action (red); the processor turns amber above 75% and red above 90% in the browser version.
- **The Monitor chips stay grey while all is well**: "0 dropped" and the disk no longer turn green and purple.
- **The selected tab is grey**, not blue, and on a computer the tabs are only as wide as their names.
- **Edit, Note and tags, Share and Export** on a clip's sheet and in the player are one neutral set under the blue Play; Stop stays red.

### Tidier layout and text
- **Fewer text sizes:** 11, 12, 14, 16, 18 and 24, plus the big clocks.
- **Monitor on a computer is balanced:** This device moved under Live picture, and Live picture switched off is a short line instead of a big black box.

## [0.13.0] - 2026-12-13

### The clip editor gets the whole screen
- **Edit opens a page of its own** instead of filling the clip's sheet, so the sound is as tall as the phone allows and the handles are bigger to grab. Close and **Save** are at the top, and Save lights up only once something has changed. Closing it brings you back to the clip's sheet.
- **Pinch to zoom** on the sound, as well as − and +.
- **Playing goes past what's on screen.** When you're zoomed in, the view follows the playhead instead of stopping at its edge.
- **The length is shown at the top**, with what it was before ("1:12 (was 1:40)").
- **A buzz when an end settles**, and when Start here or End here sets it.
- **Back or Close with unsaved changes asks first**: Discard, or Keep editing.
- **Reset, Share this edit and Export this edit** sit in a bar along the bottom.

### A bigger player
- **The bar along the bottom is simpler.** It shows a thin progress line, the name, "Live mix lowered 80% · 0:12 / 0:45", Play/Pause, and × to stop.
- **Tap the bar for the full player.** It shows the clip's sound, with the part already played in blue. Tap or drag on it to move. It also has the time gone and left, back and forward 5 seconds round a large Play/Pause, and **Edit**, **Share** and **Stop**. An OBS recording's sound saved on the phone gets a plain bar, Share and Stop.
- App only for now. The browser version keeps its editor and player as they were.

## [0.12.0] - 2026-12-13

### Settings that decide for themselves
- **Session audio is always saved**, the listening delay is always automatic at the lowest steady latency, the clip list is always written next to the recording on the PC, and ending the stream is always possible (by holding the button). Those switches are gone.
- **Lower the mix while playing** now goes from 80% to 100%.

### Clips
- **Every clip keeps its own copy of its sound** (10 seconds either side), so it still plays and can be edited a day, a week or a month later, even after the session audio is cleared. This fixes "audio not available".
- **Export and share after editing.** In the clip editor, **Share this edit** and **Export this edit** use the ends as they are on screen. A clip's sheet is redesigned: a star, Play, the note and tags, then Edit, Note and tags, Share and Export file.
- **Nothing is copied to your music folder by itself.** Only files you export appear there (Music/OBS Director). The first time, the old automatic copies are removed.
- **Opening the editor turns listening off** until you turn it on yourself. Clipping and the session audio carry on.
- **Search, tags and stars.** Search the notes and tags, filter by Starred or a tag, and star the clips that matter.
- **Back up and restore** clips, notes, tags and their sound (a .zip in the app, a .json in the browser). Restoring adds what isn't there yet.

### One controller
- **Only one monitoring station can start and stop recordings**, chosen in Tools, OBS Director in OBS. The others can still listen, clip and chat, and see a lock where the buttons were. The default is unchanged: every allowed device may control.

### Logs and your phone
- **A log of events and errors**, including why Android ended the app, and a crash report with the last minutes of activity. Settings › Share the log sends it for diagnosis.
- **This phone's free space** is shown on Monitor in its own box, apart from the PC's disk.

### The browser version
- **Session audio is saved in the browser** so clips can be edited again later, with per-clip copies, search, tags, stars, sharing, exporting and a backup file. There's no Sync and no Repair clip in the browser version.
- **Made for iPhone and PC.** Add it to the Home Screen from Safari (it has an icon and opens full screen, and Safari then keeps what it saved). Where the browser can't do something on the PC's plain address (sharing, keeping the screen on, telling free space), it says so or downloads a file instead.

### For developers
- The protocol gains `canControl`, the `control` event and the `not_controller` error, all additive. See docs/PROTOCOL.md.

## [0.11.12] - 2026-11-30

### Recordings, third design review
- **Colour only for what's unusual.** A clip in its OBS recording (the normal case) now says so in grey. Red is kept for a recording OBS is still making, and amber marks a clip that isn't in any OBS recording, the kind that can't be repaired. In the app and the browser version.
- **One clock.** The browser version shows OBS recordings' times in 24 hours ("11:25"), as the app and OBS's file names do.

## [0.11.11] - 2026-11-30

### Fixes
- **The plugin's update check works on Windows.** Every check failed with "TLS initialization failed": OBS ships no secure-connection support for its plugins' Qt network code. The plugin now asks GitHub through Windows' own HTTPS (WinHTTP), with the PC's proxy settings, so **Check now** in Tools › OBS Director and the daily check find new versions again.

### The browser version catches up with the phone
- **Recordings looks and works like the app.** Clip rows show the PC and recording small, the clip and its length in bold, and its time and state in words. OBS recordings are grouped by day, with one round button (play, save to this browser, or stop a save), their state first in words, a grey clips button that shows their clips underneath, and › at the end. Tapping a row opens it; only the round button plays. The tabs read **Clips** and **OBS** with a count.
- **Remove an OBS recording from the list** in its sheet, with Undo, as in the app. Its sheet starts with Play or Save to this browser.
- New clips remember the PC they were made with.

### Tidier underneath
- The design notes (docs/DESIGN.md) describe the Recordings screens as they are now.

## [0.11.10] - 2026-11-29

### Recordings, second design review
- **Clip rows are one per clip again, with the clip in bold.** Each row: the PC and the recording small and grey, then "Clip 4 – Prayer · 7:49" in bold, then its time and state in words ("OBS recording now", "In the OBS recording", "Not in an OBS recording"). This replaces the grouped list from 0.11.9.
- **One blue button in a clip's sheet.** Play stays the blue button; Repair and Sync it are now outline buttons inside their box.
- **The clips button on an OBS recording is grey.** Red is kept for recording now, Stop and Delete.
- **An OBS recording's line starts with where its sound is** ("On this phone · 10:01 · 1:27"), so a narrow phone cuts the time rather than the state. The file size moved to the recording's sheet.
- **No debug app any more.** Releases carry only the Windows installer and the app, and the test-only pieces are gone: the orange look, the DEBUG strip and *Drop live packets (test)*. If you installed OBS Director Debug, you can uninstall it. The Repair button stays in the app.
- **Back on Monitor is explained once.** The first time you're monitoring, a tip says that Back twice stops monitoring, then disconnects, then exits; "Got it" hides it for good. Settings › About says the same.

## [0.11.9] - 2026-11-29

### Recordings, after the design review
- **Clips are grouped under their recording.** On the Clips tab, each day's clips sit under a heading with the recording's name, the PC and its state in words ("OBS recording now", "In the OBS recording", "Not in an OBS recording"). Each row is just the clip: "Clip 4 – Prayer", then its length and time. More clips fit on the screen, and the clip's own name is the line you read first.
- **A tap means the same on both tabs.** Tapping an OBS recording now opens it, as tapping a clip does; only the round button plays, so nothing lowers the live mix by accident. Both tabs end each row with ›; the ⋯ is gone, since the row opens the same sheet.
- **Repair only appears when it can repair.** The clip's sound box shows Repair only when the OBS recording is synced and usable. If it isn't on the phone yet, the box says so and offers **Sync it**. If OBS wasn't recording, or the OBS copy can't be used, it says why, with no button. A clean clip with no OBS recording has no box at all.
- **State in words, not only colour.** Every row says where its sound is, or whether it's in an OBS recording, in words; the colour only backs it up.
- **Every control is at least 48 dp to tap**, including a recording's clips button.

## [0.11.8] - 2026-11-29

### Back on Monitor, one step at a time
- On Monitor, **press Back twice** to step down. The first press says what the second will do:
  - while you're monitoring, it **stops monitoring**;
  - with monitoring off and nothing else going on, it **disconnects** from the PC;
  - once disconnected, with nothing going on, it **exits** the app.
- While a clip is running, something is playing or a recording's sound is being saved to the phone (and monitoring is off), Back leaves the app as before and that carries on, with the bubble to come back.

### Clip editor
- Opening a clip's editor stops whatever was playing (another clip, or an OBS recording), so only the editor's sound plays.

## [0.11.7] - 2026-11-29

### OBS recordings look like clips
- Each OBS recording on the OBS tab now has the same three lines as a clip: the PC it was made on, the recording's name, then its time, length and where its sound is ("11:52 · 1:27 · On this phone · 3.2 MB"), in the same type sizes. A dot before the PC name shows the state at a glance: green on this phone, blue saving, amber needs another try, red recording now.
- Below them, what only a recording has: its **clips** button, which shows them underneath, and **⋯** for Share, the clip lists and Remove from list.

## [0.11.6] - 2026-11-29

### Repair a clip when you choose
- **A Repair button on every clip.** Open a clip: under Play, a box says how much of it dropped out and where its sound comes from, with **Repair**.
  - If the OBS recording made at the same time is synced to this phone, Repair swaps in its clean sound.
  - If that recording isn't on the phone yet, the app says so, and **Sync it** fetches it; tap Repair once it's here.
  - If OBS wasn't recording during the clip, the app says there's no OBS recording to repair it from, and the clip keeps the phone's sound.
  - It also says when the synced copy is a different OBS track from the mix you hear, or couldn't be lined up.
  - **Use the phone's sound** puts the original back.
- Clips are still repaired by themselves once their OBS recording is synced, as before; Repair is for doing it now, or for a clip with no dropouts.

### Debug app
- **Drop live packets (test)** now keeps the dropped packets lost in the saved copy too. Before, the phone asked the PC for them again and the saved clip came out whole, so a test clip never sounded choppy. Now a clip made with drops on plays with its gaps, and you can try Repair on it.

## [0.11.5] - 2026-11-29

### OBS recordings and their clips
- **Tap an OBS recording to play it.** Once its sound is on the phone, tapping anywhere on the row plays it (tap again to stop). If it isn't here yet, the tap opens it, with **Save to this phone**. ⋯ opens everything else (Share, clip lists, Remove from list).
- **Its clips, right under it.** A recording with clips shows a "3 clips" button on its row. Tap it and the clips appear underneath: play each with its own button, or tap one to edit, trim, add a note, share or delete it. Tap again to fold them away.

### Exit from the app icon
- Long-press the app icon and choose **Exit** (it said "Close" before) to shut OBS Director down completely. A clip that is still running is saved first.

### Releases
- The debug app is now called `OBS-Director-Debug-<version>.apk` on each release. GitHub lists release files by name, and the old name (`…-debug.apk`) came before the normal app, so phones on older versions could have updated to the debug app. Now the normal app always comes first.

## [0.11.4] - 2026-11-29

### Recordings, simpler
- **Remove an OBS recording from the list.** Open it (tap the row) and choose **Remove from list**; Undo brings it back. This works for recordings that never synced, which you couldn't get rid of before. The recording stays on the PC and the clips made during it stay on the phone. If its sound is on the phone, the app asks first, because that copy is deleted too.
- **One button per row.** Each OBS recording has a single round button that does the next thing: ▶ play it once its sound is on the phone, ⬇ save it here, a ring showing how far a save has got (tap to stop), or ↻ try again. Below it, one line says where the sound is: on this phone, on the PC, saving, or recording now.
- OBS recordings are grouped by day, like clips, with the time and length first and the file name under them.
- **Clip rows are three short lines:** the PC the clip was made with, the OBS recording it belongs to, then the clip itself with its length and time ("Clip 2 – Choir intro · 0:15 · 09:05:35"). The text is a little smaller and each line stays on one line, so more clips fit on the screen. A small dot before the PC name says whether the clip is in an OBS recording or has the clean sound from OBS. Tap anywhere on a row to open it.
- The tabs read **Clips** and **OBS** with a count, and **Auto-save to this phone** is one compact switch at the top of the OBS tab.
- **No Pause for OBS recordings, and a bigger Stop.** Monitor (and the browser version) no longer has a Pause button for the OBS recording, so a pause can't happen by mistake. Stop is now a large red button, still held to act. If OBS was paused at the PC, a Resume button shows so you can carry on.
- **Exit stage mode stands out.** It is now a dim blue button instead of grey text, easy to find in the dark and nothing like the red Clip button (in the app and the browser version).
- **The debug app comes with every release.** OBS Director Debug is now on the releases page next to the real app, signed the same way each time so a newer one installs over the last. Each app's update check takes its own file, so the real app never offers the debug one, and the real APK is listed first for phones on older versions.
- A recording's sheet starts with what you can do (Play, or Save to this phone), then Share, the clip lists for the editor (now folded away until you want them), and Remove from list.

## [0.11.3] - 2026-11-29

### Fixes
- **OBS really no longer crashes when a recording stops.** When the AAC copy couldn't be made, the plugin marked it failed and then tried the same recording again straight away, over and over, until OBS ran out of room and closed. It now marks it failed once and stops. OBS also crashed the next time it opened, for the same reason; that is fixed too.
- **The AAC copy works with OBS 33 and later.** The plugin used the FFmpeg that comes with OBS, but newer OBS ships a newer FFmpeg, so the copy failed with "OBS's FFmpeg isn't the version the plugin expects". The plugin now brings its own FFmpeg (in its own folder, `obs-director\ffmpeg`), so the copy works whatever version of OBS is installed. If it still can't load, the OBS log says which file and why.

### Small things
- Tools › OBS Director now has an **All releases** link next to the plugin's version: it opens the GitHub releases page, with every installer, the phone app and what changed.

## [0.11.2] - 2026-11-29

### Fixes
- **A clip cut short by the Wi-Fi dropping plays straight away.** Its sound was safely on the phone, but the last piece of it was only closed when the next sound arrived, so until the phone reconnected the clip said "No audio saved for this part". The phone now closes it itself when no more sound is coming.
- **OBS no longer goes down when a recording stops.** If making the AAC copy fails inside OBS's own FFmpeg, the plugin now catches it: the copy is marked failed, the OBS log says where it failed, and copies are made only on request (Sync to this phone) for the rest of that OBS session. The copy also waits until OBS has finished writing the file (a few seconds after the stop) before it starts.

## [0.11.1] - 2026-11-29

### Fixes
- **Alerts and desk messages now show on Android 10, 11 and 12.** The app asked for a notification permission that only exists from Android 13; on older phones the answer is always "no", so every alert notification and desk message notification was silently dropped there.
- **Repaired clips start exactly on time.** The phone's AAC encoder adds a little silence at the start of what it writes, and it differs between phones; the app now measures it on each repaired clip and allows for it, instead of the clip starting a few hundredths of a second late.
- The volume shown while a clip plays ("the mix is lowered 80%") and the player's line follow the setting as soon as it changes.
- Turning notifications off for the app while it runs no longer risks an error: the notification is simply not shown.

### Tidier underneath
- The app's code checks (Android lint) now pass with no errors, and run on every pull request, along with the unit tests.
- The plugin's recording catalog has its own tests, run on every pull request.
- Themed app icon on Android 13 and later; nothing in the app is backed up to the cloud or moved to a new phone (as before, now stated for every Android version).

## [0.11.0] - 2026-11-29

### Choppy clips get the clean sound from OBS
- **Once a recording is synced, every clip in it that had dropouts takes its sound from the OBS copy.** A clip made while the Wi-Fi was bad now plays without the gaps. Clips with no dropouts keep the live sound.
- **Lined up to the millisecond.** The phone matches the OBS copy against its own live copy of the same stretch before using it. If they can't be matched (a quiet stretch, or a different mix), the clip keeps the live sound and says why.
- **Seamless joins.** A clip that starts before OBS started recording, or runs across a pause, plays the live sound for those parts and the OBS sound for the rest, joined with a 5 ms crossfade.
- **Marked Clean copy from OBS.** The clip's sheet says how much dropped out ("This clip had 2 s of dropouts. Its sound now comes from the OBS recording."), with **Use live sound** and **Use the OBS copy** to switch. A toast says when a sync has repaired clips.
- **It keeps working after the sync.** A clip made, trimmed or recovered later in a synced recording is repaired too. Sharing, the Music folder and the trimmer's waveform all use the repaired sound.
- **Settings, Clips and playback, Use the OBS copy for:** only choppy clips (the default) or every clip in a synced recording.
- **Nothing is lost.** The live sound is always kept as the fallback.
- Only a copy from OBS's track 1 (the mix you hear) is used for repairs; another track still syncs for playback.

### For testing
- Test builds have **Drop live packets (test)** in Settings, This phone, to try repairs on a good Wi-Fi.

## [0.10.0] - 2026-11-29

### Recordings sync to the phone, whatever happens
- **The PC makes an AAC copy of every recording as soon as it stops**, and keeps it, so you can sync it straight away or later. It takes the sound from OBS's track 1, the mix you hear on the phone. If track 1 isn't recorded, it takes the best track it has and says so.
- **Sync when it stops**: a switch on Monitor's recording row while OBS records, with the default in Settings, Recording and stream (off unless you turn it on; 0.9.3's "Save the sound when OBS stops" carries over). The copy comes to the phone as soon as OBS stops.
- **Sync to this phone** in Recordings, OBS recordings replaces Save as AAC, for any recording after it stops. Each one says where it is: "Syncing 43%", "Waiting for the PC", "Paused while you listen", "Will sync when the PC is back", "No longer on the PC", or "Synced, 72 MB, clean copy from OBS".
- **Nothing starts again from zero.** If the Wi-Fi drops, the app closes, OBS closes or the phone switches off, the sync picks up from where it stopped, even the next day. A copy is used only once its size and fingerprint (SHA-256) match the PC's.
- **It never gets in the way of listening.** It waits while you listen during an OBS recording, keeps to 8 Mb/s otherwise, and pauses for 10 s after any dropout in the live mix.

### On the PC
- **Keep AAC copies for** 7 days, 30 days or Forever, in Tools, OBS Director, with the space they use. A copy a phone marked is never deleted before that phone has it, and the recording itself is never touched.
- The plugin's list of recordings (now `catalog.json`) carries over from 0.9.3 and survives OBS restarting, with each copy's token, so a phone can fetch it any time.

### Groundwork for clip repair
- The phone now notes, in each session, exactly where its saved sound has holes (lost packets it couldn't get back), so the next version can replace choppy clips with the clean copy from OBS.

### Compatibility
- Install the app and the plugin from the same release. With an older plugin the app falls back to Save as AAC; the browser version keeps Save as AAC for now.

## [0.9.3] - 2026-11-28

### Clips stay whole on a poor Wi-Fi
- **A stutter you hear no longer ends up in your clips.** The plugin keeps the last 30 seconds of the mix. When packets go missing on the way to the phone, the phone asks for them again over the control connection, which doesn't lose things, and puts them back in the saved mix that clips are cut from. Listening still stutters live (it can't wait), but the clip is complete. While a gap is being filled, the saved mix waits up to 5 seconds for it; with no losses nothing waits. A gap the PC can't fill in time is saved as silence, as before.
- The Wi-Fi line under the meter still counts every dropout you hear.
- Needs this version on both the phone and the PC. The browser version saves what it plays, so this doesn't apply there; its connection rarely loses sound.

### A clip is safe the moment something goes wrong
- **When the connection drops**, whatever sound was waiting for a lost packet is saved at once, and the running clip is ended and saved with it, playable straight away without reconnecting.
- **When the app is swiped away**, the same happens before it goes.
- **If the phone dies or the app is killed**, the clip is saved from what is on disk the next time the app opens, with no connection needed. The sound is now pushed to storage every second (it was every 3), so at most a second is lost to a sudden power-off.

### Your audio in a folder other apps can use
- **Music › OBS Director** in the phone's storage holds a copy of every clip (in **Clips**) and every recording sound saved as AAC (in **OBS recordings**), as .m4a files that any app (a player, an editor, a file manager) can open, offline. A clip that is trimmed or given a note is written again under its new name; one deleted in the app goes from the folder too. Switch it off in Settings, Storage: **Copy audio to Music, OBS Director**. Phone app only.

### The player stays while you switch tabs
- While a clip or an AAC file plays, its player stays above the tabs on every screen, not only Recordings. It never covers the screen: the screen gets shorter instead. On Desk it sits above the message box.

### Leaving the app
- **The floating bubble only shows while something is going on:** listening, a clip running, a clip or AAC file playing, or a recording's sound being saved. Otherwise switching to another app closes OBS Director instead (turning the screen off doesn't, and nor does sharing, opening Settings or installing an update from the app).

### OBS recordings
- **Save the sound when OBS stops:** a switch at the top of the OBS recordings tab. With it on, each recording's sound comes to the phone (or browser) as AAC by itself as soon as it ends, ready to play. It waits for OBS to finish the file, and tries again for a little while if OBS is still writing it.
- **Recordings from before OBS restarted can be saved.** The plugin used to forget its recordings when OBS closed, so Save said "The PC no longer knows that recording". It now keeps the newest 500 in its config folder and, failing that, finds the recording by name in OBS's recording folder.

### Settings
- **Long values stay on one line**, cut short with "…" (like a long Bluetooth headset name in Play through), instead of moving under the setting's name. The whole value is still read out by TalkBack, and shown on hover in the browser.
- The switches in the Android settings list are Material's own, like the rest of the app.

### Fixes
- After a stop made in OBS itself, the recording row could show the length of an earlier stop from the phone. It now shows the right one.

## [0.9.2] - 2026-11-28

Fixes from a design audit and critique of the app and the browser version.

### Recording
- **Stopping says what happened.** A tap on Pause or Stop says how long to hold them. The hold rule has its own line under the file name, so a long name can't hide it. After the hold the row shows **Stopping…**, then how long the recording ran and the file it was saved as, with a note in the Desk chat. If OBS hasn't stopped after 10 seconds, it says so.
- **A lost connection no longer looks live** in the browser version. The recording time stops where it was last seen, the row says **Offline** and what it last saw, the network line says there is no connection, the stream chips go grey, and Stage mode says the same in amber. The app already froze the time; it now says **Offline** too. Before OBS's first word, both show "–:–:–" instead of a false STOPPED.

### Listening and Monitor
- **As set in OBS** is a button beside the volume, so going back to the mix as OBS sends it no longer depends on a hidden double tap (which still works).
- **The stream chips** sit right under the recording row on a phone, so the stream's health shows without scrolling, on one line.

### Stream and PC
- **Colours follow the value.** Congestion "Low" is green, not amber; "Some" is amber and "High" red. "Off air" is grey. Disk left turns amber below your alert level, and the network tile goes amber or red when it is weak or poor. The colours update as the values change.
- **The dropped frames chart** draws its zero line and says when nothing has been counted yet.

### Android
- **Material 3's own navigation bar** (and its rail on tablets), **switches and buttons**, in the app's colours, with the touch sound and vibration kept.
- The "Not connected" strip is a full 48 dp to tap.

### Browser
- **Keyboard focus stays put** when the page redraws (for example when OBS starts recording), instead of going back to the top.
- **Talks to touch screens in taps:** no "double-click", "Ctrl+Enter" or "press Space" on a phone or tablet.
- **Sliders and switches** are 48 px tall to touch; the slider handle is 24 px.
- **Confirmations** show at the bottom, like Undo. The Desk page has the same side margins as the others, and an unread count no longer pushes the tab's label up.

### Everywhere
- **Errors in words:** "OBS couldn't do that just now. Try again in a moment." instead of "(timeout)", with a specific line for each known problem.
- **A desk message that takes a moment** says "Waiting for the PC…" instead of showing only a clock.
- **The clip editor's** nudge buttons say which end they move ("Start −0.5 s"), and its how-to folds away in the browser.
- **"Settings, Controls"** pointed at a group that no longer exists; it now says "Settings, under Recording and stream".
- The meter's numbers and the clip editor's time strip are 11 px (sp), up from 10.
- Monitor no longer shows "See all" twice, and unused code is gone.

## [0.9.1] - 2026-11-28

### Clips
- **A clip survives the app closing.** The phone now saves the mix as it comes in (raw AAC, readable up to the last moment), and notes a running clip as it starts. If the app is closed, killed, or the phone switches off in the middle of a clip, the clip is saved the next time the app opens, ending where the saved sound ends, and marked "saved after the app closed". Swiping the app away from recent apps ends and saves the clip at once. The browser does the same: it saves the sound every second and saves a running clip when the page closes, or on the next visit if it couldn't.
- **The clip editor** (Edit, which was Trim) has a playhead: tap to place it, drag along the time strip to scrub, and play from it; the sound follows while it plays. Zoom in and out, skip 5 s, go to either end, set the start or end at the playhead, and nudge the chosen end by half a second. Icons throughout.
- **Seek and pause** in the player: a bar to move through the clip or AAC file, and Pause. The live mix goes back up while paused.

### Listening
- **Lower the mix while playing** now runs from 50% to 100%.
- **The volume slider** clicks into place at 50% (the mix as set in OBS) with a vibration.
- **The meter** is numbered every 10 dB (−60, −50, −40 … 0) with a tick every 5 dB.

### Settings
- **Grouped in the order you use them:** Connection, Listening, Clips and playback, Storage, Recording and stream, Alerts, This phone.
- **Long values** (like the Bluetooth headphones you play through) go under the setting's name instead of squeezing it into a column of letters.

### Browser
- A long line (like a saved clip's name) no longer widens the page on a phone.

## [0.9.0] - 2026-11-28

OBS recordings and clips are now two separate things, and neither gets in the other's way.

### Clips: recordings of the mix on the phone or browser
- **Start and end clips any time.** Clips record the mix the phone or browser hears, whether or not OBS is recording. Starting, pausing or stopping the OBS recording never ends a running clip, and clipping never touches the recording. Losing the connection still saves a running clip at the drop.
- **A clip starts at your tap and ends at your next one.** "Start before your tap" and "Keep going after End" are gone: the sound around each clip is kept, so trimming can move either end out to take in more.
- **Named after the recording:** the OBS recording's name, or, when OBS isn't recording, the name OBS would give the next one (from OBS's own Filename Formatting), then the clip number and your note: "2026-11-28 19-02-11 clip 2 – Choir intro". Shared audio files take the same name.
- **Chapter markers:** while OBS records, "Clip 2" goes in where the clip starts and "Clip 2 – Choir intro" where it ends, once the note is in (OBS can only mark the moment it's told, so the end marker waits for the note, a minute at most).
- **Clipping lives in Monitoring:** the Clip button, the next clip's name, and the latest clips with Play sit under the listening controls.
- **Playable straight away**, while clipping and while OBS records. The app saves the mix a minute at a time and the browser 30 s at a time, finishing the piece in hand when it's needed sooner. With the mix always saved while connected, the app uses about 60 MB an hour; Keep it for (Settings) still clears old audio.

### OBS recordings: kept on the PC
- **A smaller recording row on Monitor:** state, time, the file name (or the next one OBS will use), and round buttons. **Hold Pause to pause** and hold Stop to stop, so a stray tap can't touch the take; Resume and Start are a tap.
- **Recordings has two tabs: Clips and OBS recordings.** OBS recordings lists each recording made while you were connected, with its clips and its clip list for the editor.
- **Save as AAC:** once a recording stops, its sound can be saved on the phone or in the browser and played there. OBS records AAC, so the plugin copies that track out into an .m4a without re-encoding (seconds for an hour; other sound is encoded to AAC at 192 kb/s with OBS's own FFmpeg). A progress bar shows it getting ready on the PC and then copying over; it keeps going if you leave the screen. The .m4a is also left next to the recording on the PC.

### Listening
- **Lower the mix while playing:** playing a clip or an AAC lowers the live mix, 80% unless changed; Settings has a slider from Off to 100%.
- **Double-tap the volume slider** (double-click in the browser) to go back to the mix as set in OBS.
- **The floating button** shows the record sign only while a clip is recording; OBS recording on its own no longer shows it.

### Plugin
- `recording.aac` and `recording.aac.cancel` commands, `aac.progress`, `aac.ready` and `aac.failed` events, and `GET /aac/<token>` on the web port. The status's `rec` gains `nextName`.
- Uses OBS's own FFmpeg, loaded on first use, so the plugin still loads if OBS ships a different version (Save as AAC then says it can't here).

### Earlier recordings
- Clips from before 0.9.0 keep their names and times.

## [0.8.1] - 2026-11-27

Fixes from design audits and reviews of the app, the browser version and the OBS dock.

### Android app
- **Connection status off Monitor:** Recordings, Desk, Settings and Stream show a slim amber line at the top while the connection is lost or connecting (tap it to connect), since they have no top bar.
- **Clip titles:** a clip without a note is named by its time ("Clip at 00:52:00") with "No note" under it, instead of "Add a note", which read like a button.
- **Volume in words:** the line under the slider says how loud in plain terms, such as "About twice as loud (+12 dB)".
- **Delay and Bluetooth:** the Delay choices are now Auto, 20, 40, 80 and 160 ms, and on Bluetooth the row says it uses 160 ms there.
- Recordings uses more of a tablet's width (840 dp). Stage mode names itself to screen readers properly.

### Browser version
- **Volume like the app:** 1 to 100% on the same loudness scale (50% as sent, +24 dB at 100%), a scale under the slider, the level in words, and a limiter in place of the old soft clip, so the boost is really louder. A saved 300% becomes 70%.
- **How it works:** a short guide under Settings, About.
- **Hold to stop** is a filled button now, not one that looks switched off.
- **On phones:** the header shows on Monitor (and anywhere while the connection needs attention), and the Stream tab is labelled "Stream" so it fits.
- Clip titles match the app.

### A new trimmer (app and browser)
- **Trim the way phones trim video.** The sound of the clip is drawn with 15 s either side and the kept part lit. Drag the handle at either end to move it, or drag the lit part to move the whole clip; tap anywhere else to bring the nearer end there.
- **Hear each cut:** letting go of an end plays a moment of sound at that edge.
- **Cuts land between words:** an end you let go settles in the nearest pause within half a second (when the session audio is saved).
- **Fine-tune:** ±1 s moves whichever end you last touched; tap Start or End under the trimmer to pick one. In the browser the ends are sliders too: arrow keys move them 1 s, Page Up and Page Down 5 s.
- Dragging an end to the side of the view widens it. **Reset** puts the clip back; nothing changes until **Save**.

### OBS plugin: update check
- **Tells you when a new version is out.** Once a day, shortly after OBS starts, the plugin asks GitHub for the newest release (nothing about the PC is sent). If it's newer, OBS offers **Download** (the Windows installer), **Skip this version** or **Later**, with the release notes under **Show Details**.
- **Never mid-show:** while streaming or recording it only leaves a note in the dock, and asks once both have stopped.
- **Tools, OBS Director** shows how the last check went, has **Check now**, and a switch to turn the daily check off.

### OBS dock
- The status line at the top uses the chat's dark colours, so there's no light strip in light OBS themes.
- The empty chat says how to write: Enter for a new line, Ctrl+Enter to send.
- Phones and browsers in Tools, OBS Director read out with the date they were allowed.

## [0.8.0] - 2026-11-27

A simpler Recordings tab, in the app and the browser version.

### Recordings, clips first
- **One screen.** Each recording is a card with its clips listed inside, so there is no second page to open and come back from. Tap a heading to open or fold it. The recording OBS is making and the two newest others start open.
- **Play from the list.** Every clip has its own Play button. While one plays, a small player shows at the bottom with its progress and Stop.
- **One sheet for a clip.** Tap a clip for Play, Trim, Note, Share (Download in the browser) and Delete.
- **Simpler trim:** Start and End, 5 seconds at a time, over the sound around the clip, with a button to hear the result.
- **Export and delete** are in each recording's ⋯ menu. In the app, tap a format to share it or the arrow to save it to the phone; in the browser, click a format to download it, or Copy.
- **Undo** after deleting a clip or a recording, for six seconds.
- **Monitor's "See all"** opens Recordings at that recording.
- Recordings without clips stay folded at the end, each with its own delete button.

### Volume (app)
- **1 to 100%, on a loudness scale.** The old slider went to 300%, but its limiter squashed the peaks so hard that 300% sounded little louder than 100%. Now each step of the slider is an even step in loudness: 50% is the mix as OBS sends it, 75% is 12 dB louder and 100% is 24 dB louder. A scale under the slider shows −40 dB, −20, As sent, +12 and +24 dB.
- **A real boost:** a new limiter brings quiet speech up by the full amount and holds peaks just under full scale, without distorting. Your saved volume carries over to the new scale.
- **Phone volume:** when the phone's own media volume is below 70%, the line under the slider says so, since nothing can be louder than that allows.

### Smooth listening on Bluetooth (app)
- **No more crackling on Bluetooth headsets.** Bluetooth takes audio in uneven bursts, and the app's small buffer kept running dry. On Bluetooth it now keeps a deeper cushion (a 400 ms buffer, starting at 120 ms and holding about 160 ms), so listening is about 150 ms further behind than on the speaker, and smooth.
- **No more clicks from keeping time, on any output.** The app used to drop a 5 ms packet when it got ahead and play one twice when it fell behind; each was a jump in the sound. Now it plays up to 0.6% faster or slower, which no one can hear, and if Wi-Fi stalls it puts the whole cushion back in one go instead of crackling at the edge.
- Packets lost on the way now play as a short gap that keeps the timing steady.

### Touch sound and vibration (app and browser)
- **A louder tap:** the tap sound is compressed and brought up to just under full scale, about 9 dB louder on average, and the Touch sound setting is now a loudness scale (25, 50, 75 and 100% play at −12, −6, −3 and 0 dB; 100% used to be 60% of the tap).
- **On the media volume:** the app plays it on the volume the volume buttons set while listening, instead of the quieter system-sounds volume.
- **Stronger vibration:** taps are now a firm pulse (18, 28 or 40 ms at strength 140, 210 or 255) instead of Android's faint built-in clicks, and every buzz is stronger and longer at each level.

### Top bar (app)
- Only Monitor has the top bar now. Recordings, Desk, Settings and Stream start straight with their title, which gives their content more room.

### OBS dock
- **No quick replies:** "Got it", "On it" and "Fixed" are gone; write a message instead.
- **Easier to read on dark screens:** white message text, light grey times and notes, lighter sender names, and bubbles with an edge so they stand out from the background.

### Floating bubble
- It's the app icon now. A small badge on its corner shows OBS is recording (red) or paused (amber), and a red ring shows a clip is running.

## [0.7.2] - 2026-11-27

Fixes from design audits of the OBS plugin, the browser version and the app.

### OBS plugin
- **No more beep:** a new message no longer plays the PC's system sound, which OBS could capture into the stream or recording. While OBS is in the background, it flashes in the taskbar instead.
- **Screen readers:** the message box has a name, each message reads as one line (who, when, what), and new messages are read out (OBS 31 and later).
- **Text size:** the chat follows the PC's text size instead of fixed pixel sizes.
- **Narrow docks:** messages rewrap to fit the dock instead of being cut off on the right, and the hint in the message box shortens to "Message" when it wouldn't fit.
- **Long sessions:** the chat keeps the last 600 lines, like the PC side, so a week-long OBS session stays light. It stays at the newest message unless you scroll up to read.
- **Quick replies** wait three seconds before they go. Click the reply again to cancel it.
- **Tools, OBS Director:** the notes are in normal text colour, easier to read in dark themes, and the window's text can now be translated like the rest of OBS.

### Browser version
- **Phone keyboard:** the page shrinks above the keyboard, so the chat box stays in sight while typing.
- **Desk tab:** the unread count turns amber when an alert is unread, and red for a severe one. Connection notes no longer count as unread.
- **Recordings without clips** are folded into one row at the end of the list.
- **Settings:** at phone width, the name field moves under its label instead of squeezing it.
- **Switches** answer a 48 px tall touch.
- **Battery:** the level meter stops drawing when no meter is on screen.

### Android app
- **Desk chat:** screen readers read out new messages while the chat is open.
- **Confirmations** use Android's own snackbar, above the tabs.
- **Tablets and unfolded phones:** Recordings shows the list and the open recording side by side.

## [0.7.1] - 2026-11-26

Fixes from a design audit and review of the Android app.

### Easier to find
- **Stream and PC details:** a link under the status chips on Monitor opens the Stream screen. Before, only tapping the first chip did.
- **Alerts on the Desk tab:** the unread count turns amber when an alert is among the unread lines, and red for a severe one. Connection notes no longer count as unread.
- **Recordings without clips** are folded into one row at the end of the list, so the ones with clips come first.
- **Settings** is shorter: Listening comes first, **Play through** shows where the sound is playing now (so the separate "Playing now" row is gone), the bubble moved to Controls and the battery warning to Alerts.
- **How it works:** a short guide on the not-connected screen and under About in Settings.

### Accessibility
- Confirmations such as "Clip saved" are now read out by screen readers.
- Every button, switch and link is at least 48 dp: the round icons at the top, a clip's + and Delete, the voice button, the switches, and Revert and Save when adjusting a clip.
- "Volume" no longer breaks across two lines with large text, and the Listen caption shows just the output, so it isn't cut off.
- PCs in the connect pop-up are announced as buttons.

### Android
- **Desk chat and the keyboard:** the message box now moves up above the keyboard, so you can see what you type. Before, the keyboard covered it.
- **Back:** the usual Android way, with the back-to-home preview. From Desk, Recordings or Settings, Back goes to Monitor; from Monitor, it leaves the app while listening and recording carry on, with the bubble and notification to come back. The triple-Back exit is gone; **Close OBS Director** on the app icon's long-press still closes it.
- **Tablets, unfolded phones and landscape:** the tabs move to a rail down the side.
- **Not connected:** the screen matches the rest of the app.
- **Battery:** the level meter stops drawing once listening is off and the bars have fallen.

## [0.7.0] - 2026-11-26

The desk is now a group chat, everywhere.

### Desk chat
- **Group chat:** the OBS dock, every phone and every browser see every message.
- **Layout:** like WhatsApp. Others on the left with their names in colour, your own messages on the right in green, and day separators.
- **Ticks:** a clock while sending, grey ticks once OBS has the message, blue once the desk has seen it. A message that didn't go shows in red; tap to try again.
- **Typing:** Enter starts a new line, and Ctrl+Enter or the send button sends. Messages go up to 1000 characters.
- **Android app:** a Desk tab of its own, with an unread count, and notifications that open the chat. The tabs step aside while the keyboard is up. The desk card is gone from Monitor.
- **Browser version:** a Desk tab of its own, with an unread count.
- **OBS dock:** rebuilt as the same chat, with "Got it", "On it" and "Fixed" quick replies. Connections and recording events show as small notes. A phone or browser that connects later gets the conversation so far.

### Alerts live in the chat
- Alerts no longer sit as banners on top of the screens. Each one sends a notification, vibrates, and shows up in the Desk chat as a centred card (red for a severe one) with its action, **Start recording** or **Tell the desk**.
- Tapping an alert notification opens the chat. Connection lost and reconnected show there too. The phone's low-battery warning is now an alert like the others.

### Touch sound and vibration
- **Touch sound:** a tap sound on every button, tile, row, switch and tab, with its volume under Settings, Controls (Off, 25, 50, 75 or 100%). It's one clean tap cut from the supplied recording, which has ten. The app stays quiet while the phone is on silent or vibrate. The browser version plays it too, from the plugin.
- **Vibration:** a new strength setting (Off, Light, Medium or Strong) under Controls, for taps, clips, alerts and messages. Picking one buzzes so you can feel it. The browser version vibrates on phones whose browser can.
- **Design constants:** both are now design tokens (`FeedbackTokens` in the app's theme), and are written up with the colours, type and sizes in [docs/DESIGN.md](docs/DESIGN.md).

### Android app
- **Stage mode:** comedy and tragedy masks replace the moon, which looked like a dark-mode switch. This applies to the top bar, the long-press shortcut and the browser version.
- **Sound on every output:** the mix now plays on Bluetooth, USB sound cards and headsets that stayed silent before. Android only starts an ordinary audio track once its buffer has been filled, and the app's 200 ms buffer was never filled; it now uses a small buffer, starts at 20 ms, and remakes a track that doesn't start.
- **Play through:** a new setting to pick the output (Automatic, or any connected speaker, Bluetooth, headphones, USB, HDMI or line out). When the chosen one isn't connected, the mix plays automatically until it is. **Playing now** shows where it actually goes, and **Play a test sound** checks the output without OBS.
- **Delete recordings:** delete one recording from its page, or all of them from the end of the Recordings list or from Settings. Their clips, notes and saved audio go too; the files on the PC aren't touched.
- **Floating bubble:** works like other floating bubbles. Tap it to open the app, drag it anywhere and it settles against the side, or drop it on the ✕ to put it away.
- **Nothing jumps:** one fixed line under the Clip button replaces "Cancel this clip", the saved message and "see all". The note opens in a sheet over the screen. Pause and Hold to stop are the same size. The three status chips, the volume caption and the Wi-Fi line are always there. The undo bar floats over the list.

### Browser version
- Delete one recording, or all of them, from the Recordings pages.
- The same fixed line under the Clip button (the note fits in it), an always-visible volume caption, and a floating undo bar.

## [0.6.1] - 2026-11-25

Fixes from the design audit of the browser version.

### Browser version
- Screen readers hear each alert once: banners that are already showing are kept, the "lost … ago" seconds tick visibly only, and the disk alert's hours update in place.
- Card titles are headings, so screen reader users can jump between sections.
- Text fields show the same 2 px focus ring as everything else; the desk placeholder is easier to read.
- Hold to stop works by touch: a press doesn't turn into a scroll or open the long-press menu.
- The Listen and Live picture switches have a 44 px touch target.
- Meters stop redrawing when nothing moves; the last hard-coded colours, text selection, the caret and the scrollbar come from the theme; icons instead of text symbols.

## [0.6.0] - 2026-11-24

OBS Director in a browser: open the address OBS shows, on any computer on the network, and do everything the phone does.

### Browser version
- Served by the plugin itself on TCP 4470; nothing to install. Works in Chrome, Edge and Firefox, on another computer or on the OBS PC.
- Pairs like a phone: OBS asks **Allow** once, then the browser connects by itself.
- **Monitor:** the recording and its timecode, the Clip button with its length inside (or press Space), Pause and Hold to stop, and listening through the computer's sound output (OBS-style meters, volume to 300% with a soft limiter, a network line). Also the live picture, chips for the stream and disk, and the desk.
- **Stream and PC:** the Stream, Computer and Network tabs.
- **Stage mode:** a black screen with the time and a big Clip button; Space clips and Esc leaves.
- **Recordings:** each clip has Play, Adjust start and end, Edit note, Download audio (WAV) and Delete with undo. Export downloads as Resolve EDL, CSV or text, or copies it. The clip list is saved next to the recording on the PC too.
- **Alerts:** silent mix, clipping, recording stopped by someone else, low disk, dropped frames, connection lost.
- **Settings:** saved in the browser.

### Plugin
- A small web server on TCP 4470: the page, and a WebSocket carrying the same messages, the mix and the live output.
- It only answers under the PC's own addresses and names, and the WebSocket only accepts its own page.
- **Tools, OBS Director** shows the browser address, and lists browsers with the phones.

### Windows installer
- The firewall option also opens TCP 4470 for the local network.

## [0.5.1] - 2026-11-23

Fixes from the design audit of 0.5.0.

### Android app
- TalkBack: the bottom tabs say which one is selected and read each name once; new alerts are announced as they appear.
- Every button is at least 48 dp tall, including those in the connect pop-up, alert banners and the Adjust panel.
- Tablets, landscape and unfolded phones keep a phone's reading width instead of stretching. Stage mode in landscape puts the Clip button beside the time.
- Recordings and their clips are lazy lists, so long histories scroll smoothly.
- The last hard-coded colours, the floating bubble's included, now come from the theme.

## [0.5.0] - 2026-11-23

A simpler, more colourful app, built around one Clip button, with clip lists saved on the PC.

### Android app
- New look: a head bar on every screen with the PC, the delay, Stage mode and the connect icon; coloured sections; Roboto throughout.
- Monitor: the Clip button sits in the Recording section and shows the clip's length while it runs. Tags and quick desk messages are gone.
- Meters read like OBS's: −60 to 0 dB, green, yellow from −20, red from −9, falling at OBS's rate, with a 20-second peak hold.
- Plays through whatever output the phone is using, Bluetooth included. Call-only Bluetooth headsets get the mix over the call channel.
- Volume up to 300%, with a soft limiter.
- Recordings: one row per recording; inside, each clip has a **+** with Play, Adjust, Note, Share audio and Delete (with undo). Export lives inside the recording.
- Stream screen with Stream, Computer and Network tabs, opened from the Stream chip on Monitor.
- Stage mode: black and dim, with the time, the meter and a big Clip button.
- Floating bubble over other apps, with the time and the Clip button.
- Long-press the app icon for Start clip, Stage mode and Close OBS Director. Back three times closes the app.
- Warnings when the phone's battery runs low, and a Wi-Fi quality line under the meter.
- Settings is one list in coloured groups, with choices in a sheet from the bottom.

### Plugin
- New `clips.write` command: saves each recording's clip list as an EDL and a CSV next to the recording, only for recordings OBS made while the plugin was running.

## [0.4.1] - 2026-11-22

### Windows installer
- A ticked **Allow phones on this network through Windows Firewall** option. It adds the plugin's rules for local networks only, and removes any rule Windows made that blocks OBS: those beat every allow rule and stopped phones connecting.

### Android app
- The PC list is fresh every time: only PCs that answer the scan, each with a yellow dot meaning ready to connect. No more "last used" entry.
- When a PC can't be reached, the app says why: the PC didn't answer (Windows Firewall), OBS isn't accepting phones (plugin not running), OBS didn't reply, or the phone is on another network.

## [0.4.0] - 2026-11-22

No more PIN: tap your PC to connect, and allow the phone once in OBS. The installer now opens the firewall and is ready for code signing.

### Connecting
- Tap a PC in the list to connect. There's no PIN. The first time, OBS asks **Allow "phone" to connect?**; once allowed, the phone connects with a tap and OBS doesn't ask again. Tools, OBS Director lists the allowed phones and can remove them.
- After **Deny** or no answer, that address waits before it can ask again, and only three questions can be open at once.
- The app shows each PC's name with its IP. A PC typed in by address is asked for its name, and **Search** gets answers at once instead of waiting for the next beacon.
- A PC on two networks (for example Wi-Fi and Ethernet) is listed once. The app and OBS now show the same address: the one the phone can reach.
- Monitor offers **Connect to <your PC>** in one tap when the app isn't connected.
- "Couldn't reach the PC" now says what to check.
- Protocol version 2. An app and a plugin from different releases can't pair: install both from the same release.

### Windows installer
- Opens TCP 4466 and 4468 and UDP 4467 in Windows Firewall for the local network only, so phones aren't blocked; removes the rules on uninstall.
- An icon, full version and publisher details, and **Start OBS Studio** on the last page.
- Code signing with Azure Artifact Signing for the plugin, the installer and its uninstaller, switched on by six repository secrets (docs/RELEASING.md). The release notes say whether a release is signed.

## [0.3.0] - 2026-11-22

Connecting is now one tap, Settings is split into pages, and the plugin shows one address.

### Android app
- Connect from the new connect icon in the top bar. A pop-up lists the PCs found on the network, with **Search** to look again, a way to type the IP address, and the PIN. It closes once connected, and opens by itself the first time.
- When not connected, Monitor shows a short card with a Connect button instead of a long form.
- Settings is a short menu of pages: Connection, Listening, Saved audio, Clips and export, Alerts, Live picture, Controls and display, and Updates and about. Each shows what's set at a glance; the Back button returns to the menu.
- This phone's name in OBS can now be changed in Settings, Connection.
- Settings shows the plugin's version next to the app's, and says if they don't match.

### Plugin
- Tools, OBS Director shows one address: the PC's main network address. Virtual adapters (Hyper-V, WSL, VPNs, virtual machines) are no longer listed.

### Releases
- The release workflow waits up to 2 minutes for GitHub to report the new release as latest, instead of failing after 5 seconds.
- The app and the plugin always share one version number, set once in `buildspec.json`.

## [0.2.0] - 2026-11-22

The plugin is now Windows only and installs with a setup program, in the plugin layout OBS Studio 33 introduced.

### Security
- Plugin: wrong PINs are slowed down per device (three free tries, then 2 s doubling up to 5 minutes), unpaired connections are capped at eight, and the PIN is compared in constant time.
- Plugin: the status sends the recording's file name only, never its full path, and never falls back to an output URL.
- Plugin: messages and device names from phones are shown in the dock as plain text.

### Plugin
- Windows only: the macOS and Ubuntu builds are removed.
- The plugin now ships as a Windows installer, `OBS-Director-<version>-Windows-Setup.exe`. It installs to OBS Studio 33's plugin layout (`C:\ProgramData\obs-studio\plugins\obs-director`), removes copies from legacy locations that OBS 34 will stop loading, and checks that OBS 33 or later is installed.
- Needs OBS Studio 33 or later.

### Docs
- Step-by-step setup in the README, including firewall and troubleshooting; release and signing notes moved to docs/RELEASING.md; SECURITY.md added.

## [0.1.0] - 2026-11-22

First release of the plugin and the Android app.

### Plugin
- Control channel on TCP 4466 with PIN pairing; the PIN is shown and can be changed under Tools, OBS Director.
- Discovery beacon on UDP 4467.
- Status four times a second: recording (file, position, size, disk space), stream (duration, bitrate, dropped frames), PC (CPU, frame rate, render and encoder lag), scene.
- Start, stop, pause and resume recording; end the stream.
- Program mix to each listening device as 48 kHz stereo PCM over UDP, stamped with the recording's file time.
- Live output as 640×360 H.264 at about 24 fps on TCP 4468, running only while a device watches.
- Chapter markers in Hybrid MP4 recordings when a clip starts.
- Volunteer dock: who is connected and listening, messages with Got it / On it / Fixed, activity feed.

### Android app
- Connect: PCs found on the network or typed in, PIN, device name.
- Monitor: recording file and timecode, clips along the file, hold to stop, pause; live output (off by default, stops with the screen); mix meters and listening; stream health by the minute; desk messages.
- Clips: one-button clips starting 1 minute before the tap, tags, typed or spoken notes, adjust on a waveform with nudges, play, share clip audio.
- Session audio saved on the phone as AAC 128 kb/s, lined up with the recording.
- Export as Resolve marker EDL, CSV or text: copy, share or save.
- Alerts: silent mix, clipping, recording stopped by someone else, disk nearly full, dropped frames, connection lost.
- Keeps playing with the screen off; clip controls in the notification.
- Auto-ends a running clip and reconnects when the network drops.
- In-app updates: checks this repository's releases each time the app opens, asks once with Update and Ignore, downloads with a percentage and hands the new version to Android's installer, keeping clips and settings. Settings, About has Check for updates and the release page.

### Releases
- Every push to `main` publishes release `v<version>` with the plugin for Windows, macOS and Ubuntu and `OBS-Director-<version>.apk`, marked latest. Releases are signed with the app's permanent key only.

### Known limits
- The browser version (WebRTC and WebSocket modes) is not built yet; the app uses Direct UDP.
- Audio missing from the phone's copy during a Wi-Fi drop is not yet refilled from the PC.

[Unreleased]: https://github.com/SharpTalons/OBS-Director/compare/v0.11.2...HEAD
[0.11.2]: https://github.com/SharpTalons/OBS-Director/compare/v0.11.1...v0.11.2
[0.11.1]: https://github.com/SharpTalons/OBS-Director/compare/v0.11.0...v0.11.1
[0.11.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.10.0...v0.11.0
[0.10.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.9.3...v0.10.0
[0.9.3]: https://github.com/SharpTalons/OBS-Director/compare/v0.9.2...v0.9.3
[0.9.2]: https://github.com/SharpTalons/OBS-Director/compare/v0.9.1...v0.9.2
[0.9.1]: https://github.com/SharpTalons/OBS-Director/compare/v0.9.0...v0.9.1
[0.6.1]: https://github.com/SharpTalons/OBS-Director/compare/v0.6.0...v0.6.1
[0.6.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.5.1...v0.6.0
[0.5.1]: https://github.com/SharpTalons/OBS-Director/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.4.1...v0.5.0
[0.4.1]: https://github.com/SharpTalons/OBS-Director/compare/v0.4.0...v0.4.1
[0.4.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/SharpTalons/OBS-Director/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/SharpTalons/OBS-Director/releases/tag/v0.1.0
