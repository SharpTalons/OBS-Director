# OBS Director

Monitor and direct an OBS session from your phone, or from a browser on any computer, while volunteers run the PC.

OBS Director has three parts:

- **The OBS plugin** (this repository's root): runs inside OBS on the Windows streaming PC. It sends the recording and stream status, the program mix and a small live picture to your phone over the local network, takes start/stop/pause commands, writes your clips into the recording as chapter markers, and adds a dock in OBS: a group chat between the desk and every phone and browser.
- **The Android app** ([`android/`](android)): listen to the mix, watch record and stream health, start and stop the recording, and mark clips with notes for cutting short videos later.
- **The browser version** ([`src/web/`](src/web)): the same app in Chrome, Edge or Firefox, served by the plugin itself. Open the address OBS shows under **Tools, OBS Director**, on a laptop, the OBS PC or any computer on the same network. Nothing to install.

## What the app does

- **Monitor**: a small OBS recording row (its time and file name, or the name OBS will use next; hold Pause or Stop, tap Start or Resume; after a stop it says how long the recording ran and the file it was saved as; without a connection it says what it last saw instead of looking live), the stream chips, the Clip button, the mix with meters that read like OBS's own (−60 to 0 dB numbered every 10 dB, green, yellow from −20, red from −9, with a peak hold), a volume slider that clicks into place with a vibration at 50% (the mix as set in OBS, also one tap away with **As set in OBS**), listening with about 40 ms of delay on the phone's speaker or wired headphones (about 200 ms on Bluetooth, which needs a bigger cushion to play smoothly), and the live picture when you switch it on (off by default, never in the background). A line under the meter says how the phone's Wi-Fi is holding up. Clips stay whole on a poor Wi-Fi: a stutter you hear is asked for again from the PC (which keeps the last 30 s) and put back in the saved mix that clips are cut from. If the connection drops or the app closes mid-clip, the clip is saved at once and plays without reconnecting; if the phone dies, it is saved from what is on disk when the app next opens.
- **Listening**: plays through whatever your phone is using (Bluetooth, a wired headset, a USB sound card, the headphone jack or the speaker), or pick one in **Settings, Listening, Play through**. **Play a test sound** checks it without OBS. The volume slider runs from 1 to 100% on a loudness scale: 50% is the mix as OBS sends it, 75% is 12 dB louder and 100% is 24 dB louder, for quiet rooms, with a limiter so loud parts don't distort.
- **Clips**: one button, which shows the clip's length while it runs. A clip starts a minute before your tap (so the build-up is in) and ends a couple of seconds after the second tap. Add a typed or spoken note. A clip records the mix on the phone from your tap to your next one, any time you're connected, whether or not OBS is recording; starting or stopping the recording never ends it. It's named after the OBS recording (or the name OBS would give the next one), with its number and note: "2026-11-28 19-02-11 clip 2 – Choir intro". Nothing is written into the recording: the clip list beside it marks your clips for the editor. Playing a clip lowers the live mix (80% by default, up to 100%, in Settings) so you can hear it.
- **Recordings**: two tabs. **Clips** lists every clip by day, each tagged with whether it's in an OBS recording; tap a heading to open or fold it. Every clip has its own Play button, and a player bar shows above the tabs while one plays; tap it for the full player, with the sound to drag through, 5 s skips, Edit and Share. Tap a clip for one sheet with Play, Edit (a full-screen clip editor with a playhead you can place and play from, pinch to zoom, skip 5 s, and a card for each end with −0.5 s, Here and +0.5 s; drag the ends, and each settles in the nearest pause), Note, Share (its audio as .m4a) and Delete, with Undo. **OBS recordings** lists the recordings OBS made while you were connected: export each one's clip list for the editor, and once it stops, **Save as AAC** to have the PC copy its sound to the phone (an hour takes seconds), with a progress bar, then play it here. Switch on **Sync each recording when it stops** and each recording's sound comes to the phone by itself as soon as it ends (see Syncing recordings). The PC remembers its recordings when OBS restarts, so an older one can still be saved. Delete clips from its ⋯ menu, or all of them from the end of the list or Settings; the files on the PC aren't touched.
- **Clip list** (the phone): from a recording's ⋮ menu, send it to the PC, or share it as a file that marks the video in an editor (DaVinci Resolve, Premiere Pro, Final Cut Pro), as plain text or as a spreadsheet. The plugin saves those files next to the recording on the PC (you can have the phone send it only when you say).
- **Stream**: tap **Stream and PC details** (or the stream chip) on Monitor for the stream, the PC (processor, frame rate, lag, disk) and the network, each on its own tab.
- **Clips survive the app closing**: the mix is saved as it comes in, so if the app is closed, killed or the phone switches off in the middle of a clip, the clip is saved the next time the app opens, ending where the saved sound ends (the browser does the same on the next visit). Swiping the app away ends and saves a running clip.
- **Stage mode**: the Stage button in Monitor's top bar (the other screens have no top bar, just their title). A black, dim screen with the time, the meter and a big Clip button, for a phone propped up during a service or a show.
- **Clip Studio on the phone**: make a clip's video your own with words, photos, music and more videos, each on its own layer of the timeline. A video's sound can be unlinked and moved; each sound has its level, mute and fades; layers can be hidden. Export as a new file, or in place of the clip's video.
- **Captions, tightening and sharing**: turn on **Settings › Clips › Automatic captions** and the phone app generates each new clip's captions in British English, on the phone itself (one 490 MB download; other languages are an extra one), and **Generate** on a clip's page does one clip at once. Correct them on the **Captions** page, then choose a look and colours in Clip Studio. Add **captions in another language** on the same page: each language is its own download, the translating is done on the phone, and in Clip Studio it has its own look. **Tighten** on a clip's page cuts out the quiet parts, and **Share** can send the clip's note with the file.
- **A restore file, saved by itself**: the phone app keeps your recordings, clips, notes and times (not the sound) in **OBS Director › Backup**, so **Settings › Storage and backup › Restore my clips** brings them back after the app's data is cleared or it is installed again. After reinstalling, allow access to the phone's storage so it can be found, or choose the file yourself.
- **One folder for your files**: what you save from the phone app goes in one **OBS Director** folder at the top of the phone's storage, in Videos, Clips, Sessions, Clip lists, Clip Studio, Logs and Backup, for players, editors and file managers, offline. Files an older version saved in Movies, Music and Download move there. Without access to the phone's storage it is **Download › OBS Director** instead, or choose a folder of your own (Settings, Files and storage).
- **Outside the app**: the app stays open when you switch to another one, on the page you left. While it listens, clips, plays or saves, a floating bubble shows over other apps: it has the app icon, with a red ring and record badge while a clip is recording; tap it to open the app, drag it anywhere, or drop it on the ✕ to put it away. Long-press the app icon for **Start clip**, **Stage mode** and **Exit OBS Director**. Back from the other tabs goes to Monitor. On Monitor, while monitoring, press Back twice to stop monitoring; otherwise Back leaves the app as on any Android app. To disconnect or close the app, hold the app's mark at the top left. While a clip runs, something plays or a recording's sound is being saved, leaving the app lets that carry on. Swiping the app away from recent apps closes it when none of that is going on.
- **Alerts**: silent mix, clipping, recording stopped by someone else, disk nearly full, dropped frames, connection lost, and the phone's own battery running low. Each one notifies (the phone buzzes even when locked) and shows up as a card in the Desk chat, most with a **Tell the desk** button.
- **Desk**: a group chat with the volunteers at the OBS dock and everyone else connected, laid out like WhatsApp: names, times, and ticks: one grey tick while it is on its way, two grey once the OBS PC has it, and two blue once someone has seen it (the OBS dock, or another phone or browser with Desk open). Long-press your message (click it in the browser) for Message info: who has seen it and when it reached the desk. In the browser with a keyboard, Enter sends and Shift+Enter starts a new line; on a phone, Return starts a new line and the send button sends.
- **Touch sound and vibration**: every tap clicks and buzzes, on the media volume so it is as loud as the phone is turned up. Set the **Touch sound** volume and **Vibration** strength in **Settings, This phone**.
- **Drops**: if Wi-Fi drops, a running clip is saved at the drop, listening pauses, and the app reconnects by itself. OBS keeps recording on the PC throughout.
- **Updates**: each time the app opens it checks this repository's releases. When a newer version is out it asks once, with **Update** and **Ignore**; Update downloads it and hands it to Android's installer, keeping your clips and settings. To check yourself at any time, open **Settings**, scroll to **About**, and press **Check for updates**.

## Syncing recordings

When OBS stops a recording, the plugin makes an AAC copy of its sound on the PC straight away, from the track the phone hears (track 1), and keeps it for the time set in Tools, OBS Director (7 days, 30 days or Forever).

- **Sync when it stops**: turn it on on Monitor's recording row for the recording that's running, or for every recording in Settings, Recording and stream. The copy comes to the phone as soon as OBS stops.
- **Sync to this phone**: in Recordings, OBS recordings, for any recording after it has stopped.
- **It carries on after anything**: Wi-Fi drops, the app closing, OBS closing or the phone switching off. It picks up from where it stopped, and the copy is used only once its size and fingerprint (SHA-256) match the PC's.
- **It never gets in the way of listening**: it waits while you listen during an OBS recording, keeps to 8 Mb/s otherwise, and pauses for 10 s after a dropout.
- A copy a phone marked is never deleted from the PC before that phone has it. With a plugin older than 0.10.0, the app falls back to Save as AAC.
- **Choppy clips are repaired**: once a recording is synced, every clip in it that had dropouts takes its sound from the clean OBS copy, lined up with the live sound to the millisecond and joined to any live part (before OBS started, during a pause) with a 5 ms crossfade. The clip is marked **Clean copy from OBS**; its sheet says how much dropped out, with **Use live sound** to switch back. The live sound is always kept.

## Setup

### What you need

- A Windows 10 or 11 PC (64-bit) with **OBS Studio 33 or later**.
- An Android phone with **Android 10 or later**.
- The phone and the PC on the **same network** (the same Wi-Fi, or the PC wired to the same router).

The plugin is for Windows only.

### 1. Install the plugin on the PC

1. Close OBS.
2. Download `OBS-Director-<version>-Windows-Setup.exe` from the [latest release](https://github.com/SharpTalons/OBS-Director/releases/latest) and run it. Windows asks for permission to make changes, because the plugin is installed for everyone on the PC.
3. Follow the steps. The installer puts the plugin where OBS 33 and later look for plugins, `C:\ProgramData\obs-studio\plugins\obs-director`, and removes any older copy from the legacy locations.
4. Open OBS. You should now see **Tools, OBS Director** in the menu and an **OBS Director** dock (turn it on under **Docks** if it's hidden).

To update, run the newer installer the same way. To remove the plugin, use **Settings, Apps, Installed apps, OBS Director, Uninstall**. Phones you've allowed are remembered, so they still connect after an update.

On the **Windows Firewall** page, keep **Allow phones and browsers on this network through Windows Firewall** ticked. On the last page you can tick **Start OBS Studio**.

If the release notes say the installer isn't code-signed, Windows may show "Windows protected your PC". Choose **More info**, then **Run anyway**.

### 2. Let the phone reach the PC

The plugin uses TCP 4466 (control), UDP 4467 (finding the PC), TCP 4468 (live picture) and TCP 4470 (the browser version).

With **Allow phones and browsers on this network through Windows Firewall** ticked, the installer allows these from local networks only, whether Windows calls the network Private or Public.

It also removes any rule Windows made that **blocks** OBS. Windows makes one when it asks "allow OBS on this network?" and someone presses **Cancel**, or ticks only Private while the network is Public, and a block rule beats every allow rule. If phones still can't connect, run the installer again with that option ticked.

Keep these ports on your local network. Don't forward them to the internet.

### 3. Install the app on the phone

1. On the phone, open the [latest release](https://github.com/SharpTalons/OBS-Director/releases/latest) and download `OBS-Director-<version>.apk`.
2. Open it. The first time, Android asks you to allow installs from your browser or file manager; allow it, then install.
3. The first time it opens, **Set up this phone** asks for what the app needs: your files folder, notifications, running in the background, showing over other apps, the microphone and installing updates. **Allow all** goes through them one after another; **Not now** skips it, and **Settings, Permissions** has the same list any time.
4. After that, the app updates itself.

### 4. Connect the phone (or a browser)

1. Open OBS on the PC.
2. In the app, tap the **connect icon** at the top right. (The first time you open the app, this pop-up opens by itself.) It scans the network and lists the PCs that answer, by name with each one's IP address. A **yellow dot** means the PC is ready to connect. The list is fresh every time you open it; press **Search** to scan again.
3. **Tap your PC.** That's all on the phone. If your PC isn't listed, press **Search**, or tap **Enter the IP address yourself** and type the address from **Tools, OBS Director** in OBS.
4. The first time, OBS on the PC asks **Allow "your phone" to connect?** Press **Allow**. The app says "Waiting for Allow in OBS" until someone does.

After that, the phone connects with one tap, and OBS doesn't ask again. When the app opens and isn't connected, **Connect to <your PC>** on the Monitor screen reconnects in one tap.

Volunteers see your phone's name in the OBS dock while you're connected. To change that name, open **Settings, Connection** in the app.

**In a browser instead:** open the address under **In a browser** in **Tools, OBS Director** (it looks like `http://192.168.1.24:4470`) in Chrome, Edge or Firefox on any computer on the same network, the OBS PC included. OBS asks **Allow "Chrome on Windows" to connect?** once, the same as for a phone. Everything the app does works there:

- listening through that computer's sound output, with the same meters and the same 1–100% loudness scale as the app
- the live picture
- Start clip (or press **Space**), Listen (**L**), and Stage mode (**S**; **Esc** leaves it)
- recordings, with Play, Adjust, Note, Download audio and Delete for each clip
- Export as a download
- alerts, the desk, and Settings

What a browser keeps (settings, clips and the session audio for playing clips back) stays in that browser. The page comes from the plugin, so it updates when you update the plugin.

**Tools, OBS Director** in OBS shows the PC's address and lists the phones and browsers you've allowed. Select one and press **Remove** to stop it connecting; it would have to be allowed again.

**Updates:** once a day, shortly after OBS starts, the plugin asks GitHub whether a newer OBS Director is out (nothing about your PC is sent). If one is, OBS offers **Download** (the Windows installer), **Skip this version** or **Later**. It never interrupts a stream or a recording: it leaves a note in the dock and asks once both have stopped. **Tools, OBS Director** has **Check now**, and a switch to turn the daily check off. The phone app checks for its own updates the same way.

### Troubleshooting

- **The PC doesn't appear in the app**: check that both are on the same network and press **Search** in the connect pop-up. If it still isn't listed, tap **Enter the IP address yourself** and type the address from **Tools, OBS Director**. Some guest or office networks block devices from seeing each other; use a different network if so.
- **"The PC didn't answer"**: Windows Firewall is blocking OBS. Run the installer again with **Allow phones and browsers on this network through Windows Firewall** ticked (step 2).
- **"OBS isn't accepting phones"**: the phone reached the PC, but the plugin isn't running. Check OBS is open and **Tools, OBS Director** is in its menu (OBS 33 or later).
- **"This phone can't reach…"**: the phone and the PC are on different networks. Some guest or venue Wi-Fi keeps devices apart; use another network or a phone hotspot if so.
- **"OBS on this PC said no"**: someone pressed **Deny**. Wait a minute, tap the PC again, and press **Allow** in OBS this time.
- **Nothing appears in OBS when you tap the PC**: the Allow question may be behind the OBS window; check the taskbar.
- **The IP in the app differs from OBS**: your PC is on more than one network (for example Wi-Fi and Ethernet). The app shows the address your phone can actually reach; once the phone has searched or connected, OBS shows that same address.
- **Connects, but no sound or picture**: the firewall is letting the control channel through but not TCP 4468 or the audio. Check step 2.
- **The browser page doesn't open**: use the exact address from **Tools, OBS Director**, starting with `http://` and ending in `:4470`. If it still doesn't open from another computer, run the installer again with the firewall option ticked (step 2); this adds TCP 4470.
- **No sound in the browser**: browsers only play sound after a click. Switch **Listen in this browser** on.
- **The plugin doesn't appear in OBS**: check that OBS is version 33 or later (**Help, About**), then run the installer again.

## Building from source

**Android app**: needs JDK 17 or newer and the Android SDK 37.1 (Gradle downloads the SDK platform if it is missing).

```bash
cd android && ./gradlew assembleDebug
```

The debug app (`dev.sharptalons.obsdirector.debug`) installs beside the released one.

**Plugin**: Windows only, with Visual Studio 2022, CMake 3.28 or later and PowerShell 7. Built on [obs-plugintemplate](https://github.com/obsproject/obs-plugintemplate):

```bash
cmake --preset windows-x64 && cmake --build --preset windows-x64
```

To build the installer as well, install [Inno Setup 6](https://jrsoftware.org/isinfo.php), then run `.github/scripts/Build-Windows.ps1` and `.github/scripts/Package-Windows.ps1` with the `CI` environment variable set. The installer lands in `release/`.

CI builds both on every push and pull request. Maintainers: releasing and signing are described in [docs/RELEASING.md](docs/RELEASING.md).

## Design

The colours, type, sizes, touch sound and vibration patterns are in [docs/DESIGN.md](docs/DESIGN.md).

## Protocol

[docs/PROTOCOL.md](docs/PROTOCOL.md) describes the discovery beacon, the control channel, the audio packets and the video stream.

## Security

See [SECURITY.md](SECURITY.md) for how the connection is protected and how to report a problem privately.

## Licences

- The OBS plugin (`src/`, `cmake/`, `data/`) links against libobs and is licensed under the GNU GPL v2 or later.
- The Android app (`android/`) is under the MIT licence in [LICENSE](LICENSE).
- Subject tracking uses MediaPipe Tasks Vision, the EfficientDet-Lite0 model and the BlazeFace (short range) model, under the Apache License 2.0 (see [docs/licenses/MediaPipe-Apache-2.0.txt](docs/licenses/MediaPipe-Apache-2.0.txt)).
- The app bundles the Roboto Flex font, under the SIL Open Font License 1.1 (see [docs/licenses/RobotoFlex-OFL.txt](docs/licenses/RobotoFlex-OFL.txt)).
- Automatic captions use [whisper.cpp](https://github.com/ggml-org/whisper.cpp) and ggml (MIT licence, Copyright (c) 2023-2026 The ggml authors). The app downloads the Whisper small model (OpenAI, MIT) and the Silero voice activity model (MIT) when the person asks for them.
- Second captions use [Mozilla's translator](https://github.com/mozilla/translations) under the Mozilla Public License 2.0 (see [docs/licenses/Translator-MPL-2.0.txt](docs/licenses/Translator-MPL-2.0.txt)), with marian, sentencepiece, ruy, PCRE2 and others under MIT, Apache 2.0 and BSD licences (see [docs/licenses/Translator-third-party.txt](docs/licenses/Translator-third-party.txt)). Our changes to it are in [android/app/src/main/cpp/translate/patches](android/app/src/main/cpp/translate/patches). The app downloads Mozilla's language models when the person asks for them.
- The app is built with AndroidX (with Jetpack Compose and Media3), Kotlin with its coroutines and serialization libraries, and ZXing, all under the Apache License 2.0.
- The app's own **Settings › Licences** page shows these notices and texts.
- "OBS" and "OBS Studio" are trademarks of the OBS Project; this project is not affiliated with it.
