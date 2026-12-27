# wikwok — build brief

An Android app that makes WhatsApp stickers with sound. You pick a video, or an image and a sound, edit it inside the app, and export it as a sticker pack that plays audio when someone taps it in a chat.

Everything runs on the phone. No backend, no accounts, no ads, no analytics, no network permission at all.

Kotlin, Jetpack Compose, Material 3. New standalone project.

## The one line

Shoot or pick a clip, cut it to ten seconds in the app's own editor, add or keep a sound, and send it to WhatsApp as a sticker that talks.

## Hard rules

1. 100% on-device. Works in airplane mode. A network permission in the manifest is a bug.
2. No data collection of any kind. No analytics, no crash reporter, no identifiers.
3. No ads, no interstitials, no upsells, no popups, ever.
4. Temporary files are deleted after export, and the cache is swept on app start.
5. Arabic and English, full RTL support, light and dark themes. Use IBM Plex Sans Arabic so it matches the rest of the family of apps.
6. Tests are a release gate, not a formality. Anything that decides whether a file is valid gets a test.

## WhatsApp's requirements, verified against WhatsApp's own documentation

These are hard limits. WhatsApp rejects an entire pack if any sticker or sound fails a check, so the app must never let the user reach export with something invalid.

Sticker image:
- Exactly 512 x 512 px.
- Animated stickers must be animated WebP. Static stickers may be WebP.
- Static: 100 KB maximum. Animated: 500 KB maximum.
- Animated: 10 seconds maximum total, every frame at least 8 ms.
- Transparent background. WhatsApp recommends an 8 px white stroke around the art so it reads on any chat background. Offer it as a toggle, on by default.
- The first frame must be the complete image, because WhatsApp holds frame one after the loop.

Sticker sound:
- One sound per sticker. 10 seconds maximum, 256 KB maximum, and WhatsApp recommends 100 KB or less.
- Ogg Opus as `.opus`, or AAC in MP4 as `.m4a`. Extension must match the real format. Prefer Opus.
- Mono, loudness-normalised.
- Opus must have no gaps in the Ogg timestamps: run `aresample=48000:async=1:first_pts=0` after `loudnorm`, or iOS rejects it.
- m4a must contain no edit list: pass `-use_editlist 0`.
- Sound stickers need WhatsApp 2.26.48.10 or newer on Android, 2.26.48.23 or newer on iOS. Read the installed version and tell the user plainly if theirs is older, rather than exporting something that arrives silent.

Sticker pack:
- 3 to 30 stickers.
- All static or all animated, never mixed.
- A pack may mix stickers that have sound with ones that do not.
- A tray icon: static, 96 x 96 px, 50 KB maximum.

Because the minimum is three, the app cannot hand over a single sticker. It builds packs. Design the flow around that, and make the first pack painless: offer a few built-in starter stickers so the user's first creation is their own plus two provided ones, and they see a working pack on day one instead of grinding through three before anything happens.

## The editor

This is the part that makes the app worth opening twice. It is not a trim slider bolted onto an import screen.

Video editor:
- A real timeline: a filmstrip of thumbnails across the width, a playhead you can drag, and the audio waveform drawn underneath so you can see where the sound actually is.
- Trim handles for start and end, with the ten second ceiling shown on the timeline as a fixed window, not an error the user hits afterwards.
- Frame-by-frame stepping with buttons either side of the playhead, so a cut can land on the exact frame.
- Scrubbing that previews while you drag, without stuttering.
- Play and pause with sound, and a loop toggle so the user hears exactly what the recipient will hear.
- Crop and position: pinch to zoom and drag to pan the frame inside the 512 x 512 square. Two fit modes, crop to fill and fit with a background, with the background either transparent or a chosen colour.
- Rotate in 90 degree steps and flip horizontally.
- Audio: keep the original track, mute it, or replace it with an imported file or a fresh recording. A volume control for the chosen track.
- Undo and redo for every edit, with a clear history the user can step back through.
- A running readout of the real numbers: duration, frame size, estimated file size. If the encode will exceed a limit, say so before export and offer the trade-off, never silently degrade.

Image and sound editor:
- Set how long the still shows, up to ten seconds.
- Optional subtle motion so a still image does not look dead next to animated ones: a slow zoom or a drift, with the option to turn it off.
- If the source is a GIF, keep it animated.
- The same audio controls as above.

Audio editor:
- Waveform with trim handles.
- Fade in and fade out.
- Normalise loudness to the target WhatsApp expects.
- Trim to ten seconds with the ceiling enforced by the editor, not by a rejection at the end.
- Record from the microphone with a level meter and a countdown.

## Flow

1. Open the app, tap to make a sticker.
2. Pick a video, or pick an image and then a sound.
3. The editor opens with the clip already loaded and the timeline already limited to ten seconds.
4. Cut, frame, and set the sound.
5. Preview the finished sticker with sound.
6. Add it to the current pack, or start a pack.
7. Export the pack, and WhatsApp opens with the add-pack prompt.

Three taps to a result, and never a screen the user did not need.

## Processing

- Decoding, scaling, cropping and encoding all run off the main thread, with visible progress and a cancel that actually stops the work.
- Do not assume FFmpegKit is available. Arthenica retired it in 2025 and pulled its prebuilt binaries. Either pin a maintained fork, or build the exact ffmpeg invocations you need yourself, or use AndroidX Media3 Transformer for the video side. Pick one, write down why in the repo, and confirm the chosen path can produce animated WebP and Opus, because that is the hard part.
- Animated WebP at 512 x 512 for ten seconds inside 500 KB is the tightest constraint in the app. Plan to iterate quality and frame rate until it fits, and show the user the trade-off rather than quietly wrecking the picture.
- The preview must be the real encode path, not an approximation, or the user will be surprised at export.

## Out of scope

- Sending a sticker straight into a chat from inside the app. There is no public API for that. Anything claiming to do it uses an unofficial client and puts the user's account at risk. Do not build it.
- Cloud storage, accounts, sync, a marketplace, or anything that needs a server.
- Watermarks on exported stickers.

## Done means

1. A user goes from a gallery video to a pack WhatsApp accepts, without instructions.
2. The same starting from a photo plus a recorded voice note.
3. Every exported sticker passes WhatsApp's own checks: 512 x 512, inside the size ceiling, inside ten seconds, and the sound plays when tapped in a chat on a current WhatsApp build.
4. A pack of three with sound imports and plays on a real device.
5. Airplane mode changes nothing.
6. No network permission in the manifest.
