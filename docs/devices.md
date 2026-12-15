# Recorders

Which wearable recorders Nytka for Android works with, what each can do, and what you do to use it. Back to the
[README](../README.md). The plan behind this page is [the multi-device spec](specs/multi-device.md).

Today one recorder is supported: the Omi pendant. Five more are pairable and **not verified on real hardware**: the
Limitless Pendant (a code driver, run only against `FakeLimitless`), and OmiGlass, Fieldy and the Plaud NotePin, which
are [recorder profiles](reference/recorder-profiles.md): definition files a generic driver reads. The pairing screen
offers each as a choice, so a first tester can try it, and says where its protocol came from. Nothing here claims
they work.

## At a glance

| Recorder | Status | Stored audio while the phone is away | Buttons | Buzz | Audio on/off | LED and gain | Firmware notice |
|---|---|---|---|---|---|---|---|
| Omi pendant (consumer, "Omi CV 1") | **Supported** | Yes, from firmware 3.0.20 | Single tap, double tap, release | Yes | Yes | LED brightness and mic gain | Yes |
| Limitless Pendant | **Pairable, still not verified on real hardware.** Driver written; a choice on the pairing screen | Yes, from its flash; freed only past what the server accepted | Double press only | Not known | Not known | LED only | No |
| OmiGlass | **Pairable, not verified on real hardware.** A profile (`omi-glass`) | No: lost while the phone is away | Not read | No | No | None | No |
| Fieldy | **Pairable, not verified on real hardware.** A profile (`fieldy`) | No: lost while the phone is away | Not read | No | No | None | No |
| Plaud NotePin | **Pairable, not verified on real hardware.** A profile (`plaud-notepin`) plus a small bundled session | No: lost while the phone is away | Not read | No | No | None | No |
| This phone's microphone | **Works with no pendant.** Switch it on in the Device screen; audio is uploaded like the pendant's. Not measured for battery | No pendant, so no stored audio | None | No | The switch itself | None | No |
| Friend, Bee | Not supported, no driver | | | | | | |

The Omi row is the `Capabilities` of `OmiDriver` (`pendant/.../OmiDriver.kt`). The Limitless row is the
`Capabilities` of `LimitlessDriver`, read from Omi's reverse-engineered connector ([spec](specs/multi-device.md#the-recorders))
and never run on a pendant. It will change when the driver is tested.

## Omi pendant

**Status:** supported. This is the recorder the app was built for.

**What it does with Nytka**

- **Live audio** over Bluetooth, Opus, kept in the phone's queue until the server has it.
- **Stored audio:** it records to its own memory while the phone is away, and Nytka copies that when the phone
  is back, then frees the pendant's copy only past what the server accepted
  ([Offline sync](explanation/offline-sync.md)). This needs firmware 3.0.20 or later; on older firmware the card
  says so and nothing is read or written.
- **Buttons:** a double tap mutes or unmutes, a single tap bookmarks. Release is reported and ignored.
- **Buzz:** the pendant confirms a mute and a bookmark with a buzz.
- **Audio on/off:** Nytka switches the pendant's audio off while muted; the pendant still records to its own
  memory, and the mute filter removes the muted stretches when that memory is read.
