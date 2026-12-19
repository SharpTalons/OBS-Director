# Clip Cutter

Clip Cutter is the small Windows program that makes the **real video** of a clip: it cuts the clip out of the OBS recording on the PC, at full quality, and saves it as an MP4. It's installed with the OBS Director plugin and appears in the Start menu as **Clip Cutter (OBS Director)**.

```mermaid
flowchart LR
    A[Phone or browser:<br/>Get the real video] -->|video.request| P[OBS Director plugin]
    P -->|needs approval?| C{Controller}
    C -->|Approve| P
    P -->|job file| W[Clip Cutter<br/>waiting list]
    W -->|FFmpeg| V[Videos › OBS Director<br/>2026-12-20 01 Sermon grace.mp4]
    W -->|status| P -->|video.ready| A
```

## How it runs

- The plugin starts it quietly in the background a few seconds after OBS opens. It sits in the system tray; double-click the icon (or open it from the Start menu) to see its window. Closing the window keeps it in the tray; **Quit** in the tray menu stops it.
- It can start with Windows (Settings), so videos asked for "after the service" are made even if OBS is closed early.
- Only one copy runs at a time.

## Making videos

- **Make it now** starts as soon as nothing else is being cut. **After the service** waits until OBS has stopped recording and streaming (or has closed).
- While OBS streams, cutting pauses by default, so the stream keeps its full share of the PC.
- **Exact** (the default) re-encodes so the video starts and ends on the exact frame, with the cut-outs left out and the gaps closed. **Fast** copies the recording without re-encoding: quicker, but it starts on the nearest keyframe.
- Half a second of margin is added before and after each clip (Settings changes it).
- Each video is made in 10-second pieces. If the PC restarts in the middle, it carries on from the last finished piece.
- The finished file is checked (its length is measured) before it's called ready. A video of the same name is never overwritten: the older one is renamed "(earlier 1)".

## The window

- **Waiting list**: every video, with its service, length, who asked and its state. Move one up or down, **Start now**, **Pause or resume**, **Try again**, **Cancel** (asks first), or **Find recording…** when OBS's file has been moved.
- **Services**: each recording's official booth list, and whether each clip has a video. A clip that changed after its video was made says **Changed since the video · make it again**.
- **Settings**: Exact or Fast, the margin, the folder, pause while streaming, use the graphics card, run at low priority, keep the PC awake while working, start with Windows, and shut the PC down when the list is done.

## Editing a clip on the PC

On **Services**, pick a clip and press **Edit clip…** (or double-click it). The editor shows:

- **The picture** of the recording at the playhead. ◀ and ▶ step one frame (← and →; Shift for a second). **Play** plays the clip with its sound, skipping its cut-outs (sound plays on Windows).
- **The sound's outline** with the clip in blue and its cut-outs hatched red. Click to move the playhead. Drag a blue handle to move the start or end: it lands on the nearest pause (hold Alt to put it anywhere). The mouse wheel zooms with the clip kept in the middle; Shift and the wheel move along.
- **Start, Length and End** to the millisecond (01:02:03.456). Type a new time and press Enter.
- **Start here** (I) and **End here** (O) at the playhead. **Cut out from here**, then **To here** (X), leaves out a part in the middle; **Bring back** puts back the cut-out under the playhead. **Tighten** trims the quiet at the start and end.
- **Silences** of a second and a half or more inside the clip are offered one at a time: **Show me**, **Next**, or **Cut it out**.
- **Undo**, **Redo** (Ctrl+Z, Ctrl+Y) and **Reset** to the clip as the booth list had it.
- **Save** writes the new times to the booth list as the controller would, so every phone and browser gets them within a few seconds. **Save and make video** also adds the video to the waiting list. Closing with unsaved changes asks first.

## Where things are

Everything Clip Cutter and the plugin share is in `%LOCALAPPDATA%\OBS Director`. See [PROTOCOL.md](PROTOCOL.md), "Booth list" and "Videos and Clip Cutter", for the files and messages.
