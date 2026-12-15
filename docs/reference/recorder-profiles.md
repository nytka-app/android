# Recorder profiles

A recorder profile is a JSON file that tells one generic driver how to talk to a live-only recorder: what to scan
for, where its audio arrives and how a notification becomes an Opus frame. The app ships profiles for OmiGlass,
Fieldy and the Plaud NotePin ([which, with sources and dates](../devices.md#recorder-profiles)), and you can import one
from the Device screen. Back to [Recorders](../devices.md).

A profile is data. It never runs code, and the generic driver writes exactly one thing to a recorder: the switch that
turns audio notifications on. A profile has no field that names a command, so it cannot send one, and none can erase
audio. A recorder that needs a conversation before it streams (the Plaud NotePin) or that holds stored audio (Omi,
Limitless) is a code driver instead; a profile can only select such code if it is bundled with the app.

## Format, schema 1

```json
{
  "schema": 1,
  "id": "fieldy",
  "name": "Fieldy",
  "source": "BasedHardware/omi at b247bd49..., fieldy.dart, per-file commit 290db6c9",
  "sourceDate": "2026-08-20",
  "verifiedOnHardware": false,
  "discovery": { "serviceUuid": "4fafc201-1fb5-459e-8fcc-c5c9c331914b" },
  "audio": {
    "characteristic": "82a48422-3ca9-4156-ae67-4170f58666e0",
    "codec": { "id": 21 },
    "frames": { "kind": "fixed", "length": 40 },
    "join": "none"
  },
  "battery": { "characteristic": "00002a19-0000-1000-8000-00805f9b34fb" },
  "storage": "none"
}
```

| Field | Required | Meaning |
|---|---|---|
| `schema` | yes | The format version, `1`. Any other number is refused. |
| `id` | yes | Lower-case words joined by `-`. Stored in settings as the paired model; it must not be another recorder's id. |
| `name` | yes | What the chooser shows. |
| `source` | yes | Where the protocol was read: a repository and a pinned commit, and the file. |
| `sourceDate` | yes | `YYYY-MM-DD`, the day `source` was read. |
| `verifiedOnHardware` | yes | `true` only if someone ran the profile on the real recorder. The chooser shows `false` as "Not verified on real hardware". |
| `discovery.serviceUuid` | yes | The service the system chooser filters on. A full 128-bit UUID. |
| `discovery.namePattern` | no | Offer only advertisements whose name contains this text, ignoring case. A plain text, not a pattern: OmiGlass shares Omi's service and is told apart by "OMI Glass". |
| `audio.characteristic` | yes | The characteristic that notifies audio. |
| `audio.codec.id` | yes | The codec of the frames, `0` to `255`. Nytka records only Opus FS320 (`21`); the server's codec list gates the rest. |
| `audio.codec.characteristic` | no | A characteristic that reports the codec; when present the recorder must read `id`, or the app refuses to record. |
| `audio.frames` | yes | How a notification is cut into frames, below. |
| `audio.join` | no | `none` (default), or `pair-10ms`: 10 ms Opus packets are joined in pairs into 20 ms ones. 20 ms packets pass unchanged. |
| `battery.characteristic` | no | A characteristic whose first byte is the battery percent. |
| `button` | no | `characteristic`, `codeBytes` (1 to 4, little endian), and `events`, a map from a code to `single-tap`, `double-tap` or `release`. |
| `storage` | yes | Only `"none"`: a profile has no stored-audio reader. |

### Frame rules

`"kind": "fragmented"` (Omi's layout): each notification is a header, then a piece of a frame. `counterBytes` (0 to 4)
is the notification counter and `fragmentBytes` (1 or 2) the index of the piece, both read in `endian` (`little`, the
default, or `big`). Piece 0 completes the frame before it. The counter wraps; a gap in it means notifications were lost,
and the frame it cut short is dropped and counted, not guessed. A frame is never joined across a gap.

`"kind": "fixed"`: each notification is `skipBytes` of header (default 0) and then whole frames of `length` bytes.
With `"carry": true`, bytes that do not fill a frame are kept for the next notification (the Plaud NotePin); without
it they are dropped and counted (Fieldy).

### Refusals

A profile that does not meet the format is refused whole, with one of these sentences, and nothing is stored or used:

| Sentence | When |
|---|---|
| `Profile refused: the file is not valid JSON.` | It does not parse as one JSON object. |
| ``Profile refused: `FIELD` is missing.`` | A required field is absent. |
| ``Profile refused: `FIELD` is not valid.`` | The value has the wrong type, is out of range, is not a full 128-bit UUID, or is not one of the allowed words. |
| ``Profile refused: `FIELD` is not a field of schema 1.`` | An unknown key. Keys are never ignored, so a typo cannot silently turn a feature off. |
| `Profile refused: schema version N is not supported.` | `schema` is not `1`. |
| ``Profile refused: the id `ID` is already used by another recorder.`` | On import. |

`FIELD` is the dotted path, for example `audio.frames.length`.

### Fields only the app's own profiles may use

`session` (`"plaud"`), `driver` (`"omi"`) and `commands.characteristic` select code that is reviewed and shipped in the
app: `PlaudSession` and the Omi driver. In an imported profile they are refused as unknown fields. `PlaudSession` sends
five commands (battery, start and stop recording, start and stop the live stream) and refuses any other number before a
byte is written; a test fails if one that erases audio is added.

## Example: a counter that wraps

Omi's frame layout with a one-byte counter, so the wrap is easy to see:

```json
"frames": { "kind": "fragmented", "counterBytes": 1, "fragmentBytes": 1 }
```

Three notifications arrive with counters 254 (piece 0), 255 (piece 1) and 0 (piece 0 of the next frame). Counter 0
follows 255, so nothing is lost: the third one completes the frame made of the first two. Had the counter jumped from
255 to 3, the frame in progress would be dropped and the two missing notifications counted in the link statistics.
`GenericDriverTest` runs the wrap case.

## Importing

**Device screen, before a recorder is paired: Import a recorder profile.** Pick a JSON file. If it is valid it joins the
recorder list at once and is kept in the app's private storage (`files/recorders/`); if not, the one sentence above
names the field. The same checks run again every time the app starts, and a stored file that no longer parses is
skipped and logged, never deleted.

A profile you wrote from a source you read is `"verifiedOnHardware": false` until you have recorded with the real
recorder and seen the audio arrive on your server.