- **Settings:** LED brightness and microphone gain, once the pendant reports each
  ([Pendant settings](reference/device.md#pendant-settings)).
- **Firmware notice:** Nytka tells you when Omi has published a newer firmware and never installs one
  ([Pendant firmware notice](reference/device.md#pendant-firmware-notice)).

**What you do**

1. Uninstall the official Omi app, or at least force-stop it: two apps cannot hold the pendant at once.
2. Pair it in Nytka's first run, or on **Device → Pendant**. The chooser lists only devices that advertise the
   Omi service `19b10000-e8f2-537e-4f6c-d104768a1214`.
3. For stored audio, make sure the firmware is 3.0.20 or later. Nytka cannot update firmware; Omi's own app does
   that (install it, update, uninstall it again).

## Limitless Pendant

**Status:** the driver is written and **not verified on real hardware**. It has not been run on a Limitless Pendant;
it is tested only against `FakeLimitless`, a stand-in that answers the way its source reads. It is in the code (from
release 0.26.4) and the pairing screen lets you choose it, so it can be paired, but pairing it proves nothing about
recording. Do not buy a Limitless Pendant for Nytka. If you own one and want to be its first tester, open an issue
and say what happened.

The Limitless Pendant is no longer sold (since 5 Dec 2025, per the spec's survey), and its maker promised support only through 2026.
Nytka's driver would follow the open connector Omi wrote for it; the protocol is not published by the maker.

What the driver is built to do, to be confirmed on a real pendant:

- Live audio and stored audio (flash pages, freed only past what the server accepted).
- A double press for mute; no single press, so no bookmark from the pendant.
- LED brightness; no microphone gain; no firmware notice.
- The frame length (10 ms or 20 ms) is not known. If it is 10 ms, the driver joins pairs into 20 ms packets so
  the server needs no change.

What you do to pair it: on **Pair pendant** (or the Pairing step of first run), pick **Limitless** above the button.
Nytka then says "Not verified on real hardware"; Omi stays selected until you change it. Turn the pendant on and pick
it in the list that opens. The steps to retire the Limitless app go here when the driver has run for a day on a
pendant. Known gaps are listed in the [README](../README.md#recorders).

## Recorder profiles

A recorder that only streams live audio and needs no storage protocol is a definition file, not a driver. A generic
driver (`ProfilePendant`) reads the profile: which service to look for, which characteristic carries audio, how a
notification is cut into Opus frames, and which characteristics report the battery and the button. The format, with
examples and the exact refusal sentences, is in [Recorder profiles](reference/recorder-profiles.md). Every profile
carries its source, the day that source was read and whether anyone ran it on the real recorder; the chooser shows all
three once you pick it.

| Profile | Recorder | Kind | Source | Read on | Verified | Frames |
|---|---|---|---|---|---|---|
| `omi` | Omi | Documents the code driver `OmiPendant`; not offered twice | `BasedHardware/omi` at `b247bd49` (`omi.dart`), firmware `2e34261` (`transport.c`) | 2026-12-15 | yes | Counter and fragment header, 20 ms |
| `omi-glass` | OmiGlass | Data only; Omi's service, told apart by the name "OMI Glass" | `BasedHardware/omi` at `b247bd49`, per-file commit `91d73e5a` (`omiglass.dart`) | 2026-07-01 | no | Same as Omi |
| `fieldy` | Fieldy | Data only | `BasedHardware/omi` at `b247bd49`, per-file commit `290db6c9` (`fieldy.dart`) | 2026-08-20 | no | 40-byte fixed frames, 20 ms |
| `plaud-notepin` | Plaud NotePin | Data, plus the bundled `PlaudSession` code | `BasedHardware/omi` at `b247bd49`, per-file commit `af9dab9a` (`plaud.dart`) | 2026-12-14 | no | 80-byte fixed frames, 10 ms pairs joined to 20 ms |

`b247bd49` is the commit of `BasedHardware/omi` read on 2026-12-15; the per-file commit is the last one that touched
that recorder's file. Omi and Limitless are code drivers because they carry stored audio and a settings service, which
a definition cannot express.

### What is data and what is code

| Part | Where |
|---|---|
| Service, audio, battery and button characteristics, codec id, header layout, frame length, the 10 ms join, button codes | Data, in the profile |
| Fieldy and OmiGlass in full | Data only; nothing to review but the JSON |
| Plaud's setup (stop, start, start the live stream; stop on disconnect) | Code: `PlaudSession`, bundled, reachable only from the profile named `plaud-notepin`. An imported profile cannot name it |
| Omi and Limitless, their storage and settings | Code drivers |

A profile never runs code. The generic driver writes only the switch that turns notifications on. `PlaudSession` can
send five commands (battery, start and stop recording, start and stop the live stream) and refuses any other number
before a byte is written; none of them erases audio, and no driver in this app does.

### While the phone is away

Fieldy, OmiGlass and the Plaud NotePin have no stored-audio reader here. Whatever they record while the phone is out of
range is **lost to Nytka**: it is not copied, and the app never frees it. The Plaud keeps recording on the device
itself; that audio stays there for the maker's own app. A muted recorder without an audio switch keeps streaming, and
the driver drops its frames until you unmute. Fieldy audio arrives in whole 40-byte frames; a notification that ends
inside a frame loses those bytes (counted as dropped frames in the link statistics), where the source would emit them
if they began with the Opus marker.

What you do to pair one: pick it above **Pair pendant**, turn the recorder on and pick it in the list that opens.

### Importing a profile

On the Device screen, before a recorder is paired, **Import a recorder profile** reads a JSON file you choose. A profile
that is malformed is refused with one sentence that names the field, and nothing is stored. Imported profiles are
data only; `session`, `commands` and `driver` are refused. Profiles are kept in the app's private storage.

## Recorders without a driver

Friend and Bee are in the [spec's survey](specs/multi-device.md#the-recorders) only. Neither has a driver or a profile.
Bee stays out: its audio is encrypted. Friend would be live-only, so with it **audio said while the phone is away is
lost**. The server side is ready for Friend: it decodes LC3 (chunk codec 40) and lists it in `codecs` in `/api/v1/info`
when its native library is present; the app has no Friend recorder yet.

## Without an app

A browser can record too: the server serves a recorder page at `/record/` (see the server's README). It is for
desktops and iPhones, which this app does not run on. Transcribing on the phone and sending only text
(`POST /api/v1/segments`, already accepted by the server) is not built in the app: the phone microphone above sends audio.

## How the app tells recorders apart

The app reads what a recorder can do from its `Capabilities`; outside its driver it never asks which model it is.

| Part | What it is |
|---|---|
| `RecorderModel` (`:pendant`) | The kinds of recorder Nytka can pair with: id, name, service UUID, the source its protocol was read from, and its `Capabilities`. `Omi` and `Limitless` are code drivers; the others are made from [profiles](#recorder-profiles) (`profile` holds the definition, `verifiedOnHardware` and `sourceDate` what the chooser shows). A missing or unknown id reads as Omi, so installs from before models keep working. |
| `Settings.pendantModel` | The paired recorder's `RecorderModel.id`, stored next to the address. Pairing filters the system chooser on the model's service UUID only; the app never guesses the model from an advertisement. |
| `Pendant` | One driver per model. It exposes `model` and `capabilities` besides the connection, battery, link statistics, `frames`, `buttons`, `storage`, `settings`, `connect`, `setAudio` and `buzz`. |
| `Capabilities` | `storage` (`None`, or `Custody`: read, then free up to a position), `buttons` (events it can send), `haptic`, `audioSwitch`, `settings` (LED, gain), `firmware` (release stream, or null for no notice) and `codec` (the chunk codec its frames are in). The app reads `haptic`, `audioSwitch`, `firmware` and `codec` today; `storage`, `buttons` and `settings` are declared and not wired yet. |
| `RecorderStorage` | A recorder's stored audio, read and freed by position: `status()` (the first and next position, capacity, dropped), `read(from, count)` (blocks, then one `Done`), `advance(through)` (frees positions below `through`). A driver writes nothing to storage until its `support` is `Supported` and never sends a command that erases audio the server has not accepted. |
| Codec gate | Before a connected recorder records, `CaptureController` checks its `capabilities.codec` against `codecs` in the server's `/api/v1/info`. A server without the field reads Opus FS320 (21) only. A recorder whose codec the server does not list is `Refused` with "This server cannot read this recorder's audio yet. Update the server." and nothing is recorded, because a live chunk the server refuses is deleted. |
| `ring_position.model` | The model that wrote the stored-audio position (default `omi`). A position of another model is not followed. The Room database is at version 10. |

A recorder without an audio switch keeps streaming while muted: its driver drops frames while audio is off, and the
Device screen says the recorder still hears. A recorder without haptic gets no buzz.

## Adding a recorder

A live-only recorder is a profile file and a row in the profile table above, with no code. One that needs a conversation or stored audio is one `RecorderModel` entry, one driver and its fakes, and a section on this page. Take its facts
(UUIDs, packet layout, button codes, storage commands) from a pinned commit of the source it was read from and name
the file; a port of MIT code keeps its notice. Document it here as **in progress** until its driver has run on a
real recorder.

Nytka is an independent project, not affiliated with or endorsed by any recorder maker. "Omi" is a trademark of
Based Hardware; "Limitless", "Plaud", "Fieldy", "Friend" and "Bee" belong to their owners.
