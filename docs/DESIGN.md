# OBS Director design constants

These are the fixed values the Android app, the browser version and the OBS dock share. In code they live in:

- **Android app:** [android/app/src/main/java/dev/sharptalons/obsdirector/ui/Theme.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/ui/Theme.kt) (`T`, `Tints`, `MeterColors`, `Stage`, `Type`, `FeedbackTokens`)
- **Browser version:** the CSS variables at the top of [src/web/app.css](../src/web/app.css), and `feedback` in [src/web/app.js](../src/web/app.js)
- **OBS dock:** [src/desk-dock.cpp](../src/desk-dock.cpp) (the chat's own colours, the same in every OBS theme)

When one changes, change it in each place and here.

## Colour

The app is dark only. It's used in dim rooms beside a stage.

### The Android app: Material You (from 0.16.0)

Since 0.16.0 the Android app follows Material You (Material 3): the dark scheme made from one fixed seed blue, not the phone's wallpaper, so it looks the same on every phone. The OBS meter colours below are kept as they are. Since 0.17 the browser version uses the same scheme and Roboto Flex (the plugin serves the font files), except on Apple devices, where it shows Liquid Glass (below). The OBS dock still uses the colours in the next table.

| Role | Value | Use |
| --- | --- | --- |
| surface (ground) | `#111318` | Screen background |
| surfaceContainerLow (sunken) | `#191C20` | Fields |
| surfaceContainer (surface) | `#1D2024` | Cards, groups, the navigation bar |
| surfaceContainerHigh | `#282A2F` | Search pills, the other side's chat bubbles |
| surfaceContainerHighest (raised) | `#33353A` | Tracks, a disabled Clip button |
| onSurface (text) | `#E2E2E9` | Primary text |
| onSurfaceVariant (text-2) | `#C4C6D0` | Secondary text, icons |
| outline / outlineVariant | `#8E9099` / `#44474E` | Outlined chips and buttons / hairlines |
| primary / onPrimary | `#A6C8FF` / `#00315F` | The one main action, a switch that's on, group labels, links |
| primaryContainer / on | `#004787` / `#D5E3FF` | The Clip button, the playing row, your chat bubbles, the connected card (a running clip's End is the brighter `primary`, with the scissors) |
| secondaryContainer / on | `#3C4758` / `#D8E3F8` | Selected tab and navigation pill, row icons, a chosen chip |
| tertiaryContainer / on | `#573E5F` / `#F8D8FE` | Tag labels, the "Choppy" badge |
| errorContainer / on | `#93000A` / `#FFDAD6` | The recording alone: recording now, its Stop, and severe alerts |
| error (negative) | `#FFB4AB` | Destructive text |

- **Shapes:** cards and groups 24–28 dp; buttons and chips fully round or 18–20 dp; the player's artwork and the Recordings play buttons are a scalloped "cookie"; transport keys are a connected group with a large squircle in the middle.
- **Big type:** each screen starts with its title at 36 sp regular, as Material's large top bar does.
- **New pieces:** a floating **Clip** button at the bottom right of Monitor; a 56 dp search pill with a voice button on Recordings and Settings; filter chips (All, Starred, each tag, Has a note); a wavy progress line in the player; a floating toolbar in the clip editor; a connection card at the top of Settings.
- **Connecting:** the Connect to OBS dialog has a 64 dp cookie with Wi-Fi, the title in display 28, "PCs on this network" with a Search again pill, and the PCs as a 24-corner group: each a 48 cookie toned by its state (primary container when connected, amber while connecting, red when it failed) over its name, address (mono) and state in words. Typing an address is a pill field with a squircle Connect key. Without a connection, a tinted pill above the screen says "Not connected to OBS" with a **Connect** button.
- **Note and tags:** the note is a pill field with the microphone inside it; tags are chips under a "Tags" label; a new tag is a pill field with **Add**; Cancel and Save are two joined 56-high buttons.
- **Stream and PC** uses a pill tab row and 24-corner groups; **Stage mode** stays black and dim, with its status and Exit as pills and a Clip key with a scissors icon and the next clip's name ("Clip 8"); under the time and meter, a 20 sp line says what just happened ("Clip 7 saved, 0:48 · note it later in Recordings"). The time and the running length shrink to fit on one line when the phone's text is large, and the Clip key grows from 180 dp instead of cutting its words.

### Browser version on Apple devices: Liquid Glass

On an iPhone, iPad or Mac (told apart by the browser's user agent), the browser version adds the `glass` class to the page and shows Apple's Liquid Glass look; Settings, This device, Look picks Automatic, Material You or Liquid Glass on any device. Layout, words and behaviour stay the same; only the CSS under `html.glass` changes.

- **Background:** `#0A0E1C` with soft colour that stays put while scrolling: blue `#3E6FF2` top left, pink `#FF4F86` right, teal `#1FB8A8` bottom left, violet `#8A5CFF` bottom right.
- **Glass:** white at 10% (16% for raised parts), `backdrop-filter: blur(22px) saturate(180%)`, a 1 px white edge at 18%, a 32% highlight along the top and a soft shadow. Where the browser can't blur, or asks for less transparency, the panels are solid.
- **Type:** the system font (San Francisco), large titles 34 px heavy.
- **Colours:** blue `#0060DF` for filled buttons and sent messages (Apple's `#0A84FF` gave white text only 3.6:1; this gives 5.6:1), red `#FF453A` (the recording card has a red outline while OBS records and turns red glass only while stopping; red words `#FFB3BF`), green `#34C759` for switches that are on; text white, secondary at 80%, muted at 74%. Every text passes 4.5:1 over the glass.
- **Grouped rows:** a list or a recording card is one glass panel with its rows inside, divided by hairlines, so the blur is drawn once per group, not once per row.
- **Controls:** 51×31 switches with a white knob; thin white sliders with a round white knob; white round play buttons; Start/End and Set here white when chosen; the tab bar a floating capsule with the chosen tab on lighter glass.

### OBS dock (and the browser version before 0.17)

| Token | Value | Use |
| --- | --- | --- |
| ground | `#121214` | Screen background |
| surface | `#1C1C20` | Cards and sections |
| surface-2 | `#1E1E22` | Round icon buttons |
| sunken | `#151518` | Fields, export options |
| raised / control fill | `#2A2A30` | Secondary fills, the other side's chat bubbles |
| control / line-strong | `#3A3A40` | Strong lines, a switch that is off |
| rule | `#26262B` | Dividers |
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
| ok | `#183327` | `#6EDDA8` | Good status, connection, the desk's name |
| blue | `#172A40` | `#7FB0EC` | Play, info, bitrate |
| teal | `#14303A` | `#5FD4E8` | Listening, adjust |
| amber | `#33291A` | `#F2C46B` | Warnings, notes, controls, alerts |
| orange | `#3A2614` | `#F7A35C` | Alert settings |
| purple | `#2A2340` | `#B9A2FF` | Disk, audio on the phone, share |

**Desk chat**, like a messaging app:

| Token | Value |
| --- | --- |
| Your own bubbles | `#005C4B`, with their time and ticks in `#A5D6C9` |
| Other people's bubbles | `#2A2A30` |
| Sender names | Each sender keeps one colour from the tint inks |

**Meters** use OBS's own colours:

| Zone | Lit | Unlit |
| --- | --- | --- |
| Green, to −20 dB | `#4CFF4C` | `#1F4A1F` |
| Yellow, to −9 dB | `#FFFF4C` | `#4A4A1F` |
| Red, above −9 dB | `#FF4C4C` | `#4A1F1F` |

- **Scale:** −60 to 0 dB.
- **Fall:** 23.53 dB a second.
- **Peak hold:** 20 s.

**Stage mode** is black (`#000000`), with dimmed versions of the colours above. Time `#E2E3E6`, text `#D4D5D8`, clip `#5A1E28`.

## Type

- **Font:** in the app, Roboto Flex at 400, 500, 600 and 700 (SIL Open Font License 1.1, see [licenses/RobotoFlex-OFL.txt](licenses/RobotoFlex-OFL.txt)); in the browser version, Roboto. Tabular figures for every time and number.
- **Sizes:**

| Style | Size |
| --- | --- |
| Screen titles | 36 sp regular (display) |
| Sheet headings | 24 sp |
| Card titles, sheet titles | 18 sp |
| Row labels, large body | 16 sp |
| Body | 14 sp |
| Captions, figure labels | 12 sp |
| Meter numbers, chat times | 11 sp |

That is the whole scale, in the app and the browser version (px there); only the timecode and Stage mode go larger. Section labels (the day over clips, the groups in Settings) are 14, grey and in sentence case, never in capitals or spaced out.
| Timecode | 46 sp on Monitor, 72 sp in Stage mode |

## Size and shape

- **Touch targets:** at least 48 dp, everywhere. Buttons are 48 dp tall, round icon buttons 48 dp across; switches are 52×30 with a 48 dp touch area. A control drawn smaller (the editor's 40-high tool pills and its Undo/Redo and zoom pairs, filter chips) keeps a 48 touch area round it: in the app the pill is drawn inside a 48-high box, in the browser a `::before` reaches past it. Rows with text are a minimum height (`heightIn`), never a fixed one, so they grow with large text instead of cutting it off.
- **Navigation:** Material 3's own navigation bar along the bottom on phones, and its navigation rail down the side when the window is 600 dp wide or more. The selected item gets a neutral pill (`raised`), not a colour. Content keeps a 640 dp reading width. The browser version keeps its tabs at the bottom on a phone and a sidebar on a computer, with one 720 px reading width on every page.
- **Controls:** Material 3's own switch, filled and outlined buttons, in the app's colours. Each one plays the touch sound and tick through `rememberTapSource()`, since Material's components draw their own ripple.
- **Colour is for status, data and the one main action, never for chrome.** Navigation, section labels, row icons, setting values, tabs and secondary buttons are grey or white: row icons are plain grey (no tinted square), the selected tab sits on the neutral `raised` fill, and the clip and player sheets' Edit, Note and tags, Share and Export are one neutral set under the blue Play, "Stop playing" included. **Red is for the recording alone:** its REC pill, its Stop and severe alerts. A running clip's End is blue with the scissors, the player's Stop is neutral, and ending the stream is a smaller outlined hold above its chart.
- **Figures that judge their value** (congestion, dropped frames, disk left, the network, processor) sit in one neutral strip, divided by a hairline of the ground, and only a value that needs a look (amber) or action (red) takes colour, on the figure alone; a fine value stays white. Monitor's status strip works the same: three cells joined in one 72-high pill with 2 dp gaps (**Stream** with its time or "Off air" and a › that opens Stream and PC, **Dropped**, **Disk left**), each a small label over an 18 sp mono figure; white while fine, amber when not (Dropped only once the last minute crosses the alert level in Settings, never for any frame ever dropped), red with a dot only for the live stream. Without a connection the strip goes grey and the recording row says **Offline** with what it last saw.
- **Hold to act:** Holds are 1 s or 2 s, never shorter. Stop (a 72 dp red button on Monitor; there is no Pause, only Resume when OBS was paused at the PC) and ending the stream act on a hold. A tap says how long to hold in a snackbar, the hold rule has its own line under the file name, and after a stop the row shows **Stopping…**, then the length and the file name.
- **Unread badge on Desk:** green with the count; amber when an alert is unread, red for a severe one. The same in the app and the browser version. Connection notes don't count.
- **Confirmations:** a snackbar at the bottom, above the tabs, on the inverse colours (`inverseSurface` `#E2E2E9` with `inverseOnSurface` text, its action in `inversePrimary`; the Undo bar after a delete the same) so it stands apart from the dark cards (Android's own in the app; `role="status"` in the browser version, which now also sits at the bottom). Errors say what went wrong and what to do, never a code.
- **Smallest text:** 11 px (sp), including the meter's numbers.
- **Text size on the phone** (Settings › This phone): Smallest, Smaller, Normal, Larger, Largest, which are 0.8, 0.9, 1, 1.15 and 1.3 times the phone's own text size, never past 2.0 in all unless the phone's own already is. It is laid over the app window's configuration (`TextSize`), so pages, sheets and dialogs follow it at once; notifications, widgets and the bubble keep the phone's size. Small print is never drawn under 10 sp (`atLeast`), touch targets stay 48, and from 1.3 up lines wrap (`bigText`).
- **Sound bars** are one measure everywhere (`barMeasure`): 1.5 dp wide every 2.5, round ends, in whole pixels so the edges are crisp. The thin strips (Edit audio's whole recording, Clip Studio's timeline) are 1 every 2. The tiny moving ones keep their few bars with the same share of gap. Heights are the real loudness, worked out once for a size and its sound.
- **OBS dock text** follows the PC's text size: the body is OBS's own font size, names 92% of it, notes 85%, times 78%.
- **OBS dock colours**, for dark screens: background `#0B141A`; others' bubbles `#2B3B45` edged `#3D4E59`; your own `#005C4B` edged `#0A7A63`; message text white (at least 6.5:1); times and notes `#C9D3D8` (at least 5.5:1); sender names from a light set, each at least 6:1 on its bubble.
- **Top bar:** only on Monitor. Recordings, Desk, Settings and Stream start with their own title; while the connection is lost or connecting they show a slim amber line at the top instead. The browser version does the same at phone width.
- **The app's mark** (top left, beside the name) is a hold-to-act button: held 1 s it disconnects from the PC (one tick, "Disconnected. Keep holding to close the app"), and held on to 2.5 s it closes the app (a running clip is saved first). A 3 wide ring round it fills while held, white up to the disconnect and red from there to the close; letting go stops it and clears the ring. A tap says how it works. Screen readers get Disconnect and Close the app as actions.
- **Volume:** 1–100% on a loudness scale (`Loudness` in the app): 1% is −40 dB, 25% −20 dB, 50% the mix as sent, 75% +12 dB, 100% +24 dB. The same in the browser version. The scale shows under the slider, and the line under it says the level in words ("About twice as loud (+12 dB)"); above 50% the slider and that line turn amber, and in the app the line says when the phone's own media volume is below 70%. The boost goes through a limiter: in the app 98% ceiling and 100 ms release, in the browser a Web Audio compressor at −0.5 dB, ratio 20, 1 ms attack and 100 ms release.
- **Rounding:**

| Element | Radius |
| --- | --- |
| Cards | 18–20 dp |
| Buttons, the message box and the chat send button | Fully round |
| Tiles | 10–14 dp |
| Chat bubbles | 14 dp, with 4 dp on the corner nearest the sender |

- **Spacing:** 16 dp page margins, 12 dp between cards, 8–10 dp inside groups.
- **Fixed slots:** controls that come and go (the status line under the Clip button, chips, captions) have a fixed place and height, so nothing else moves.

## Recordings

Two tabs, the same in the app and the browser version: **Clips** (made on the phone or browser) and **OBS** (recordings kept on the PC), each with its count in a small badge. A tap on any row opens it; only its round button plays (or saves), so nothing lowers the live mix by accident. Every row ends with ›, and says its state in words; colour only backs the words up. Red is kept for recording now, Stop and Delete.

- **A clip row:** its cookie Play button (52; primary container, tertiary when choppy, secondary with the clean OBS sound), then "Clip 7" (16, semibold) with its time (mono 13) and, on the right, its length (mono 15, semibold) and a star if starred; its note (15, one line); and its labels: up to three tags, **Choppy**, **OBS sound**, and **Not in OBS** (amber) for a clip no OBS recording has. Each day's heading (16, primary) says the PC, how long the recording ran ("42 min", "1 h 38 min") and where its OBS copy is; while OBS still records it has a red dot and "Live session". Times are 24-hour everywhere. Clips are newest first. **Swipe a clip right** to star it (or take the star off; amber behind it, one tap of vibration), **left** to delete it (it asks first, then Undo; the error container behind it). TalkBack offers both as actions on the row.
- **An OBS recording row:** in a 24-corner group with 2 dp gaps, its cookie button (play once its sound is here, ⬇ save on the secondary container, a progress ring with × while saving, ↻ try again in amber, or a dot on the error container while OBS records it), then the recording's name (16, semibold) with its length on the right ("so far" while live), its state in words and colour ("On this phone", "On the PC", "Saving 42%", "Recording now"), and "PC · time". A recording with clips has an "N clips" pill (10 corners, the secondary container while open) that shows them underneath on the sunken fill, each as "Clip 4 – Prayer" over "length · time". Rows are under a day heading. **Auto-save to this phone** (or browser) is one compact switch row at the top.
- **Recordings on the phone: a box for each date's session.** Each date has a heading **outside and above** its box, on the ground: the date in full in the device's language and order ("Sunday, 27 December 2026", 19 semibold) and under it, quietly (`text2`), "Today · 2 recordings · 1 clip" ("Yesterday · …"; other days only the facts). The headings are what part the dates; there is no month heading and no date tile. 28 above a heading, 8 between it and its ring; TalkBack hears it as a heading. The box is the day's colour at 22% over the ground (28 corners) and holds only the cards, 8 in from its edge on all four sides. The date's box is the session, and the OBS recordings in it are its parts: one ring, 2 dp in the day's bright colour, goes round the whole box (also in a search and round a box of loose clips), and no single recording has a ring. A recording that starts at most **10 minutes** after the one before it ends (or before that) stays in that one's box, even on the next day, and it chains; recordings of one date stay together however long the gap. So a box holds its day's recordings that don't continue the day before, and the next day's that do. It is worked out from every recording the app knows of, by start time, before any search or chip, so a search never splits or moves a session; a recording of unknown length takes nothing in, a running one counts its length so far. The box's heading and colour are of the day the session began, boxes are ordered by their newest recording, and a recording from the next day always shows its date ("27 Dec") under its time. Clips in no OBS recording stay under their own date. The same rule in the browser and on the PC: the phone and browser also count the recordings the PC lists, the PC those beside the listed ones in the recording folder (their stop is the file's last-written time). Blue for Sunday, teal for Saturday, violet for weekdays; where that would put two boxes of the same or a look-alike colour side by side, the newer takes another (rose as the last way out). The colour is chosen from the oldest up, so a new day never recolours old ones.
  - **Each OBS recording is a card inside its box.** The cards read as one: 2 apart, the box's colour the divider, 4 corners where two meet and 20 at the top of the first and the foot of the last. A card has its time in a pill of the day's colour (TalkBack hears the date with it), beside it its length, clips and videos as the heading, and an exception line only when there is one. Its header sticks while its clips scroll, and says the date once the date's heading has gone. Clips in no OBS recording share a "No recording" card. A search shows the same boxes and cards.
- **Clip info says how big the clip's files are and where they are,** in small muted text under its name, times and tags, which can be held to copy. For the sound, "Sound · 42 MB" and under it the folder and file name of the copy saved to the phone ("Phone storage › OBS Director › Clips › name.m4a", with "(saved before your last changes)" if the clip was cut again since), else "In the app's own storage", its size then worked out from the clip's own share of the saved sound, cut-outs left out. For a video, "Video · 380 MB" and its folder and file name, or "Only in the app's own storage, not in your folder", or "On the PC". Paths wrap and are never cut. Sizes are those of the real files, counted as the video card counts; a size that isn't known is left out. The lines hold their room while the files are read, so nothing jumps.
- **Sessions in the PC app: the date stands outside the ring.** No month heading, date tile or heading row in the box. Each date has its heading on the page's ground: the date in full, as the PC writes it ("Sunday, 27 December 2026", 18 semibold), and under it quietly (13, the second text colour) "Today · 2 recordings · 1 clip" ("Yesterday · …"; other days only the counts). It is a heading to screen readers and wraps with large text. 14 above it and 6 to its own ring. The ring goes round that date's recording cards only, 10 from them on all four sides.
- **Where a file is (PC app).** Under a clip that has a finished video, in the quiet colour (12): "Video · 38 MB" and under it the file's whole path; a tile on Videos shows its folder. Paths wrap, inside a word too, and are never cut. The size is read from the file itself, off the main thread, its line already in place; a size not known is left out.
- **The video queue on the phone.** A video is asked of the PC once. A clip that waits shows a small pill with a clock ("In the queue · next", "· 3rd", "· paused", or "Waiting · OBS is streaming"), one being made "Extracting 45%" with a thin bar, and ⋮ offers **In the queue** in place of Extract video. A line at the top of Recordings ("Video queue", "1 extracting 45% · 2 waiting") opens them all by session. Every video is extracted at once, after those ahead of it; only OBS streaming holds the queue, and then the pill, the clip's card and the line over the queue say so.
- **A video's size is asked when it comes to the phone, never when it is extracted.** Extract asks nothing; the PC keeps full camera quality. **Download to phone** lists the video's own size first ("Original · 1080p", "1920 × 1080, 30 frames a second"), then at most three smaller ones the PC makes (1440, 1080, 720, 480, 360, counted on the shorter side). One is **Suggested** and chosen first: 720p when the video is larger than that, else the original; if it doesn't fit on the phone, the largest that does. A finished original says its true megabytes, everything else "about". A copy that would save under 15% isn't offered. When the PC hasn't told the size: "Original" and 720p, nothing more.
- **Download when ready** asks the same question while a video is still on the queue or being made: the main key on Clip info's card, a row in the clip's ⋮, a download key on each row of the Video queue. Chosen, it says "Downloads when ready · 720p" and the key is **Change size** (the sheet then has **Don't download**). It outlasts a lost connection and a restart; taking the video off the queue on the PC clears it, and so does deleting the clip. It takes only the cut it was asked for: if the clip's start, end or cut-outs change, the card says "You changed this clip after asking" with Extract again (which keeps the wish and its size). With no room when the video is ready it says so once, the card and the queue show "Not enough room on this phone · needs 60 MB" with Try again, and it comes by itself once there is room. A listener's request shows "Asked. Waiting for the controller" until it is decided.
- **A failed video** shows "The video didn't work", one plain sentence, **Extract again** across the card, and a quiet **Details** with what the PC wrote and Copy. The PC's own words are shown only when they are one short plain line; anything with its tools' wording, a path or an address becomes advice, with where the clip starts in the recording.
- **Clip list on the phone: one place for a recording's list.** The recording's ⋮ has one key, **Clip list**, and so does the line in an open session. Only a session that is an OBS recording and has clips has one; a single clip never sends or shares a list. The sheet says which recording, lists its clips, then **Send clip list to PC** and **Share clip list** (DaVinci Resolve, Premiere Pro, Final Cut Pro, Plain text; Spreadsheet under More), each with one line on adding it. The files only mark the whole video: a named marker over each clip, and "Leave out" over each cut-out, at the recording's own frame rate (30, and said so, when the PC hasn't told it).
  - **The same words everywhere:** "Not on the PC yet" (Send), "The PC has an older list · 2 changes" (amber, Update the PC; also on the folded card), "Updating…", "The PC has your latest clip list · 12:40" (green tick), or why it didn't go (Try again). "Latest" is said only once the PC has answered.
- **A day's heading over clips:** the day (16, semibold, primary; 20 bold white in Liquid Glass) with a red dot and "· Live session" while OBS records it, then "PC · how long the session ran · where its OBS copy is" (13, `text2`, one line): "OBS copy syncs when it stops", "In the OBS recording", "Not in an OBS recording" or "2 not in an OBS recording". The same in the app and the browser version.
- **Sync when it stops:** while OBS records, Monitor has a switch row under the OBS card (a round sync icon, primary container when on), and so does the recording's sheet. On, its sound comes to the phone or browser as soon as OBS stops; Auto-save turns it on for every new recording, and the switch can turn it off for one. A recording that stopped while the browser was away is saved when it connects again.
- **A recording's sheet:** a 72 dp cookie toned by its state, its name (display, 22) and "when · length · clips"; its state in a tinted card with an icon (with the AAC's size once it's here); Play or Save to this phone (64 tall, the one blue button); Share sound and Clip lists as two joined buttons; the export formats as a 24-corner group of 64-high rows; **Remove from list** (Undo; asks first when its sound is saved here, as that goes too; the recording stays on the PC).
- **Monitor:** a compact OBS recording row (pill, 22 sp time, file or next name, a 72 dp red hold-to-Stop, Resume only when OBS was paused at the PC; Start is a red dot on white). Back on Monitor works as on any Android app, with one guard: while monitoring a connected PC, the first Back says "Press Back again to stop monitoring" and a second within 2.5 s stops it; otherwise Back leaves the app. Disconnect and close are the app mark's hold and the header menu, never Back. The first time you monitor, a blue tip explains this, until "Got it". Clipping is the job during a service, so it sits in its own card right under the recording, in reach without scrolling: in the browser the Clip button (primary container when ready, flat grey while it waits, red only while a clip runs), the status line and the two latest clips with Play; in the app the same line and latest clips, with the Clip button floating at the bottom right. While OBS records, the recording card stays on the normal surface with a 2 dp red outline and the red REC pill and Stop; the full error-container red is kept for **Stopping…**, so red still means "look now". The card names the file by its short name ("2026-12-16 10-16-00") and the clock time it started, the same clock the clips use. Clipping comes before Listen, so turning Listen on never pushes Start clip off the screen. **Listen** follows: its switch, where the sound goes and the peak, and the meter while it's on (off, one line says "Off · switch on to hear the mix and see its level"). Volume reads in dB ("As sent", "+6 dB"); the network comes lower down. The stream time is plain text with a small Live dot; red stays with the recording. Cancel on a running clip sits at the start of the status line and can be undone for 6 s. Status lines wrap to two lines rather than cutting off. A **?** in the header opens Help, on every page but Stage, in two groups: "Something's wrong" (I hear nothing, Start clip is grey, It says Offline) and "How do I…" (make a clip, stop the recording, Stage mode, first time here, and the keys on a keyboard). "No sound arriving" and the Offline row open their own answer. In the browser at 1100 px and wider, the recording runs across the top and two columns sit under it: Clip on the left; Listen, the numbers, the live picture and saving on the right, ending together. Screen titles are 28 px (24 px on a phone) on the cards' left edge. In the app the Clip button sits in the Clip card, and the floating Clip button appears only once that card has scrolled out of view. **Stage** shows "Start clip" with the next clip's name under it, a **Cancel clip** while one runs, and its level meter only while Listen is on.
- **Clip that** sits under Start clip while no clip runs, in the app, the browser and Stage: one tap saves the last 30 s (15 s, 30 s or 1 min in Settings) as a finished clip, for the moment noticed too late. A tonal pill with a replay icon, "Clip that · last 0:30"; it stays grey until there is that much sound to take from (at least 2 s heard).
- **Still clipping?** A clip left running asks after 10 min (5, 10, 20 or Never in Settings), and again each time as long again: an alert vibration, and the status line turns amber, "Still clipping? 10 min so far", with **Keep going** (in the browser the line shows the length so far). Stage shows the same line in amber over the timer. Ending, cancelling or Keep going clears it.
- **Clips in a recording:** an OBS recording's sheet opens with a strip of the whole recording (44 high in the browser, 48 in the app, `surface-2`, 12 corners) with a blue mark where each clip is, at least 6 wide, with a wider touch area; "N clips · total clipped" above it and 0:00, half way and the whole length under it. Tapping a mark opens that clip's sheet.
- **The first time** the phone app opens, Set up this phone comes first (below).
- **The first time** a phone or browser is connected, Monitor shows three short steps in a sheet, one at a time: You're connected, Listen to the mix, Clip the moments (which mentions Clip that). Dots show where you are, each step has a 56 icon tile on the primary container, and Skip, Back and Next (Start on the last) move through it. It is shown once; Settings › Clips and playback (in the browser, Help) shows it again.
- **Clip names on screen** are short: "Clip 7 – Drum fill" (the next one "Clip 8"), everywhere a clip is named, in the app and the browser. The OBS file's stamped name ("2026-12-16 10-16-00 clip 7") is only for exported and shared files.
- **Select clips** in the browser's Recordings ⋮ menu turns Play into a round check on each row; a bar at the bottom says how many are chosen, with Star, Delete (Undo for 6 s) and Done. **Delete all clips** lives in Settings › Storage, asks in the page's own dialog with the count, and offers Undo; the saved sound goes only once Undo has gone. Every clip row ends with a ›.
- **One sheet** for a clip: a 88 dp cookie with the clip's sound, its name (with its note) in 24 sp, the recording's name and "length · time · day", and the star as a 48 round button; its tags as labels; **Play clip** (64 tall, the one blue button); in the app the sound card when there is something to say (dropouts, where the sound comes from), tinted amber, green or blue with an icon, and **Repair** or **Sync it** as outline buttons only when they can act; then Edit, Note and Share as one row of joined buttons on the secondary container, and Delete clip (it asks first). Play clip says "Loading…" with a spinner until the sound starts, then the full player opens. **Share** opens Android's share sheet with **Save to phone** first (OBS Director › Clips; a session's own sound goes to Sessions and the log to Logs), always cut from the clip as saved; a spinner shows while it cuts, and a second tap does nothing. Edit opens the clip editor over the sheet; closing it comes back to the sheet.
- **Edit audio on the phone** is a page of its own, over everything, with no tabs. The view stays still and the playhead moves over it. **While nothing plays** the view stays where it is put: scrolling, zooming, dragging and Undo never bring the playhead in by themselves.
  - **Top:** × Close, "Edit audio" over the clip's name, **Save**. Under it the length the clip keeps (large), "length of the clip" or "was 37:40", Reset once changed, Undo and Redo (100 steps).
  - **The sound:** the clip in blue with, at each end, a thin line (2) on its moment and a small grip (8×40) on it, and "Start 32:30", "End 1:10:10" over them; the playhead a white line with its time under the sound. These are the only times: there is no ruler. It opens on the whole clip with a small margin, both ends in sight. The playhead starts where this clip was being heard or watched (past a cut-out), else, or once it had played to its end, at the clip's start. Two small outlined keys sit over it, side by side, or one under the other where they don't fit (large text, a narrow screen). **Center playhead** is always there: it keeps the zoom and puts the playhead in the exact middle, with up to half a view of plain empty ground past an end of the recording (scrolling back gives that ground up). The other says **Whole recording**, or **Whole clip** once the view is something else; there is none when the clip is the whole recording.
  - **Touch:** tap to put the playhead there, drag to take it along (the view scrolls when the finger reaches a side). Hold a grip or its label (the system's long press) until it is picked up (a short buzz; it grows), then drag to move that end: at a side the view scrolls on, so a clip can grow past what was shown; let go and it settles in the nearest pause, buzzes, plays 3 s there and opens fine-tune. A tap on a handle or its label opens fine-tune too, and so does holding without moving. A finger that moves before the pick-up is dragging the playhead, and the first time from a grip the page says "Hold the bar, then drag it." A mouse drags an end at once. Two fingers zoom around the fingers and move. **Playing:** whatever starts the sound (Play, resume, hearing an end or a cut-out) brings the playhead into view on the press, before the sound has loaded: nothing moves if it shows, else it goes 15% from the left. While the sound plays it stays in sight: the page turns as the playhead nears the right side, and a view scrolled away comes back as soon as the finger lets go, never under it. The view glides (jumps where animations are off).
  - **The whole recording** is a thin strip under the sound, between zoom out and zoom in: drag its window's sides or middle.
  - **The panel** under it is one height in every state. Normally: back 5 s, Play, on 5 s, then **Start here** (move the start to the playhead), **Cut out**, **End here**; a key that can't act looks off and says why when tapped. Under the three, a full-width tonal key, **Save as copy** (copy icon, 48 high, secondary container; Save stays the one bright key); it is in this state of the panel only. **Fine-tune:** "Start 42:08.0" and Done, −1, −0.1, +0.1, +1 s, **Hear the start** or **Hear the end**; the view glides to 20 s round that end and back on Done. **Cut out:** takes a part out at the playhead at once (a tenth of what is on screen, 1 to 20 s), a red block with its own lines and grips, held the same way; the panel has Done, **Move its start | Move its end**, the four nudges, **Hear the join** and **Put back**. Cut-outs that meet become one.
  - **Save as copy** (phone and browser alike) saves the ends and cut-outs on screen as a new clip in the same recording, with the next clip number, the original's note and tags, no star, and no video, booth state or queued work of its own yet. The original isn't touched: the page goes back to its saved ends and shows the whole clip (one Undo step brings the part back), nothing is unsaved, and the message says "Saved as Clip 15 · 2:10". Before anything changed the key looks off and says "Move the start or the end first, then save that part as a copy." Of two quick taps only the first acts. The booth list calls two clips "Same as" only when they share 80% of the shorter and at least half of the longer, so parts of a long clip read "Overlaps Clip N by …".
  - **Back** leaves fine-tune or a cut-out first, then asks about unsaved changes. The clip is never under 1 s. Opening it stops whatever else was playing and turns listening off. Gliding takes 250 ms, and is off with the phone's animations.
  - The rules are in [EditView.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/ui/EditView.kt) and [Trim.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/audio/Trim.kt).
- **The clip editor in the browser** (what follows describes the browser version; the phone's is above) is a page of its own, over everything, so the sound gets the room. Its rules are in [android/app/src/main/java/dev/sharptalons/obsdirector/audio/Trim.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/audio/Trim.kt), and `Trim` in the browser.
  - **Opening it** stops whatever was playing and turns listening off until it's switched on again.
  - **Top bar:** × Close, "Edit clip" (13, `text2`) over the clip's whole name (17, medium, up to three lines), and **Save**: faint blue text (38%) until something changed, then the one blue button (48 high). There is no Share in the editor; a clip is shared from its sheet. Back or × with changes asks "Discard your changes?" with Discard (red) and Keep editing.
  - **Undo and Redo** step back and forward through every change to the ends: a handle let go, a nudge, Set here, Reset. Each step puts the ends back, keeps them in view, vibrates once and says what the clip is now ("Undone · 0:48, 22:34:19 → 22:35:07"). A new change after stepping back clears what Redo had. In the browser, Ctrl+Z and Ctrl+Shift+Z (or Ctrl+Y) do the same.
  - **Start · Length · End:** three tiles in a row (16 corners, 6 apart, about 52 high): a small label (11, `text2`) over the value (mono, semibold; 16 for Start and End, 20 for Length). Every length in the editor reads in hours, minutes and seconds ("00:02:09"); Start and End are clock times. Start and End are also the switch for the end the keys move: the chosen one is on the primary container. Once something changed, the Length tile's label says what it was ("Was 00:02:09").
  - **The whole recording** comes next, across the whole width: a 36-high strip with its sound faint and the clip lit, the part shown below as a faint panel with a short grip on each side (drawn at least 40 wide so both can be held), and the playhead. A blue bracket over the clip has a dot on the end the keys move. Drag a side of the panel to show more or less (4 s at the least), its middle to move along, or tap elsewhere to move it there. Under the strip is a ruler from 00:00:00 to the recording's whole length, with labelled marks in hours, minutes and seconds (Sans 11), small marks between, and no label crowding the end. **The tools** float under it in one raised pill with a soft shadow: Undo, Redo, Reset, a divider, Zoom out and Zoom in (48 each, dimmed when there's nothing to do). The whole recording's sound is read quietly in the background as soon as the editor opens, what's on screen first, so the strip and every zoom show real sound (in the browser too; it picks up where it left off if the editor closes first).
  - **The sound** fills the room left (120 to 210 high in the app, 150 to 210 in the browser; down to 116 on a short screen, so every control fits), on a `surface` card with 28 corners. It shows the clip with 15 s either side, or a tenth of its length for a long clip, and the kept part always sits in the middle when zooming, even near the start or end of the recording (the view then runs past it and shows no sound there). The sound is read from the audio files themselves, 10 s at a time, as the loudest sample in every 10 ms (`Waveform` in the app, `Wave` in the browser), so its peaks and pauses are the ones you hear; where nothing has been read yet the app uses the stored loudness and the browser a faint stub; in the browser the whole recording is read in the background, each saved piece once. It is drawn as thick bars with round ends (3.5 wide every 7), mirrored about the middle, each 65% the average and 35% the loudest moment of its slice, to scale against nearly the loudest of the recording: pauses low, words tall. Grey outside the clip, primary inside. Behind the kept part is a lighter panel (`secondaryContainer` at 55%, 24 corners), a little inside the sound's height. Each end is a 2-wide primary line with an 8×40 grip on it (12×52 and a 3-wide line while picked up). The playhead is a thin `tertiary` line (3 wide, round ends) the full height of the sound, with no knob. Below the sound is a ruler (`Ruler` in the app, `ruler()` in the browser): a labelled mark (10 long) on round times of day in clock time (Sans 12, `text2`), as close as they fit (the label's width and 16 between), a 7-long mark halfway, with a short label of its own (":25" between 23:45:20 and 23:45:30, "23:46" on a whole minute; 11, fainter) where there's room for it, on steps of 2 s or more, and 4-long small marks between, as fine as fit 6 apart (a tenth of a second when zoomed right in). Labelled marks show the whole clock time, ":00" included, and a time that wouldn't fit whole at an edge is left out. While the playhead or an end is dragged, a white pill over the ruler shows what's moving.
  - **Gestures:** only the grips, their lines and labels move the ends, from within 24 of the line: a finger or pen holds for 400 ms first, a mouse drags at once. Tap or drag anywhere else on the sound or the ruler to move the playhead; while playing, the sound follows it, and while paused, Play starts from there. Pinch with two fingers to zoom, keeping the kept part in the middle (4 s at the closest); a second finger undoes what the first had moved. In the browser a trackpad pinch (or Ctrl and the wheel) zooms too, and with the sound focused the arrow keys move the playhead 1 s (Shift 5 s) and Space plays. Letting go of an end settles it in the quietest 100 ms within 0.5 s if that is under 60% of the level where it was let go, gives one tap of vibration, and plays 2 s at that edge. Dragging the playhead past a labelled mark of the ruler gives a light tick (Android's own tick in the app, 6 ms in the browser where it can vibrate; none when Vibration is off).
  - **Playing** from a playhead inside the clip stops at the clip's end, with the playhead left exactly there; Play again starts the clip from its start. From outside the clip it runs on across the clip's margins and whatever is on screen. The view pages along to keep the playhead in sight.
  - **The playhead in sight (browser and Clip Cutter):** a press that starts or resumes sound brings the playhead's place into view at once, before the sound has loaded: in view, nothing moves; out of view, the view moves at the same zoom so the playhead is 15% from the left. While sound plays the page turns as before, and a view scrolled away goes back to the playhead, but never under a finger, a held handle or mouse, or a turning wheel (it waits 0.6 s after the wheel's last move). Stopped or paused, scrolling, zooming, dragging handles and Undo leave the view where it is (the zoom keys still zoom about the playhead). A small key, **Center playhead**, sits beside **Whole clip** and is always there: same zoom, the playhead exactly in the middle. Near an end of the recording that leaves plain empty ground past it, up to half a view; scrolling goes no further into it, and zooming keeps its share of the view. The two keys wrap on to two rows where one is too narrow (browser), and both give way to a message; with reduced motion the view jumps instead of gliding.
  - **One end at a time:** the end chosen in the tiles. A line says "Moving the start · tap Start or End above to switch", then one joined row of 56-high keys moves it: −1 s, −0.1, **Set here** (to the playhead, in primary; vibrates once), +0.1, +1 s. A nudge plays the moment at that edge. Choosing an end puts the playhead there (3 s before the end, to hear it out). Under the keys, a 44-high pill on the secondary container, **Hear the start** or **Hear the end**, plays just that edge: the first 3 s of the clip, or the last 3 s up to its end, then stops (Stop while it plays).
  - **Play controls** at the bottom, where the thumb is: to the start, back 5 s, a 96×64 Play/Pause in primary, forward 5 s, and to 3 s before the end (52 round keys on the secondary container). They use the ends as they are on screen. The minimum clip is 1 s.
  - **Only one thing plays at a time.** Opening the editor while its clip plays carries on from the same moment, in the editor; anything else stops.
- **At the bottom**, floating so the list never moves, is Undo after a delete or a removal (6 s).
- **The player bar** floats above the tabs on every screen while something plays: a 72-high pill (36 corners, `surfaceHigh`, a soft shadow), 12 from the edges. It has a 52 cookie with the sound in it, the name (15, semibold) over a small wavy progress line and "0:12 / 0:45" (or "Paused"), a 52 cookie Play/Pause in primary, and a 44 × that stops. It rises in from the tabs with a spring and sinks away when the sound ends. A tap anywhere else on it opens the full player.
- **The spectrum (browser; the phone app draws the same figures).** A clip's full player shows, in a box of exactly 16:9, a real-time analyser of the clip playing, never the live mix. The box is as wide as the picture's place allows with its side margins (the largest 16:9 that fits on low or wide windows), centred in that place with the page's ground round it, so the title, seek bar and keys stay put; a swipe down works over the whole place. Its ground is the player page's own (`--ground`, `#111318`) with a 1 wide edge in `--line-strong`, the line the app's light blue (`--blue-ink`) 1.25 wide over a fill of the same from 34% to 4%, grid lines white at 11% (24% at 100, 1k, 10k), labels the muted text colour (`--muted`). In full screen the same graph fills the screen, with the controls and the clip's name on the raised surface at 40% with the same edge. The analyser: our own FFT of 8192 samples, Hann window, a full-scale sine at 0 dB (also between bins), both sides as the average of their power, tilted 4.5 dB an octave about 1 kHz. 10 Hz to 30 kHz logarithmic, a faint line at each 1–9 of a decade (stronger at 100, 1k, 10k), labels 20 50 100 200 500 1k 2k 5k 10k 20k along the foot; 90 dB, 0 at the top, a line every 10 dB; the numbers have a strip of their own at the right, and the graph, its fill and its lines end before it; all of 0 to -90 where they fit without touching, else every other one. A sine between two bins would read up to 1.4 dB low through the window, so a peak standing 12 dB clear of the bins two away is put back to its true place and level by the Hann window's two-bin formula (noise is left as it is); each column takes the highest point inside it of a smooth curve through the points, one that never swings past them. A screen reader hears "Live spectrum of the sound". It rises at once and falls at a steady rate by the clock: Very slow 8, Slow 16, Medium 30 (default), Fast 60, Very fast 120 dB a second (our own figures), set by **Spectrum smoothing** in Settings, Listening. It analyses at most 30 times a second and draws every frame. Nothing above half the sample rate, nothing for silence; paused, it falls to the floor and stops. At a clip's end the Next card lies over the box's foot, 56 high, inside the graph so the pitches and levels stay readable; on a box under 140 high it drops its small picture. An OBS recording's saved .m4a is heard through `captureStream`; where a browser has none (Safari, Firefox), the box says there is no spectrum for that file. The mini player and the Next card keep the cookie picture.
- **A clip's files (browser).** Under the clip page's times and tags, muted 13 px, wrapped whole and selectable: "Sound · 42 MB when shared" (the .wav Share makes of what the clip keeps) over "In this browser's own storage", or "Sound · not saved in this browser"; for a finished video "Video · 380 MB" (as the PC measured it) over its folder and file name. Only the controller is shown the folder; others see "On the PC".
- **On the lock screen and in the shade,** while something plays, a media notification (channel "Clip player") shows its name, where it's from, its sound drawn as the artwork, and Back 5 s, Play/Pause and Stop. Its position follows the player and can be dragged. It goes when the sound ends.
- **The full player's picture, for sound,** is the live spectrum of what is being heard, in a box of the page's own ground with a hairline edge (28 corners) that is **exactly 16:9**: the largest that fits the picture's place (16 side margins), in its middle, with the page's ground round it. The place is the same size as the video's, so the title, seek bar and keys never move, and a swipe down works over all of it. Video is unchanged; the mini player and the "Next in this session" card keep their cookies. At the end the card lies over the box's foot, 56 high, above the frequencies and short of the numbers (on a box under 140 high it lies across the picture's whole width at the box's foot, without its little picture). The browser draws the same box, colours and figures. The rules are in [Spectrum.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/audio/Spectrum.kt) and [SpectrumGraph.kt](../android/app/src/main/java/dev/sharptalons/obsdirector/ui/SpectrumGraph.kt).
  - **Analysis:** 8192 points, Hann window, a full-scale sine reads 0 dB (also between bins), stereo as the average power of left and right, tilted 4.5 dB an octave around 1 kHz.
  - **Scales:** 10 Hz to 30 kHz, logarithmic, with a faint line at 1 to 9 of each decade (stronger at 100, 1k and 10k) and 20 50 100 200 500 1k 2k 5k 10k 20k along the foot; 0 to −90 dB with a line every 10. The levels' numbers stand in a strip of their own at the right (right-aligned 10 in from the edge): the graph, its fill and its lines end 5 before it, so nothing is drawn over a number. All of 0 to −90 where they fit, else every other one (every third on a box lower still). Frequency labels that would touch are thinned out, and stay clear of the round corners. Nothing above half the sample rate.
  - **Look:** a 1.25 line in `onPrimaryContainer` over a fill of `primary` fading from 34% to 4%; lines white at 7% (16% for the strong ones); labels 11 sp medium in the session ink at 78%.
  - **Movement:** rises at once, falls at a steady rate by the setting: Very slow 8, Slow 16, Medium 30 (default), Fast 60, Very fast 120 dB a second. Paused or ended it falls to the floor and nothing more runs; silence is an empty graph. Screen readers hear "Live spectrum of the sound", with no announcements.
  - **Settings › Listening › Spectrum smoothing.** A button group of more than four that would have to break a word stands its keys one under the other.
- **The full player** is a sheet with the name (18, medium) and "start time · day". The sound is 112 high with 14 corners: rounded bars, those already played in blue ink, the rest grey, and a white playhead with a knob at its foot. Tap or drag anywhere on it to move; while dragging, the knob grows and the time sits in a white bubble over it, and the sound moves there on release. An AAC file has no waveform, so it gets a rounded 8-high bar with the same playhead. Under it the time gone in timecode figures (34; blue while dragging) and "−0:33 left" (mono 14). Then back 5 s and forward 5 s (56 round, on `raised`) round a 72 round blue Play/Pause. A `sunken` line with a speaker icon says how the live mix is set. Last, one row of 48-high pills with an icon beside the name: Edit (opens the editor) and Share for a clip, Share for an AAC file, all neutral, and Stop (red).

## Clip Studio

- **Every way in opens the clip's list of projects** ("Clip Studio" small over the clip's name, × Close). Under "Projects", one row each, the one worked on last first: a 16:9 picture 96 wide (thumbnail or first photo, else the video's picture, else the sound's bars on blue), the name (two lines at most), then muted "Video · 0:42" or "Sound · 0:42" (and the booth clip's name), "Today, 14:05" / "Yesterday, 14:05" / the date, and "Not exported yet" in amber while it has changes. Rows are one rounded group, 72 high or more, each said to TalkBack at once; ⋮ has **Rename** and **Delete project** (gone at once, with Undo). With none: "No projects yet". **New project** is pinned at the foot; with both a video and its sound it asks **With the video** or **With the sound**.
- **A project saves by itself** and comes back with its tab, playhead and timeline zoom; a new one left without a change isn't kept; a save that fails is said once and tried again. Words still in the word box are kept (the box opens with them again; Cancel throws them away), and photos, songs or a video still being copied when it is left arrive all the same. In the editor the project's name stands under the clip's, ⋮ has **Rename project**, and Close or Back returns to the list.
- **A video replaced from one project** leaves the clip's other projects on the plain video.

## Saved files (the Android app)

- **One folder:** OBS Director at the top of the phone's storage, with Videos, Clips, Sessions, Clip lists, Clip Studio and Logs, each made when first needed. It needs all files access (the storage permission on Android 10). Without it, Download › OBS Director with the same subfolders, sound and video too; never Movies or Music. A folder chosen in Settings › Files and storage wins over both, and **Use the main folder instead** goes back.
- **Saving:** written under a hidden passing name, then renamed, so a half-written file never looks finished; a taken name gets " (2)", " (3)". If a place can't be written, the next is used, and the words say where the file really went.
- **Files page:** "Save everything in" reads "Phone storage › OBS Director", or "Download › OBS Director" with **Move it to the main folder**.
- **Moving old files:** with access and no chosen folder, what is in Movies, Music and Download › OBS Director moves to the main folder (at app start and when access is given), keeping its subfolder; a loose file goes by its type. Nothing is overwritten, a file that can't move stays, and only empty folders are removed. One message: "Your files are now in one folder: OBS Director".

## Set up this phone (the Android app)

A full page, not a sheet, shown once before the connect box (also once to people updating), unless everything is already allowed. The connect box, guide and update prompt wait for it. No system box opens by itself at app start.

- **Head:** "Set up this phone", "Allow these once, so everything in OBS Director works."
- **Rows** in one 24-corner group, each a plain grey icon, name, one line on why, and **Allow** (tonal) or a green tick with "Allowed": One folder for your files, Notifications (Android 13+), Run in the background, Show over other apps, Microphone (only where speech can be turned into text), Install updates. From 1.3× text or under 320 dp the key goes under the words. A screen reader gets each row as one thing with its state, and hears the new state on return.
- **Refused:** an amber line says what stops working; for the bubble on Android 13+ also "Greyed out? Open App info, ⋮, Allow restricted settings." with **App info**. A permission Android no longer asks for opens the app's page in Android's settings.
- **Main key,** fixed at the bottom: **Allow all** asks for each not yet allowed, one after another, never the same twice in a run; then **Continue**. A quiet **Not now** (or Back) closes the page.
- **Settings › Permissions** has the same rows; its line says "All allowed" or "2 not allowed".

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
| Still clipping? (a clip left running) | `0, 300, 120, 300` (the alert) |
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

## Questions that remove things

Anything that can't be put back asks first in the page's own dialog (never the browser's box): a title with the counts ("Delete 6 clips?", "Remove everything from this browser?"), one line on what goes and what stays, **Cancel** (focused) and the action filled red. Delete clip, Delete all clips and Remove from list then offer Undo for 6 s. In Settings, rows that remove things (Delete all clips, Forget this browser) are red and sit together under Storage.

## Keys in the browser

Space starts and ends a clip, **L** switches Listen, **S** opens and leaves Stage mode, Esc leaves it. Tab bars follow the ARIA pattern: Tab reaches the chosen tab, the arrow keys, Home and End move between them. The first Tab offers "Skip to the page".
