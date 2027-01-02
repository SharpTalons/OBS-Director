# OBS Director protocol, version 2

How the OBS plugin and the OBS Director app talk on a local network. Everything is little endian.

| Port | Transport | Direction | What |
| --- | --- | --- | --- |
| 4466 | TCP | app → plugin | Control: newline-delimited JSON; each phone is approved once in OBS |
| 4467 | UDP | plugin → network, and both ways for probes | Discovery beacon every 2 s; answers to probes |
| (app's choice) | UDP | plugin → app | The program mix as PCM |
| 4468 | TCP | app → plugin | Live output as H.264, opened with a token |
| 4470 | TCP (HTTP, WebSocket) | browser → plugin | The browser version: the page, then the control channel, the mix and the live output on one WebSocket |

The plugin listens on IPv4 only. Its Windows installer allows TCP 4466, 4468 and 4470 and UDP 4467 through Windows Firewall, from the local subnet only.

Version 2 replaced the PIN with approve-once pairing. An app or plugin on version 1 can't pair with one on version 2: install both from the same release.

## Discovery

The plugin broadcasts a JSON datagram to UDP 4467 on every IPv4 interface:

```json
{"obsdirector":2,"id":"0b9e…","name":"STREAM-PC","address":"192.168.1.24","port":4466,"obs":"33.0.2","plugin":"0.4.0"}
```

- `id` is the PC's own random ID, kept in the plugin's config. A PC with two network adapters beacons from both; the app lists it once.
- `address` is the address Tools, OBS Director shows: the one phones last reached this PC on, or before any phone has, the PC's main network address. The app shows this address whenever it can hear the PC on it, so the app and OBS agree; otherwise it shows the address the beacon came from.

A phone can also ask. It sends `{"obsdirector":"probe"}` to UDP 4467 at one PC's address, or to 255.255.255.255 for all of them, from its own UDP 4467, and each plugin answers at once with its beacon, sent straight back. That names a PC typed in by address and lets Search answer without waiting for the next beacon. The plugin answers private (local network) addresses only, at most 20 times a second.

## Control channel (TCP 4466)

One JSON object per line, UTF-8. The app speaks first and must say hello within 10 seconds.

### Pairing: approve once in OBS

```json
→ {"type":"hello","deviceId":"5f0c2d6e-…","device":"Stage phone","proto":2}
← {"type":"welcome","proto":2,"pc":"STREAM-PC","obs":"33.0.2","plugin":"0.4.0","audioRate":48000,"videoPort":4468}
```

`deviceId` is a random ID the app makes once and keeps (16 to 64 letters, digits and dashes). If OBS already knows it, the plugin welcomes the phone at once.

If it doesn't, the plugin asks in OBS: a non-modal "Allow "Stage phone" to connect?" with **Allow** and **Deny**. Meanwhile the phone gets:

```json
← {"type":"pending","message":"Waiting for someone to press Allow in OBS on STREAM-PC."}
```

- **Allow:** the plugin remembers the ID (up to 50 phones; Tools, OBS Director lists them and can remove them) and sends `welcome`.
- **Deny:** `{"type":"error","code":"denied","message":"…"}` and the connection is closed. That address must wait 60 s before it can ask again (`locked_out`).
- **No answer within 2 minutes:** `{"type":"error","code":"approval_timeout",…}`; that address waits 30 s.
- If the phone gives up first, the question in OBS goes away and doesn't count as Deny.

**Booth PIN (0.28.0):** the booth can set a 4-digit PIN in Tools, OBS Director, or on the PC app's Users page (kept salted and hashed in `pin.json` in the booth folder, so both read the same one). While it is set, a device OBS doesn't already allow must send it in `hello` as `"pin":"1234"` before OBS asks anyone to press Allow; Allow is still needed after it. Without it the answer is `{"type":"error","code":"pin_needed",…}`; a wrong one is `pin_wrong`. Five wrong PINs from one address turn it away for 5 minutes (`locked_out`). Allowed devices never send it.

Other refusals: `update_app` (a hello without a valid `deviceId`, from a version 1 app), `busy` (this phone is already waiting, or three phones already are), `locked_out`. At most eight connections that haven't been welcomed are held at once; more are refused. Removing a phone in OBS disconnects it at once.

The status carries the recording's file name only, never its full path.

### The controller (added in 0.12.0)

Only one monitoring station at a time may start, stop, pause or resume a recording, or end the stream. In OBS, Tools, OBS Director, an operator picks it from the list of allowed devices (**Make it the controller**), or chooses **Let every device control** (the default, as before; nothing is stored then). The choice is kept in the plugin's config as `controller`, and forgetting that device clears it.

- `welcome` carries `"canControl": true|false`. A plugin before 0.12.0 doesn't send it, and an app treats a missing field as `true`.
- When the choice changes, the plugin sends each connected device `{"type":"event","event":"control","data":{"canControl":false}}`.
- `record.start`, `record.stop`, `record.pause`, `record.resume` and `stream.stop` from any other device answer `error:"not_controller"`. Every other command, and listening, clipping and the desk, work for all.
- Apps hide the buttons for these when `canControl` is false, and show a lock.
- **Clip list (0.17.0):** `welcome` and the `control` event also carry `"canSendClipList": true|false` and `"hasController": true|false`. Only the chosen controller may send `clips.write`; while no controller is chosen ("Let every device control"), nobody may. Others get `error:"not_controller"`, or `error:"no_controller"` when none is chosen. Plugins before 0.17.0 don't send `canSendClipList`, and an app then treats it as equal to `canControl`. The controller's app sends its list automatically, or only when someone taps Send to PC on an OBS recording's sheet, as its Settings say.

- **Listeners and lists (0.23.0):** `welcome` and the `control` event also carry `"canSendLists": true|false`, and `welcome` carries `"users": true`. A device that isn't the controller (a *listener*) may send its clip list, or suggest a clip, only when the booth has allowed it on the PC app's Users page (the device's `lists` setting). While no controller is chosen nobody may, and the controller itself always says false here because it uses `list.sync`. Without the right, `list.suggest` answers `error:"not_allowed"`. Plugins before 0.23.0 don't send `canSendLists`; an app then treats every listener as allowed.

### Status (plugin → app, every 250 ms)

```json
{"type":"status","t":1795365974000,
 "rec":{"active":true,"paused":false,"fileTimeMs":2331000,"file":"2026-11-22 20-35-39.mp4","nextName":"2026-11-22 21-14-02","container":"mp4","bytes":11660000000,"diskFreeMB":421888},
 "stream":{"active":true,"durationMs":6128000,"kbps":5940.2,"dropped":214,"total":367680,"congestion":0.0},
 "pc":{"cpu":18.4,"fps":60.0,"renderLag":0,"encodeLag":0},
 "scene":"Speaker wide"}
```

`fileTimeMs` is the position in the recording file: time since the recording started, minus time spent paused. `nextName` is the name OBS would give a recording started now, from its Filename Formatting setting, without the extension; clips made while OBS isn't recording take it (added in 0.9.0).

### Commands (app → plugin)

```json
→ {"type":"cmd","id":7,"cmd":"record.stop","args":{}}
← {"type":"result","id":7,"ok":true}
```

| Command | Args | Does |
| --- | --- | --- |
| `record.start` | | Starts recording. From 0.12.0 only the controller may send this (see *The controller*) |
| `record.stop` | | Stops recording; the plugin remembers who asked |
| `record.pause` / `record.resume` | | Pauses or resumes |
| `stream.stop` | | Ends the stream. From 0.12.0 only the controller may send this (see *The controller*) |
| `audio.start` | `port` | Starts sending the mix to this device's IP on `port`; result has `rate`, `channels`, `frames`, and `resend: true` from 0.9.3 |
| `audio.resend` | `from`, `count` | Sends packets `from` .. `from` + `count` − 1 again (at most 400), from the last 30 s the plugin keeps. Result has `from` and `packets`: the packets still held, whole and in order, joined and base64-encoded. Error `not_listening`, `bad_range`. Added in 0.9.3 |
| `audio.stop` | | Stops the mix to this device |
| `video.start` | | Result has `token`, `port`, `width`, `height` for the video channel |
| `video.stop` | | Closes this device's video channel |
| `chapter.add` | `name` | Writes nothing and answers `ok:true`, from 0.34.0: nothing marks a recording, the clip list beside it does. Apps before 0.34.0 may still send it |
| `clips.write` | `file`, `edl`, `csv`, `xml`, `fcpxml` | Saves the clip list next to the recording as `<name>.edl`, `<name>.csv`, `<name>.xml` and `<name>.fcpxml`, each replaced whole; a field left out writes nothing and leaves that file as it is. `xml` (Premiere) and `fcpxml` (Final Cut) are from 0.34.0: in them the plugin replaces the token `{{RECORDING_URL}}` with the recording's file URL, percent-encoded and XML-escaped (`file://localhost/C%3a/…` in `xml`, `file:///C:/…` in `fcpxml`). `file` is the recording's file name only, and must be a recording the plugin saw OBS make (it keeps the newest 500 in `recordings.json` in its config folder, so they survive OBS restarting) or a video file of that name in OBS's recording folder (`error:"unknown_recording"` otherwise). At most 1 MB each for `edl` and `csv`, 4 MB each for `xml` and `fcpxml` (`too_large`, and nothing is written); one message is at most 12 MB, from a device that has been let in (256 KB before that), and the unfinished messages of all connections together at most 32 MB, past which the one that asks for more is refused (64 KB over the browser's WebSocket: the browser sends the four in one message when they fit, else one message for each). `welcome` carries `"clipFiles":["edl","csv","xml","fcpxml"]` from 0.34.0; without it only `edl` and `csv` are written. Result has `files` (the names written) and `pc`. From 0.17.0 only the controller may send it (`error:"not_controller"`, or `"no_controller"` while none is chosen). Added in 0.5.0; older plugins answer `unknown_command` |
| `recording.aac` | `file` | Saves the sound of a finished recording as AAC, as `<name>.m4a` next to it: OBS's AAC track is copied as it is; other sound is encoded at 192 kb/s. `file` as for `clips.write`. Result has `state`: `"converting"` (then `aac.progress` and `aac.ready` or `aac.failed` follow) or `"ready"` with the fields of `aac.ready`. Errors: `still_recording`, `unknown_recording`, `recording_missing`, `busy` (another one is being made), `aac_unavailable` (OBS's FFmpeg isn't the version the plugin was built for). Added in 0.9.0. From 0.10.0 the plugin makes the copy itself when a recording stops, so this usually answers `"ready"` at once; a request queues it first if it isn't made yet |
| `recordings.list` | `since` (ms, optional) | Result has `recordings`, the plugin's catalog (newest 500, kept across OBS restarts), each with `file`, `startedAt`, `durationMs`, `endedAt` (when OBS stopped it, after a pause later than `startedAt` + `durationMs`; 0 = not known; from 0.40.0), `aac` (`state`: `none`, `making`, `ready`, `failed` or `deleted`; `bytes`, `sha256`, `track`, `trackMatchesLive`, `madeAt`, `keepUntil` (0 = for ever), `token` when ready, `error`; never a path), `syncWanted` (this device marked it) and `synced` (this device confirmed a verified copy); and `port`, the web port. With `since`, only entries changed or started after it. Added in 0.10.0 |
| `recording.sync.want` | `file`, `want` (bool) | Marks or unmarks the recording "Sync when it stops" for this device; allowed while it is still recording. Marking a finished recording with no copy yet queues one. Result is its catalog entry, as in `recordings.list`. A copy a device marked is never deleted before that device confirms it. Added in 0.10.0 |
| `recording.sync.done` | `file`, `sha256` | Confirms this device has a verified copy. Error `sha256_mismatch` if it isn't the catalog's. Added in 0.10.0 |
| `recording.aac.cancel` | `file` | Stops making it; `aac.failed` follows with `error:"cancelled"` |
| `desk.send` | `id`, `text` | Posts a message in the desk chat (up to 1000 characters, line breaks kept). `id` is the app's own message ID (letters, digits, dashes, up to 64); sending the same `id` again doesn't post twice. Result has `id` and `at` |
| `desk.seen` | `ids` (up to 500) | This device has now seen these messages (Desk is open on screen). Its own messages are skipped; each device counts once |
| `desk.history` | | Result has `messages`: the chat so far in this OBS session (up to 500), each as in `desk.message` |
| `desk.feed` | `text` | Adds a line to the dock's activity feed |

### Desk chat

Since 0.7.0 the desk is a group chat. The OBS dock, every phone and every browser see every message. The plugin keeps the conversation for the OBS session and tells each device which messages are its own (`mine`), without ever sending out a device's ID. The desk writes from the dock, and its messages have `desk: true`.

A ping keeps the line warm: `{"type":"ping","t":…}` gets `{"type":"pong","t":…}`.

### Events (plugin → app)

```json
{"type":"event","event":"record.stopped","data":{"by":"","file":"2026-11-22 20-35-39.mp4"}}
```

| Event | Data |
| --- | --- |
| `record.started` | `by`: the device that asked, or empty if started in OBS |
| `record.stopped` | `by`, `file` |
| `record.paused`, `record.resumed` | |
| `stream.started`, `stream.stopped` | |
| `scene.changed` | `scene` |
| `aac.progress` | `file`, `percent` (0–100) while a recording's sound is being saved as AAC |
| `aac.ready` | `file`, `token`, `port` (the web port), `bytes`, `name` (`<name>.m4a`). Fetch it with `GET /aac/<token>` on that port. From 0.10.0 also `sha256`, `track` (the OBS track, 1-6, the sound came from), `trackMatchesLive` (it is track 1, the mix the phones hear) and `durationMs`, and sent to every device when the plugin makes a copy as a recording stops |
| `aac.failed` | `file`, `error` (`cancelled`, `no_audio`, `open_failed`, `write_failed`, `recording_missing`, `aac_unavailable`, …) |
| `desk.message` | A new chat message, to everyone connected: `id`, `from` (the sender's name, or "Desk"), `text`, `at` (ms), `desk` (written in OBS), `mine` (sent by this device), `seen` (someone has seen it), `seenBy` (who: `{name, desk, at}`) |
| `desk.seen` | `ids`: messages now seen; `by`: who saw them ("OBS desk" for the dock); `desk`: true when it was the dock; `at`: when. Sent when the dock is showing with OBS in front, or a phone or browser has Desk open. The sender's ticks turn blue, and each message's `seenBy` lists `{name, desk, at}` |

The app raises "Recording stopped on the OBS PC" when `by` is not this device.

## Booth list (added in 0.18.0)

Each OBS recording has one **official clip list**, kept on the PC in `%LOCALAPPDATA%\OBS Director\lists\`. It holds the controller's clips, and other devices' clips once the controller accepts them. The plugin numbers the clips, so two devices' numbers never clash, and remembers who made each one. `welcome` carries `"cutter": true` from a plugin that keeps the list; apps hide all of this without it.

A clip, as devices send it and as the plugin sends it back, in the recording file's own milliseconds:

```json
{"id":"c-81f2","from":600000,"to":660000,"skips":[[620000,631000]],"title":"Welcome","tags":["Announcement"],
 "n":1,"by":"Ada's phone","byId":"…","state":"official","sig":"9c1e…","edited":false,"joinedInto":""}
```

- `skips`: parts cut out of the middle (Cut out in the editor), inside the clip, in order, at least 0.1 s each, at most 50. The video, the playback and the lists leave them out.
- `n`, `by`, `byId`, `state`, `sig`, `edited` and `joinedInto` come from the plugin. `state` is `official`, `suggested`, `hidden` (put aside), `dismissed` (not taken) or `removed`. `sig` changes whenever the times, cut-outs or title change, so a video made from an older `sig` is out of date. `edited` is true when the one who made it changed it after the controller accepted it (accepting it again clears it); `changedAt` is when the clip last changed, in ms since 1970 (from 0.19.0; before it, `edited` held that time).
- A clip is 0.1 s to 6 hours long, with at least 0.1 s left after its cut-outs (`error:"bad_times"`), and a recording holds at most 500 (`too_many`).

| Command | Args | Does |
| --- | --- | --- |
| `list.get` | `file` | Result `{file, clips, video}`: every clip of that recording's list, whatever its state, and the recording's picture (`video`, see Videos; left out while unknown) |
| `list.sync` | `file`, `clips` | Controller only. Its own clips in this recording, all of them: added or updated, and its official clips that aren't sent any more taken off. Result `{file, clips}`. The controller's app sends this before `clips.write`, then writes the official list as the .edl and .csv |
| `list.suggest` | `file`, `clip` | Offers a clip. From the controller it goes straight on as official; from anyone else it waits as `suggested`. The one who made a clip may send it again with new times, also after it was accepted (`edited` turns true); anyone else's id answers `not_yours` |
| `list.set` | `file`, `id`, `state` | Controller only: `official` (accept, or bring back), `hidden` (put aside, or Keep only the other one), `dismissed`, `removed` |
| `list.join` | `file`, `ids` | Controller only: one clip from the first's start to the last's end, keeping the first's number; the others get `joinedInto` and are hidden |

| `list.submit` | `file`, `clips` | A listener's own clip list for one recording, from 0.23.0. It doesn't touch the official list: the PC app shows it under the listener's name on the Users page, and the booth adds what it wants. Up to 200 clips; sending again for the same recording replaces the last one, an empty `clips` removes it, and the PC keeps the latest 30 lists per device. Result `{file, sent, clips}` (the count). Errors: `use_sync` (from the controller), `not_allowed`, `no_controller`, `unknown_recording`, `empty_list`, `write_failed` |

Every change answers the list and also goes to everyone as the `list.changed` event, `{file, clips, video}`. From 0.34.0 it is also sent when the picture of a recording that `list.get` answered without one has been found. From 0.19.0 the plugin also sends `list.changed` when Clip Cutter's editor saves a clip: it notices the list file change on disk within 2 seconds. Errors: `unknown_recording`, `not_controller`, `no_controller`, `unknown_clip`, `not_yours`, `bad_clip`, `bad_times`, `bad_state`, `too_many`, `write_failed`.

**What the apps do with it.** A device that isn't the controller offers a clip only when someone taps **Suggest to the booth**, unless its Settings say Automatically. After that, the clip goes again by itself each time it changes, and on reconnecting. A clip made while the device was offline goes when it reconnects only when Automatically is on; a tap on Suggest while offline only says to connect first. The controller's own clips go by `list.sync`. Whenever the list changes (a suggestion accepted, two clips joined), the controller's app writes the official list beside the recording again with `clips.write`, without syncing.

## Videos and Clip Cutter (added in 0.18.0)

**Clip Cutter** is a separate Windows program installed with the plugin (`obs-director\clip-cutter\clip-cutter.exe`). It cuts the real video of a clip out of the OBS recording with FFmpeg, at full quality, and saves it in `Videos\OBS Director` as `<date> <number> <title>.mp4`. The plugin starts it in the background (`--background`) 8 seconds after OBS loads, if it isn't already running. It works through a video queue of job files and keeps going after OBS closes; a video it was making when the PC went off carries on from the last finished piece.

| Command | Args | Does |
| --- | --- | --- |
| `video.request` | `file`, `clipId`, `clip` (optional), `piece` (optional) | Asks for the video of a clip on the booth list, or, with `clip`, of a clip that isn't on it. Every video starts as soon as those ahead of it are done, also while OBS records; only a stream holds the list (see `app` in `video.jobs`). Older apps send `when`: it is accepted and ignored, and every job's and request's `when` is `"now"`. Result `{state:"queued", already, job}`, or `{state:"waiting_approval", request}` when the controller must say yes first. From 0.34.0 one video is one job: asking again for the same clip as it stands, while its job is `waiting`, `paused`, `cutting` or `checking`, answers that job with `already:true`; if the clip changed since and the old job hasn't started, the new one takes its place. Pieces with other times are other jobs. A `done`, `failed` or `cancelled` job never stands in the way. `welcome` carries `videoOnce:true`. From 0.23.0 only the controller may ask (`no_controller`, `not_controller`). A normal video has a little extra time at each end (Clip Cutter's margin setting). With `piece:true` and a `clip`, it is a *piece*: a part missing from a video already on the phone, cut with no extra time and kept in `pieces\<id>.mp4`, not in Videos |
| `video.fetch` | `job`, `quality` (`original` or `full`; `720`, `1080` from 0.28.0; `1440`, `480`, `360` from 0.34.0) | Controller only, from 0.23.0: brings a finished video to the phone. `full` answers `{state:"ready", token, port, size, name}` at once. A number is the length of the picture's shorter side (a portrait video is scaled by its width), sides even. At or above the video's own shorter side the answer is the video itself, as for `full`: nothing is copied or enlarged. Below it the PC app first makes a copy (a job of kind `phone`, id `<job>-<size>`) and the answer is `{state:"making", job}`; ask again, for the same `job` and `quality`, once that job is done. The phone downloads with `GET /video/<token>` on the web port; a token lasts 6 hours, and only while the file is the one it was given for (else 404: ask again). `welcome` carries `videoSizes:true` from 0.34.0. Errors: `no_controller`, `not_controller`, `unknown_job`, `not_ready`, `write_failed` |
| `video.order` | `ids` (job ids, the first to be made first; at most 500) | Controller only, from 0.49.0: the order the PC makes its videos in. Jobs that wait or are paused take, in this order, the places those same jobs hold now; one being made, finished, failed or gone is left out without an error, and every other job keeps its place. It is the same order the PC app's own list has. Answers `{jobs}`, and everyone gets `video.jobs`. `welcome` carries `videoOrder:true`. Errors: `no_controller`, `not_controller`, `bad_order`, `busy` (the PC app is saving: try again), `write_failed` |
| `video.decide` | `rid`, `approve` | Controller only: approves or declines a request. `unknown_request` if it was already answered |
| `video.settings` | `approval` (optional) | Controller only, to change it: whether others' requests wait for its approval (on by default). Result `{approval}`, also sent to everyone as `video.settings` |
| `video.list` | | Result `{jobs, requests, approval, app}`; `app` as in `video.jobs` |

A job: `{id, file, clipId, n, title, by, sig, state, progress (0–1), when, order, output, error, errorCode, missing, warning, created, updated, finished, kind, of, height}` (`kind` is left out for a clip's own video; `"piece"` is a missing part of a phone's video, asked for with `video.request`'s `piece: true`; `"phone"` is a smaller copy made for `video.fetch`, with `of`, the job it is a copy of, and `height`, its size), where `state` is `waiting`, `cutting`, `checking`, `done`, `failed`, `missing` (the recording isn't where it was; Clip Cutter has Find recording…, or, see below, the video isn't there), `paused` or `cancelled`. `finished` is when the video was made (ms since 1970; 0.43.0 on, `updated` stands in for it before). `when` is always `"now"` (kept for apps before 0.37). The PC app takes the jobs it was given an order for first (`order`, from 0, set by moving them), then the oldest; while OBS streams it starts none, if its Settings say so (one being made is carried on to its end). A request: `{rid, file, clip, when, by, at}`. The controller's own requests, and everyone's while approval is off, go straight to the video queue. `welcome` carries `videoApproval`.

**What went wrong (0.34.0).** A job that didn't work carries `errorCode` and `error`: one or two plain sentences (under 300 characters, no path longer than a file name, no tool words) with the exact reason, the place in the recording as `01:20:15`, lengths as `0:45`, and what to do next where something helps. Show `error` as it stands, and treat a code you don't know as `other`. The PC app finds each reason by looking at the file, folder or drive; it doesn't guess from ffmpeg's words, which stay on the PC (the status file's `detail`, and `cutter\work\log.txt`, about 512 KB at most).

| `errorCode` | Why |
| --- | --- |
| `nothing_captured` | Nothing of the clip was recorded: it begins after its recording ends, or lies wholly in a gap |
| `not_captured` | A `piece` job only: part of the piece isn't there (a piece is never made shorter) |
| `piece_damaged` | The recording is damaged and no playable video comes out (or, with the recording reading fine, no clean copy of a part could be made) |
| `recording_no_picture`, `recording_no_sound` | `recording_no_picture`: no picture anywhere in the clip, or in the recording at all; `recording_no_sound`: the recording has no sound track |
| `recording_missing` | `state:"missing"`: its drive isn't connected, its folder is gone, or the file was moved, renamed or deleted |
| `recording_unfinished` | An mp4 or mov without its index: the recording was never finished |
| `recording_empty`, `recording_locked`, `recording_unreadable` | The file is empty; it may not be opened, or another program holds it; it can't be read for another reason |
| `too_slow` | Reading took too long, three times |
| `save_failed` | The video can't be saved: the folder or its drive is gone, no permission, another program holds the file |
| `disk_full` | Not enough space, with how much is needed and free in GB |
| `no_sound`, `no_picture` | The video that was made lacks it, though the recording has it |
| `wrong_length` | The made video's length is wrong and none of the above explains it |
| `video_missing`, `video_unreadable` | A `phone` job: the video to copy is gone, or can't be read |
| `nothing_left` | The cut-out parts leave nothing of the clip |
| `tools_missing` | ffmpeg or ffprobe isn't there |
| `other` | ffmpeg stopped and no reason was found |
| `still_recording` | Not a failure: `state:"waiting"` while OBS hasn't written the clip's end yet; it is tried again by itself, and other videos are made meanwhile |

A job waiting for disk space (also when the disk fills while it is being made) is `waiting` with `errorCode:"disk_full"` and words beginning "Waiting for space on the PC", and carries on by itself; one that needs more than the whole drive is `failed`. A message past the size limits below is answered `{type:"error", code:"too_large", message}` and the connection closed. A status written before 0.34.0 is given a code and a plain sentence when it is read.

**Part of a clip not recorded.** What was captured is made. A clip that runs past the end of its recording (OBS stopped, or the file was cut off), has a gap in it (a lagging OBS, a damaged stretch), or has a stretch with no picture or no sound, is `state:"done"` with `"missing":[{"from":ms,"to":ms}]`, as places in the recording, and `"warning"`, one plain sentence to show as it stands:

- "The last 0:45 of this clip isn't in the video: the recording stopped at 01:20:15." ("stops at" where that was only found by reading the file)
- "0:05 of this clip isn't in the video: the recording has a gap between 01:20:15 and 01:20:20." (or "is damaged between …")
- "0:05 of this clip has no picture: the recording has none between 01:20:15 and 01:20:20." (or "no sound")
- "In all, 0:09 of this clip isn't in the video: the recording has 2 gaps between 01:20:15 and 01:31:00."

Where a clip comes from two or more recordings, each entry of `missing` also has `"part"` (0, 1, … in the clip's order of recordings), and its places are in that recording's own time. Both are absent when nothing is missing, or under 1 s. The video may or may not keep a gap's time (the picture standing still); sound and picture stay together across it. The extra time at the ends is left off silently and never counts as missing. A smaller `phone` copy carries the same two. They are kept across restarts and written afresh by a new run.

**Waiting for OBS (0.34.0).** A clip whose end OBS hasn't written yet waits. A plain `.mp4` or `.mov` has no index until OBS stops, so it can't be read at all while recording: its clips wait as `still_recording`, with words that say so (mkv, fragmented and hybrid mp4 are extracted from while they are written). It is made from what there is when OBS stops (or goes silent for 15 s). Where only its last 15 s are unwritten, also when the recording is paused or the file hasn't grown for 2 minutes. Where more is unwritten the clip hasn't ended: a pause is waited out, and it is given up on only when `paused` is `false` and the file hasn't grown for 2 minutes. Without `paused` in `state.json` such a clip waits until OBS stops.

**Pieces (0.34.0).** A video is cut in pieces under `cutter\work\<id>`, each with a `.times` list of the packets the recording had there, written by the same run (nothing is read of the recording before cutting beyond its header). Each run of ffmpeg writes a file of its own name, and on Windows ffmpeg and ffprobe are in a job object that ends them when the PC app ends. No piece is used until ffprobe has read it through (also one left from before a pause or restart): a bad one is made again, by the graphics card, then the processor, and a fast copy then by an exact cut; only then does the job fail; where the recording isn't H.264 and can't be copied, the whole clip is cut exactly instead. A join that fails checks every piece and is tried once more.

**Whose video it is (0.34.0).** A finished video never takes another clip's file name: that one gets ` (2)`. An earlier video of the same clip is renamed ` (earlier 1)`, and the jobs that had it follow. Before 0.34.0 two clips could get one name, and the earlier job went on pointing at the later clip's video. Such a job is shown as `missing` with `reason:"video"` and no `output`, unless the file's time shows that it wrote it; its phone copies are dropped. It is asked for again like any other.

**The picture (0.34.0).** A job, and `list.get` for a recording, may carry `"video": {"w":1920, "h":1080, "fps":29.97, "fpsNum":30000, "fpsDen":1001, "bytes":123456789}`: `w` and `h` as shown (rotation applied), and `bytes` only on a job whose output is finished, the size of that file. The whole object is left out while unknown. The PC app finds it with ffprobe, one video at a time and whatever its list is doing: a job's recording as soon as the job is taken in, a recording `list.get` asks about, and each finished video. One that can't be read yet (still being written) is tried again. A `phone` copy's `video` is known once it is made. A copy that turns out to be no smaller than asked for is not made: its job is `done` with the extracted video as its output. It is found only while the PC app runs.

| Event | Data |
| --- | --- |
| `list.changed` | `{file, clips, video}` |
| `video.requests` | `{requests}`: the requests still waiting for the controller |
| `video.jobs` | `{jobs, app}`: every job, when any of them or the PC app changed (the plugin looks every 2 s). From 0.34.0 `app` is `{running, paused}`: whether the PC app is open, and whether it is holding its list (paused by hand, or while OBS streams). From 0.37.0 it also has `waitsFor:"stream"` while the open PC app holds its list because OBS streams; left out when paused by hand (that wins), when OBS doesn't stream, and when the PC is set not to wait |
| `video.ready` | A job that has just finished. The one who asked and the controller are told |
| `video.settings` | `{approval}` |

### Pictures from a recording (added in 0.19.0)

| Command | Args | Does |
| --- | --- | --- |
| `recording.frames` | `file`, `times` (1 to 24 times in the recording, ms), `width` (160–3840 pixels, default 1080) | Result `{port, frames:[{at, token}]}`. Each token fetches one picture from the web port: `GET /frame/<token>` answers a JPEG of the recording at that time, made by FFmpeg (no wider than the recording). Tokens last an hour. Errors: `unknown_recording`, `bad_range` |

Clip Studio uses it for **From the recording**: about eight pictures spread over the clip.

The plugin and Clip Cutter share one folder, `%LOCALAPPDATA%\OBS Director`: `lists\`, `requests.json`, `cutter\jobs\<id>.json` (written only by the plugin), `cutter\status\<id>.json` (written only by Clip Cutter), `cutter\state.json` (the plugin says every 2 s whether OBS is recording or streaming, and may say `paused`; older than 15 s means OBS is closed), `cutter\settings.json`, `cutter\clip-cutter.lock`, `media\<recording>.json` (that recording's picture, written by Clip Cutter) and `media\wanted\<recording>.json` (one asked for, written by whoever answered `list.get`).

## Audio (UDP, plugin → app)

The program mix (mix 1), converted to 48 kHz stereo 16-bit, in 5 ms packets of 240 frames:

| Offset | Type | Field |
| --- | --- | --- |
| 0 | char[4] | `ODA1` |
| 4 | u32 | sequence number |
| 8 | u64 | recording file time of the first sample, µs (0 when not recording) |
| 16 | u32 | sample rate (48000) |
| 20 | u16 | frames in this packet (240) |
| 22 | u8 | channels (2) |
| 23 | u8 | flags: bit 0 recording, bit 1 paused |
| 24 | s16[] | interleaved PCM |

984 bytes per packet, 200 packets a second, about 1.6 Mb/s. Because every packet carries its file time, the app knows exactly which moment of the recording is coming out of its speaker, which is how the app maps its clips onto the recording. Clips themselves are timed against the app's own session clock (samples received since the session began), so they work whether or not OBS is recording; the recording flag and file time in each packet record which stretches of the session OBS was recording. A gap in sequence numbers is a lost packet. What you hear plays it as a short gap. The saved session audio (what clips are cut from) waits for it instead: the app asks for the missing packets with `audio.resend` over the control channel, which doesn't lose things, and puts them back in place; a gap still empty after 5 s, or when the connection drops, is saved as silence at once, so the saved audio stays lined up with the recording. With no losses nothing waits.

## Live output (TCP 4468)

The app sends the token from `video.start` and a newline. The plugin then sends frames:

| Offset | Type | Field |
| --- | --- | --- |
| 0 | char[4] | `ODV1` |
| 4 | u32 | payload length |
| 8 | u8 | flags: bit 0 codec config (SPS/PPS), bit 1 keyframe |
| 9 | i64 | presentation time, µs |
| 17 | bytes | H.264 Annex B |

The stream is 640×360, x264 baseline with no B-frames, 1.2 Mb/s, one keyframe a second, at about 24 fps (the canvas frame rate divided down). The encoder runs only while at least one device has the video channel open. A slow device has non-key frames dropped rather than building up delay.

## Synced recording copies (added in 0.10.0)

When OBS stops a recording, the plugin makes an AAC copy of its sound next to it, one at a time and never while OBS records. It takes the audio stream that carries track 1, the mix the phones hear (OBS writes a recording's tracks in ascending order, read from its output settings when the recording starts); if track 1 isn't recorded it takes the best stream and says `trackMatchesLive: false`. It keeps `catalog.json` in its config folder (written whole or not at all) with each recording, its copy's size, SHA-256 and token, and which devices want it and have it. Copies are deleted after the time set in Tools, OBS Director (7 days, 30 days or Forever), checked at start and hourly, but never one a device marked and hasn't confirmed, and never the recording itself.

The app marks a recording with `recording.sync.want` (from Settings' default when it starts, or the switch on Monitor's recording row, or Sync to this phone afterwards). It fetches the copy on `aac.ready` or when `recordings.list` shows it ready, into `<name>.m4a.part`, resuming with `Range` and `If-Range`, checks its size and SHA-256 against the catalog, and then sends `recording.sync.done`. It waits while you listen during an OBS recording, keeps to 8 Mb/s otherwise, and stops for 10 s after a dropout in the live mix. A plugin before 0.10.0 answers `unknown_command`, and the app falls back to `recording.aac` as before.

The phone app puts a synced copy from track 1 into the session itself (no protocol change). Once a session has ended and every recording of it that was marked has arrived, failed or gone, it makes one new sound for the whole session: OBS's where OBS recorded it, the phone's own elsewhere, and, where a Wi-Fi drop's lost minutes were recorded (two stretches of one file next to each other whose file time runs ahead by more than 250 ms and at most 11 minutes), those too. It lines the copy up with its own sound at both ends of each stretch (loudness envelopes cross-correlated over ±500 ms, refined at full rate, accepted at 0.6 or more), halving where the two ends differ by more than 20 ms. The new file is checked against its sources before the old pieces go; then the downloaded copy goes too, once every session with a part of it has it. The phone keeps calling it synced and has already sent `recording.sync.done`, so nothing changes for the PC. Clips repaired one at a time by earlier versions (0.11.0 on) keep that sound.

Times the phone sends in a recording (`list.sync`, `list.suggest`, `video.request`, `clips.write`) count the lining up, so they can differ by some milliseconds from what it sent before; a move of at most 500 ms from lining up alone isn't treated as a change, and nothing is sent or cut again for it.

### Copies made for a phone (0.28.0)

The extracted video, at the recording's own quality, is the only copy kept, until someone deletes
it. A smaller copy made for `video.fetch` (`phone/<job>-<size>.mp4` in the
booth folder; H.264 at constant quality, capped at 12, 8, 4, 2 and 1 Mb/s for 1440, 1080, 720,
480 and 360, AAC at 160 kb/s from 1080, 128 at 720 and 96 below) is deleted a minute after it has been sent whole, or after a day if nobody came for
it, with its job; asking again makes it afresh. A phone that already has a clip's video in the same
or a better quality doesn't download it again.

## The PC app without OBS (added in 0.28.0)

While OBS runs, the plugin answers the phones. Once OBS has been closed for 5 seconds, the
OBS Director PC app (clip-cutter.exe) answers the part that doesn't need OBS, on its own ports,
and steps aside the moment OBS opens again:

How it knows: the plugin writes `cutter/state.json` every 2 seconds, and a state older than 15
seconds means OBS is closed (a crash). When OBS closes normally the plugin writes one last state
with `"at":0` and nothing recording or streaming, so the PC app takes over after its 5 seconds.

**The phone** tries both control ports, 4466 and 4476. When the PC closes the connection itself
it tries the other one at once, and while nothing was recording or being clipped it says the
connection is lost only if neither has answered after 12 seconds. A PC it has been on before is
never given up on: it tries both ports with a pause growing to 10 seconds, and follows the PC's
beacon (same `id`) to a new address. It does so by itself when the app comes to the front,
unless the person disconnected or a refusal or a PIN is waiting.

- **Beacon** on UDP 4467, every 2 seconds, as the plugin's but with `"port":4476`, `"obs":""` and
  `"pcApp":true`. It uses the PC id and address the plugin writes to `users.json` (`pcId`,
  `address`), so phones see the same PC. It doesn't answer probes.
- **Control** on TCP 4476, the same newline-delimited JSON. Only phones OBS already allowed (in
  `users.json`) are let in; any other gets `{"type":"error","code":"obs_closed","message":…}`.
  `welcome` carries `"obsClosed":true`, `"canControl":false` and `"videoPort":0`; `status` comes
  every second with nothing recording or streaming and `"obsClosed":true`.
  It answers `list.get`, `list.sync`, `list.suggest`, `list.set`, `list.join`, `clips.write`,
  `video.request`, `video.order`, `video.fetch`, `video.decide`, `video.settings` and `video.list`, and sends
  `list.changed`, `video.requests`, `video.jobs` and `video.ready`. Anything else answers the
  error `obs_closed`.
- **Videos** on TCP 4478: `video.fetch` answers `"port":4478` and `GET /video/<token>` serves the
  file, resuming with `Range`, as the plugin's web port does.
- **The browser version** on TCP 4470, the plugin's own web port, so an open page or a bookmark
  keeps working: the same page (`/`, `/app.js`, … from `src/web/web.qrc`), `/ws` with the same
  messages as TCP 4476 in WebSocket text frames, and `/video/<token>`. `/aac/` and `/frame/` need
  OBS and answer 404. The same host-name and origin checks apply as with the plugin. The page shows
  that OBS is closed and leaves listening, the picture and the desk off. The PC app lets go of
  4470 as soon as it sees OBS open; the plugin, finding 4470 busy when it starts, tries again every
  second until it has it.

**When it starts** is the person's choice in its Settings (`startWhen` in `cutter/settings.json`):
`windows` (with Windows, into the taskbar), `obs` (the plugin starts it, into the taskbar, 8
seconds after OBS loads) or `manual` (only when opened; the plugin still starts it when a video is
waiting to be made). `startWithWindows` is kept in step for older plugins.

**Backups:** once a day the PC app writes `OBS Director backup <date>.obsdbackup` (JSON:
`kind`, `version`, `made`, `files`, the booth folder's settings, users, lists, PIN, waiting jobs and
`plugin-config.json`) to `Documents\OBS Director backups` or a folder the person chose, and keeps
the last 14. The plugin writes `plugin-config.json` (its allowed devices, controller and PC id) to
the booth folder whenever it saves, and takes its devices from there when its own config has none,
so a reinstalled OBS or a restored backup brings them back. On a fresh install the PC app offers to
put back the newest backup.

The phone tries OBS's port and the PC app's port in turn when a connection drops or fails, so it
follows the PC as OBS is closed and opened. Windows Firewall gets TCP 4476 and 4478 with the
plugin's ports (4470 is already open for the plugin).

## The browser version (TCP 4470)

Added in 0.6.0. The plugin serves a small web app from its own resources (`src/web/`) and speaks the same protocol to it over a WebSocket, so a browser on any computer on the network can do what the phone app does.

### HTTP

| Path | What |
| --- | --- |
| `/` | The page |
| `/app.js`, `/app.css`, `/icon.svg` | Its script, styles and icon |
| `/ws` | The WebSocket (below) |
| `/frame/<token>` | A picture of a recording (`image/jpeg`), from `recording.frames`. `500` when FFmpeg couldn't make it |
| `/video/<token>` | A finished video (`video/mp4`), from `video.fetch` (0.23.0). It can be resumed like `/aac/` |
| `/aac/<token>` | A recording's AAC copy (`audio/mp4`, with `Content-Length`, sent in pieces). The token comes only to paired devices, in `aac.ready` and `recordings.list`, and is kept across OBS restarts. From 0.10.0 it can be resumed: `Range: bytes=N-` gets `206 Partial Content` with `Content-Range` (a start past the end gets `416`); every reply has `Accept-Ranges: bytes` and `ETag: "<sha256>"`, and with `If-Range: "<sha256>"` a copy that was made again since is sent whole (`200`), so it isn't added to an old half |

- **Methods:** only GET; anything else gets 405.
- **Request size:** at most 8 KB, which must arrive within 10 s.
- **Host check:** a request is answered only if its `Host` is an IP address, `localhost`, or the PC's own name (also with `.local`, `.lan` or `.home`); anything else gets 421. That stops a website elsewhere from reaching the plugin by pointing its own name at the PC (DNS rebinding).
- **Headers:** every response says `Cache-Control: no-cache`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` and `Referrer-Policy: no-referrer`.
- **Content Security Policy:** the page has a strict one, so it can load nothing from anywhere else and can only connect back to the same address.

### WebSocket (`GET /ws`)

A standard WebSocket (RFC 6455, version 13). If the request carries an `Origin`, it must be `http://` plus the same `Host`; otherwise 403. So only the plugin's own page can open it, not a page from another site in the same browser.

- **Text frames** carry the same JSON messages as TCP 4466, one per frame, with no newline. The same rules apply:
  - the browser says `hello` within 10 s, with its own random `deviceId`
  - OBS asks **Allow** once
  - the browser then gets `welcome`, `status`, `result`, `event` and `pong`
- **Frame size:** the browser's frames must be masked, unfragmented and at most 64 KB. Anything else closes the connection.
- **Ping and close:** `ping` frames get `pong`, and `close` is answered.

Two commands work differently for a browser:

| Command | Args | Does |
| --- | --- | --- |
| `audio.start` | `ws: true` | Sends the mix over this WebSocket instead of UDP. Each binary frame is one 5 ms audio packet, exactly as in the UDP layout below. A browser that falls 256 KB behind skips packets rather than drifting. |
| `video.start` | `ws: true` | Sends the live output over this WebSocket instead of TCP 4468. Each binary frame is one `ODV1` frame as on TCP 4468, starting from the next keyframe (codec config always goes through). A browser 1 MB behind skips to the next keyframe. |

Binary frames are told apart by their first four bytes, `ODA1` (audio) or `ODV1` (video).

The page plays the mix with the Web Audio API, about 120 ms behind. For the live picture, it repackages each H.264 frame as fragmented MP4 for Media Source Extensions, which work on a plain `http://` page. Settings, clips and the saved session audio (Opus, in 30 s pieces in IndexedDB) stay in that browser.
