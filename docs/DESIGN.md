# OBS Director design constants

These are the fixed values the Android app, the browser version and the OBS dock share. In code they live in:

- **Android app:** [android/app/src/main/java/dev/sharptalons/obsdirector/ui/Theme.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/ui/Theme.kt) (`T`, `Tints`, `MeterColors`, `Stage`, `Type`, `FeedbackTokens`)
- **Browser version:** the CSS variables at the top of [src/web/app.css](../src/web/app.css), and `feedback` in [src/web/app.js](../src/web/app.js)
- **OBS dock:** [src/desk-dock.cpp](../src/desk-dock.cpp) (the chat's own colours, the same in every OBS theme)

When one changes, change it in each place and here.

## Colour

The app is dark only, on a true-black ground. It's used in dim rooms beside a stage.

**One accent colour.** Blue is for actions (filled buttons, links, a switch that is on, the next step). Red is only for recording: the recording itself, Clip, Stop and Delete. Amber and green are status, shown only when something needs a look; a figure that's fine stays white or grey.

**Fewer boxes.** Screens sit on the ground, with sections split by a thin `rule` line rather than drawn as cards. Cards are kept for things that float: sheets, dialogs, the player bar and the one-time tips.

**Less helper text.** Explanations that used to sit on the screens are in the first-run tips on Monitor (Settings, Help and about, brings them back), behind a small ⓘ, or behind **Help** on the connect screen. A line of text on a screen is there because it changes what you do now.

| Token | Value | Use |
| --- | --- | --- |
| ground | `#000000` | Screen background (true black) |
| surface | `#111113` | Sheets, dialogs, the message bar |
| surface-2 | `#18181B` | Tab strips, round icon buttons |
| sunken | `#0C0C0E` | Fields, a recording's clips |
| raised / control fill | `#222226` | Secondary fills, round buttons, the selected tab |
| control / line-strong | `#333338` | Strong lines, a switch that is off |
| rule | `#1F1F23` | Dividers between sections and rows |
| text | `#FFFFFF` | Primary text |
| text-2 | `#C9CBD0` | Secondary text |
| muted | `#A6A8AE` | Captions; at least 4.5:1 on every surface |
| blue | `#2B66B0` | Filled buttons (white text 5.8:1), a switch that is on |
| blue-ink / accent | `#7FB0EC` | Blue text, links, focus rings, seen ticks |
| positive | `#4CC38A` | Connected, good |
| negative / rec | `#FF5C76` | Recording, Clip, destructive |
| warning | `#F2C46B` | Warnings |
| on-badge | `#0B1A12` | Dark text on a green, amber or red badge |

**Tints** come in pairs: a dark `bg` with a light `ink` for text and icons on it.

| Tint | bg | ink | Means |
| --- | --- | --- | --- |
| rec | `#3A1B22` | `#FF8A9C` | Recording, clips, live, severe alerts |
| ok | `#183327` | `#6EDDA8` | Good status, connection, clean sound from OBS |
| blue | `#172A40` | `#7FB0EC` | Play, info, bitrate |
| teal | `#14303A` | `#5FD4E8` | Listening, adjust |
| amber | `#33291A` | `#F2C46B` | Warnings, notes, controls, alerts |
| orange | `#3A2614` | `#F7A35C` | Alert settings |
| purple | `#2A2340` | `#B9A2FF` | Disk, audio on the phone, share |

**Desk chat**, like a messaging app:

| Token | Value |
| --- | --- |
| Your own bubbles | `#173A63` (the app's blue), with their time and ticks in `#A9C6EA` |
| Other people's bubbles | `#1C1C20` |
| Sender names | The desk in blue ink; other senders keep one colour each from the tint inks |

**Meters** use OBS's own colours:

| Zone | Lit | Unlit |
| --- | --- | --- |
| Green, to −20 dB | `#4CFF4C` | `#1F4A1F` |
| Yellow, to −9 dB | `#FFFF4C` | `#4A4A1F` |
| Red, above −9 dB | `#FF4C4C` | `#4A1F1F` |

- **Scale:** −60 to 0 dB.
- **Fall:** 23.53 dB a second.
- **Peak hold:** 20 s.

**Stage mode** is black (`#000000`), with dimmed versions of the colours above. Time `#E2E3E6`, text `#D4D5D8`, clip `#5A1E28`. The idle Clip button has a 3 dp outline in `#A33A4D`, so it's plain to see in a dark room; the meter is 10 dp tall in brighter dimmed colours (`#3E9E4C`, `#B0AD3A`, `#B03A4A` on `#1C1C1C`; 90% opacity in the browser). No sentence under it.

## Type

- **Font:** Roboto, in regular, medium and bold, with tabular figures for every time and number.
- **Sizes:**

| Style | Size |
| --- | --- |
| Screen titles | 24 sp |
| Card titles, sheet titles | 18 sp |
| Row labels, large body | 16 sp |
| Body | 14 sp |
| Captions, figure labels | 12 sp |
| Meter numbers, chat times | 11 sp |

That is the whole scale, in the app and the browser version (px there); only the timecode and Stage mode go larger. Section labels (the day over clips, the groups in Settings) are 14, grey and in sentence case, never in capitals or spaced out.
| Timecode | 48 sp on Monitor (40–56 px in the browser), 72 sp in Stage mode |

## Size and shape

- **Touch targets:** at least 48 dp, everywhere. Buttons are 48 dp tall, round icon buttons 48 dp across; switches are 52×30 with a 48 dp touch area.
- **Navigation:** Material 3's own navigation bar along the bottom on phones, and its navigation rail down the side when the window is 600 dp wide or more. The selected item gets a neutral pill (`raised`), not a colour. Content keeps a 640 dp reading width. The browser version keeps its tabs at the bottom on a phone and a sidebar on a computer.
- **Controls:** Material 3's own switch, filled and outlined buttons, in the app's colours. Each one plays the touch sound and tick through `rememberTapSource()`, since Material's components draw their own ripple.
- **Colour is for status, data and the one main action, never for chrome.** Navigation, section labels, row icons, setting values, tabs and secondary buttons are grey or white: row icons are plain grey (no tinted square), the selected tab sits on the neutral `raised` fill, and the clip and player sheets' Edit, Note and tags, Share and Export are one neutral set under the blue Play (Stop and Delete stay red).
- **Figures that judge their value** (congestion, dropped frames, disk left, the network, processor) sit on the ground split by `rule` lines, and only a value that needs a look (amber) or action (red) takes colour, on the figure alone; a fine value stays white. **Live for** is white. **Dropped frames** turn amber from 1% of all frames, or when the last minute crossed the alert level in Settings, not at the first one. On Monitor the same figures are one plain row of numbers under the recording ("● Live 1:02:14 · 0.1% dropped · Disk 6 h · CPU 18%"): white while fine, amber only when not, and the whole row opens Stream and PC. Without a connection the row goes grey and the recording row says **Offline** with what it last saw.
- **ⓘ buttons** stand in for explaining paragraphs (the dropped-frames chart, render and encoder lag, what Network measures). The chart's bars are grey, amber over the alert level; an empty chart is just its flat line.
- **Hold to act:** Stop (a 72 dp red button on Monitor; there is no Pause, only Resume when OBS was paused at the PC) and ending the stream act on a hold. A tap says how long to hold in a snackbar, and the tips say it once; after a stop the row shows **Stopping…**, then the length and the file name. **Hold to end the stream** sits at the bottom of Stream and PC, well away from the tabs.
- **Unread badge on Desk:** green with the count; amber when an alert is unread, red for a severe one. The same in the app and the browser version. Connection notes don't count.
- **Confirmations:** a snackbar at the bottom, above the tabs (Android's own in the app; `role="status"` in the browser version, which now also sits at the bottom). Errors say what went wrong and what to do, never a code.
- **Smallest text:** 11 px (sp), including the meter's numbers.
- **OBS dock text** follows the PC's text size: the body is OBS's own font size, names 92% of it, notes 85%, times 78%.
- **OBS dock colours**, for dark screens: background `#0B141A`; others' bubbles `#2B3B45` edged `#3D4E59`; your own `#005C4B` edged `#0A7A63`; message text white (at least 6.5:1); times and notes `#C9D3D8` (at least 5.5:1); sender names from a light set, each at least 6:1 on its bubble.
- **Top bar:** only on Monitor. Recordings, Desk, Settings and Stream start with their own title; while the connection is lost or connecting they show a slim amber line at the top instead. The browser version does the same at phone width.
- **Volume:** 1–100% on a loudness scale (`Loudness` in the app): 1% is −40 dB, 25% −20 dB, 50% the mix as sent, 75% +12 dB, 100% +24 dB. The same in the browser version. The scale shows under the slider, and the line under it says the level in words ("About twice as loud (+12 dB)"); above 50% the slider and that line turn amber, and in the app the line says when the phone's own media volume is below 70%. The boost goes through a limiter: in the app 98% ceiling and 100 ms release, in the browser a Web Audio compressor at −0.5 dB, ratio 20, 1 ms attack and 100 ms release.
- **Rounding:**

| Element | Radius |
| --- | --- |
| Cards (sheets, tips) | 16–20 dp |
| Buttons, the message box and the chat send button | Fully round |
| Tiles | 10–14 dp |
| Chat bubbles | 14 dp, with 4 dp on the corner nearest the sender |

- **Spacing:** 16 dp page margins; sections 18 dp above and below their rule; 8–10 dp inside groups.
- **Fixed slots:** controls that come and go (the status line under the Clip button, chips, captions) have a fixed place and height, so nothing else moves.

## Recordings

Two tabs, the same in the app and the browser version: **Clips** (made on the phone or browser) and **OBS** (recordings kept on the PC), each with its count in a small badge. A tap on any row opens it; only its round button plays (or saves), so nothing lowers the live mix by accident. Rows sit on the ground with `rule` lines between them, and end with their length, not a ›. A row says its state in words only when it's an exception; colour only backs the words up. Red is kept for recording now, Stop and Delete.

- **A clip row:** its Play button (48, round), then two lines: the note as the title (15, medium), or "Clip 4" when it has none; under it "Clip 4 · 19:02:11 #prayer" (12, muted), with an exception after it in colour: "OBS recording now" (rec), "not in an OBS recording" (amber), "Clean sound from OBS" (green). The length is on the right (mono 14). The PC and the OBS recording's name are on the clip's sheet. Times are 24-hour everywhere. Clips are under a day heading, newest first. The row turns blue while it plays.
- **An OBS recording row:** its round button in the app (play once its sound is here, ⬇ save, a progress ring with × while saving, ↻ try again, or a red dot while OBS records it; a film icon in the browser, where the row itself opens), then "Yesterday · 19:02" as the title (15, medium), the file name small under it (12, muted), and where its sound is ("On this phone", "On the PC", "Saving 42%"; red for "Recording now", amber when it didn't save). The length is on the right. A recording with clips has a grey "N clips" button (48 tall, 32 pill) that shows them underneath on the sunken fill. One list, newest first, with no day headings: the day is in each title. **Auto-save to this phone** (or browser) is one compact switch row at the top.
- **A recording's sheet:** "Yesterday · 19:02", the file name small, "length · clips", and its state (with the AAC's size once it's here); Play or Save to this phone (the one blue button); Share or Download the sound; then the clip list for the editor: a **Clip list format** picker (DaVinci Resolve, Spreadsheet or Plain list; Export as in Settings is the default) and one **Export clip list** button, with Share (Copy in the browser) beside it; **Remove from this list** (Undo; asks first when its sound is saved here, as that goes too; the recording stays on the PC).
- **Monitor:** the OBS recording (its state pill above a 48 sp timecode, the file or next name, a 72 dp red hold-to-Stop, Resume only when OBS was paused at the PC; Start is a red dot on white), then the one row of figures, then listening (the meter, volume, and a line only when the phone's volume is low, the mix is boosted or the Wi-Fi isn't good), then the two latest clips with Play. **Start clip is pinned at the bottom** of Monitor, above the tabs, with its status line above it ("Recording Clip 3 from 19:02:11 · Cancel", "Clip saved · Add note"), so the main action of a show never scrolls away and never moves. The live picture and this phone's storage are in Settings. Until "Got it", a **Tips** card at the top says what the screens used to: hold Stop, what Start clip records, Back twice, and where clips are.
- **One sheet** for a clip: its name and "length · time · day", then the PC and OBS recording small; Play (the one blue button), then in the app the sound box when there is something to say (dropouts, where the sound comes from; **Repair** and **Sync it** as outline buttons, only when they can act; nothing for a clean clip with no OBS recording), then **one row of icon buttons**: Edit, Note, Share, Export (a 44 round neutral icon over its word), then Delete clip. Edit opens the clip editor over the sheet; closing it comes back to the sheet.
- **The clip editor** is a page of its own, over everything, so the sound gets the room, the same in the app and the browser version. Its rules are in [android/app/src/main/java/dev/sharptalons/obsdirector/audio/Trim.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/audio/Trim.kt), and `Trim` in the browser.
  - **Opening it** stops whatever was playing and turns listening off until it's switched on again.
  - **Top bar:** × Close, "Edit clip" over the clip's name, ↺ **Undo all changes** (an icon, lit once something changed), and **Save** (blue, 44 high, lit only once something changed). Back or × with changes asks "Discard your changes?" with Discard (red) and Keep editing. Share and Export are on the clip's sheet, not here.
  - **Length row:** "Length" (12, muted) over the length in timecode figures (28), with "was 1:40" (12, muted) beside it once changed. On the right, one `raised` pill: zoom out, how much the view shows, zoom in (48 round each).
  - **The sound** takes the height that's left, at least 140, with 14 corners. It shows the clip with 15 s either side, the kept part on the teal tint with its bars in teal ink. Each end has a handle: a 2 wide line and a fully round 16×44 grip with two ridges, white for the end touched last. While an end is dragged, its time sits in a white bubble at the top of the sound (the whole clip shows "0:45 from 19:02:10"). Until the first change, a 12 muted line at the top says how it works ("Drag an end · it settles in a pause"). Under it is a 24-high time strip, with a tick every step and a time under every other one, and a white playhead (a line, a triangle on top, a knob on the strip).
  - **Gestures:** tap anywhere, or drag along the strip, to place the playhead; while playing, the sound follows it. Drag an end, or the lit part to move the whole clip. Pinch with two fingers to zoom round them (4 s at the closest); a second finger undoes what the first had moved. In the browser a trackpad pinch (or Ctrl and the wheel) zooms too, and with the sound focused the arrow keys move the playhead 1 s (Shift 5 s) and Space plays. Letting go of an end settles it in the quietest 100 ms within 0.5 s if that is under 60% of the level where it was let go, gives one tap of vibration, and plays 2 s at that edge.
  - **Playing** runs across the clip with its margins and whatever is on screen. The view pages along to keep the playhead in sight.
  - **Below the sound:** "Playhead 19:02:14" (mono 14, text-2), then a transport: go to the start, back 5 s, a 64 round Play/Pause in blue, forward 5 s, and go to 3 s before the end. Then one line for each end, Start over End (on `raised` for the end touched last): "Start" or "End" (12, muted) over its time (mono 16, medium), with its three 48-high pills right beside it on `sunken`: **−0.5**, **Here** (to the playhead; also vibrates once) and **+0.5**. Each button moves only its own end, so there's no selected end to keep track of. The minimum clip is 1 s.
- **Settings** is a short list of groups, each a row with what it holds now, opening its own screen with a back arrow: Connection; Listening and picture (with the live picture, which stops when you leave); Clips and playback; Recording and stream; Alerts; This phone (its storage first); Help and about (how it works, show the tips again, the log, the version). **Lower the mix while playing** is three choices, 80%, 90% and 100% (silent), not a slider. The Settings tab always opens the list.
- **Connecting:** the title, the address, one line ("Tap a PC. The first time, press Allow in OBS on it."), the PCs; what to check when none shows, and where the phone's name comes from, are behind **Help**. A PC found by the scan has a blue dot.
- **At the bottom**, floating so the list never moves, is Undo after a delete or a removal (6 s).
- **The player bar** sits above the tabs on every screen while something plays. It has a 3-high progress line along its top (blue on the control fill), then the name (14, medium) over "Live mix lowered 80% · 0:12 / 0:45" (or "Paused · …"), a 48 round blue Play/Pause, and a 48 × that stops. A tap anywhere else on the bar opens the full player.
- **The full player** is a sheet with the name (18, medium) and "start time · day". The sound is 112 high with 14 corners: rounded bars, those already played in blue ink, the rest grey, and a white playhead with a knob at its foot. Tap or drag anywhere on it to move; while dragging, the knob grows and the time sits in a white bubble over it, and the sound moves there on release. An AAC file has no waveform, so it gets a rounded 8-high bar with the same playhead. Under it the time gone in timecode figures (34; blue while dragging) and "−0:33 left" (mono 14). Then back 5 s and forward 5 s (56 round, on `raised`) round a 72 round blue Play/Pause. A `sunken` line with a speaker icon says how the live mix is set. Last, one row of 48-high pills with an icon beside the name: Edit (opens the editor) and Share for a clip, Share for an AAC file, all neutral, and Stop (red).

## Floating bubble

- **The app icon**, 56 dp, cut to a circle: the launcher icon's foreground on its own `#121214` background, with a 1 dp `#2A2A30` edge.
- **Clip recording:** a 3 dp red ring round it and a 16 dp red record badge on its top right corner, with a 2 dp ground-coloured edge. Nothing else shows it: OBS recording on its own leaves the icon plain.

## Touch sound

- **The sound:** one tap, cut from the supplied recording of a touchscreen tap.
  - **The recording:** 2.59 s, 48 kHz mono, containing ten taps at 0.04, 0.30, 0.60, 0.87, 1.20, 1.44, 1.71, 1.98, 2.18 and 2.44 s.
  - **The tap used:** the one at **0.60 s**. It is strong and clean, and fades out within 31 ms. The one at 1.20 s rings for 250 ms, and the ones at 0.30 and 1.98 s are faint.
  - **Cut:** 0.595 s to 0.655 s, so **60 ms**, with a 15 ms fade-out.
  - **Made louder (0.8.0):** compressed (tanh, drive 4) so its body is fuller, then brought up to **−0.5 dBFS** peak. Its average level went from −22 to **−13 dBFS**, about 9 dB louder. 16-bit mono WAV at 48 kHz.
  - **Files:** [android/app/src/main/res/raw/touch_tap.wav](../android/app/src/main/res/raw/touch_tap.wav), and the same file as [src/web/tap.wav](../src/web/tap.wav), which the plugin serves to the browser version as tap.wav.
- **When it plays:** on the release of a press on any button, tile, row, switch or tab, and when a hold completes.
  - **App:** through the app's own tap indication, set once in `DirectorTheme`.
  - **Browser version:** on any button, switch, tab, link or menu.
- **Volume:** Settings, This phone, **Touch sound**, on a loudness scale (`FeedbackTokens.tapGain`):

| Setting | Off | 25% | 50% (default) | 75% | 100% |
| --- | --- | --- | --- | --- | --- |
| Level | silent | −12 dB | −6 dB | −3 dB | 0 dB, full |

- **Which volume:** the app plays it on the **media** volume, the one the volume buttons set while you listen, not the quieter system-sounds volume. Up to 3 taps can overlap (`TAP_STREAMS`).
- **Silent phone:** the app plays no tap sound while the phone is on silent or vibrate, as Android's own touch sounds don't.
- **OBS dock:** never makes a sound, since OBS may be capturing the PC's audio. A new message while OBS is in the background flashes OBS in the taskbar instead.

## Vibration

Settings, This phone, **Vibration** sets the strength: Off, Light, Medium (default) or Strong. Choosing one plays a preview. Android's built-in "click" effects are too faint on many phones, so the app sets each pulse's length and, where the phone can vary it, its strength.

| | Light | Medium | Strong |
| --- | --- | --- | --- |
| Tap (one pulse) | 18 ms at 140 | 28 ms at 210 | 40 ms at 255 |
| Buzz strength (amplitude, 1–255) | 140 | 210 | 255 |
| Buzz length (all phones) | ×0.8 | ×1.2 | ×1.6 |
| Browser tap (`navigator.vibrate`, length only) | 18 ms | 28 ms | 40 ms |

The patterns below are off/on pairs in milliseconds, starting with a pause, before the length scale. The browser version scales the "on" parts the same way.

| Moment | Pattern |
| --- | --- |
| A clip starts | `0, 30` |
| A clip is saved | `0, 30, 70, 30` |
| A message in the desk chat | `0, 60, 80, 60` |
| An alert | `0, 300, 120, 300` |
| A severe alert (recording stopped by someone else, disk nearly full, battery at 5%) | `0, 400, 150, 400, 150, 400` |
| The connection to the PC drops | `0, 300, 120, 300` |
| Preview in Settings | `0, 60, 90, 60` |

## Alerts

- **Where they go:** alerts don't sit on top of the screens. Each one sends a notification and vibrates.
- **In the chat:** each also shows up as a centred card in the Desk chat, amber or red for a severe one.
  - The card keeps its action, **Start recording** or **Tell the desk**.
  - Cards stay on that device; they aren't sent to the group.
  - Tapping an alert notification opens the chat.
- **Connection notes:** losing the connection is an alert card. Reconnecting adds a small centred note.
