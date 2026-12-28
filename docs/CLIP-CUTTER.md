# Clip Cutter

Clip Cutter is the small Windows program that makes the **real video** of a clip: it cuts the clip out of the OBS recording on the PC, at full quality, and saves it as an MP4. It's installed with the OBS Director plugin and appears in the Start menu as **Clip Cutter (OBS Director)**.

```mermaid
flowchart LR
    A[Phone or browser:<br/>Get the real video] -->|video.request| P[OBS Director plugin]
    P -->|needs approval?| C{Controller}
    C -->|Approve| P
    P -->|job file| W[Clip Cutter<br/>video queue]
    W -->|FFmpeg| V[Videos › OBS Director<br/>2026-12-20 01 Sermon grace.mp4]
    W -->|status| P -->|video.ready| A
```

## How it runs

- The plugin starts it quietly in the background a few seconds after OBS opens. It sits in the system tray; double-click the icon (or open it from the Start menu) to see its window. Closing the window keeps it in the tray; **Quit** in the tray menu stops it.
- It can start with Windows (Settings), so videos still on the list are made even if OBS is closed early.
- Only one copy runs at a time.

## Making videos

- Every video starts as soon as the ones ahead of it in the list are done, also while OBS records, and of the recording still being written once it holds the clip. A plain MP4 can't be read until OBS stops recording it, so its clips wait until then and say so.
- While OBS streams, no new video starts (**Wait while OBS streams** in Settings, on by default), so the stream keeps its full share of the PC. One already being made is carried on to its end. The rows say **Waiting · OBS is streaming**, and it carries on by itself when the stream ends.
- **Exact** (the default) re-encodes so the video starts and ends on the exact frame, with the cut-outs left out and the gaps closed. **Fast** copies the recording without re-encoding: quicker, but it starts on the nearest keyframe.
- Half a second of margin is added before and after each clip (Settings changes it).
- Each video is made in 10-second pieces. If the PC restarts in the middle, it carries on from the last finished piece.
- The finished file is checked (its length is measured) before it's called ready. No video is ever overwritten: an earlier video of the same clip is renamed "(earlier 1)", and a different clip that would get the same name is saved as " (2)".

## The window

- **The rail** on the left: Sessions, Video queue (how many videos aren't done), Videos, Users (who asks to connect, and clip lists nobody looked at yet), Settings. At its foot, what is being made now with its progress (click it for the Video queue). Below 1000 px wide it folds to icons with tips. Along the bottom: OBS (recording or streaming), what OBS and this app use of the PC, how many devices are connected (or answered here while OBS is closed), and the free disk space.
- Each page has its title, a search where there is one (**Ctrl+F**), and its own keys. **F5** reads everything again. OBS recording or streaming shows as a slim line over Sessions, Video queue and Videos; closed, the bottom strip says so and those pages have an **Open OBS** key.
- **Sessions**: newest first. Above each date's recordings, outside every ring, is the date in full (in the PC's own language and order) and under it **Today** or **Yesterday** and how many recordings and clips it holds. A date has its own colour (Sunday blue, Saturday teal, weekdays violet, rose only so that neighbouring dates never match). A recording that starts within 10 minutes of the last one stopping stays under the same date, also past midnight (its card then shows its date under the time). Each recording or synced recording is its own card with its own ring in the date's colour, round its head and all its clips, folded or open, with a clear gap between cards. A card has its time, then its clips and videos (under the name's own words when the file name says more than the date and time), **Recording now**, and **Clip list saved 10:42** (with the date when that wasn't today) when clip list files stand beside its recording. A card folds open and shut (click, Enter, Space, ← →); open, its head is softly tinted and shows OBS's file name. Each clip has its picture, number, length, name, time and who, and under them its state, with a finished video's size and whole path in small quiet text (**Extracting 45%**, **In the queue · next**, **In the queue · 3rd**, **Waiting · OBS is streaming**, **In the queue · waiting for OBS to save this moment**, **Video ready**, or **The video didn't work** with one sentence and **Details**). Its one key is Extract video, Open, Pause, Resume, Video queue, or in amber Extract again or Find recording…; a clip already in the queue isn't offered Extract. Where nothing of a clip was recorded it says **This clip has no video** with the reason and offers no new try, until the clip's start or end is changed. The rest is in ⋮. A double click or Enter opens the editor; ↑ ↓ move along the rows. An open session has one bright key, **Extract all**. The card's ⋮ has **Show the clip list files** (DaVinci Resolve, Premiere Pro, Final Cut Pro), for those beside the recording. Search finds clips by name, person, day and file name.
- **Screen readers** hear a row that opens or folds as a button with what it shows (clip, length, time, who and state: "In the queue, 3rd"), with its own keys still reachable; switches, progress bars, the side bar's counts and the timeline's playhead are said too.
- **When a video didn't work**: a notification says so once, with the same sentence the clip shows, and **Show** leads to the clip (several at once: "3 videos didn't work", to the Video queue). A video made with part of its clip missing stays **Video ready**, with "0:45 missing" in amber and the PC's sentence under it on Sessions and Videos.
- **Video queue**: the video being extracted in a card with its picture, progress, time left (once it is known) and **Pause**; then **Next** (drag a row by its handle, Alt+↑ ↓, **Make next**, ⋮ Move up or down, Pause or resume, Find recording…, Cancel this video… which asks first) and **Needs you** (a moved recording with **Find recording…**, a video that didn't work with **Extract again**). **Pause all** at the top, as in the tray menu. While OBS streams, a line over the list says why it waits.
- **Videos**: the videos by the date they were made (Today, Yesterday, then full dates) or, by the switch, by recording; a video moved into the videos folder or to another drive letter is still found, and ones no longer on the PC are counted. Tiles with their picture, length, size, when they were made and the folder they are in; a double click or Enter opens one; ⋮ Open, Show in folder, Edit clip…. Search by name or day.
- **Messages from phones**: a chat message to the desk pops up with **Got it** and **Reply** (Settings can turn it off). Not when OBS is in front with the dock showing. While this app is closed, OBS’s own tray icon shows it.
- **Waveforms** are made once and kept (up to 200 MB, oldest first out), in the background while the PC isn’t recording, streaming or extracting, so the clip editor draws them at once.
- **Users**: who asks to connect on top (Allow, Deny), then the controller and the allowed devices, the booth PIN (Set, Change, Turn off) and the denied, folded at the end (Allow instead). Choosing a person shows them beside the list (below 1100 px over it, with Back): what they may do (a tick for what everyone may, a switch for sending clip lists), Make controller, and in ⋮ Stop being the controller, Deny…, Remove…; their clip lists with **Open** and **Add to booth list**, then **Added** and **Show in Sessions**. **Connect a device** shows the address, its QR code and Copy.
- **Settings**: on the left, under Videos (Extracting videos, Files, When it's finished), OBS and phones (OBS), This PC (Look and text: light or dark, and **Text size**, a slider of five steps from Smallest to Largest; Starting) and Keeping and help (Backups, Updates); the chosen page's settings on the right; search finds settings on every page. Exact or Fast, the extra time, the folder, wait while OBS streams, use the graphics card, low priority, keep the PC awake, when to start, backups (back up now, another folder, open it, restore), shut the PC down when the list is done, open OBS and update OBS Director.
- **Notifications** in the corner of the screen: someone asks to connect (Allow, Deny), a clip list arrived (Look at it), videos are ready (Open the folder). Several of one kind join ("2 videos are ready"); a click on one goes to the row or person it is about, lit for two seconds.

## Editing a clip on the PC

On **Sessions**, double-click a clip (or **Edit clip…** in its ⋮); on **Videos**, **Edit clip…** in a video's ⋮. The editor takes the whole window:

- **Along the top**: ✕ (Esc), the way back (Sessions › the day), the clip's name (click it to rename; Enter keeps it, Esc puts it back), **‹ Clip 2 of 4 ›** to move through the session's clips without closing, and **Save and extract video** with its menu: **Save only** (Ctrl+S), **Save and next clip**, **Cancel**. Moving to another clip or closing with changes asks **Save**, **Don't save** or **Stay**; with no changes it asks nothing.
- **The picture** at the playhead (click it to play or pause). On its right, **Start**, **End** and **Length** to the millisecond: type a time (01:02:03.456) and press Enter; − and + move the start or end one frame (hold to repeat; one undo step). **Cut-outs** lists each one (click to go there, **Put back**). **Quiet parts** lists the pauses of a second and a half or more (**Listen**, **Cut out**, **Cut out all**, **Tighten ends**).
- **As on the phone, under the picture**: the clip's length, large ("length of the clip", or "was 0:20"), with **Reset**, Undo, Redo and **Whole recording** / **Whole clip**.
- **The overview** of the read sound with the timeline's window on it to drag, zoom out and in at its ends, then **the timeline**: ruler on top, the clip in blue with its two ends to drag (they land on a pause or the playhead; hold Alt to put them anywhere), cut-outs hatched red with their length (click one to choose it). Click to move the playhead, drag the ruler to scrub it, drag elsewhere or Shift and the wheel to move along; the wheel zooms at the mouse; + / − / 0 (with or without Ctrl) zoom about the playhead or show the whole clip.
- **The transport**: the time and where it is ("2:40 into the clip"), back 5 s, one frame back, **Play** (Space), one frame on, forward 5 s. ← and → step a frame, Shift for a second. Playing skips the cut-outs (sound plays on Windows).
- **The three main keys**: **Start here** (I), **Cut out** (X) and **End here** (O), large, each greyed while it can't do anything at the playhead. **Put back** and **Tighten** beside them. **Cut out** takes a part out at once, from the playhead: a tenth of what the timeline shows, 1 to 20 seconds, inside the clip. It is chosen: drag its two ends, or move its start or end a frame with − and + under it in **Cut-outs** (0.3 s at least). **Put back** or Undo take it away; Esc lets go of it. One status line beside the transport says what each did.
- Undo and redo: Ctrl+Z, Ctrl+Y or Ctrl+Shift+Z. None of the single keys work while typing in a field. Tab reaches every key.
- **Save** writes the new times to the booth list as the controller would, so every phone and browser gets them within a few seconds. After **Save and extract video** the window goes back to Sessions with the clip's row showing its video under way; otherwise it goes back where it came from, at the same place, with the clip shown last chosen and in view.
- A recording that isn't where OBS saved it still opens: new times can be typed and saved, and **Find recording…** points to it. A recording without sound shows its picture only; one OBS is still writing says so and grows as it does.

## Where things are

Everything Clip Cutter and the plugin share is in `%LOCALAPPDATA%\OBS Director`. See [PROTOCOL.md](PROTOCOL.md), "Booth list" and "Videos and Clip Cutter", for the files and messages.
