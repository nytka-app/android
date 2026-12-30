# Phone recorder: no pendant, no audio upload (design)

Status: draft, blocked. Step 1 of nytka-app/android#165. Needs the owner's approval (the issue's gate:
engineering, security, ui-design) before any of the steps below starts, and needs
nytka-app/server#352–#355 (`POST /api/v1/segments`, advertised in `/api/v1/info`) merged first — as of
this draft neither has happened: `ServerInfo` (`core/src/main/kotlin/io/github/nytka_app/core/api/ApiModels.kt`)
has no `segments`-shaped feature flag, so the design below is written against a fake/local server
contract, not a confirmed one. The issue says to start only after the server side lands; until then this
spec, and any PR that follows it, stays a draft.

## What it is for

Nytka today always needs a recorder: the Omi pendant, a declarative-profile recorder, or (since
[Phone microphone](phone-mic.md)) the phone's own microphone as a second or stand-in source — but that
mode still uploads audio (Opus chunks, `X-Nytka-Source: phone-mic`) for the server to transcribe. #165
asks for a phone that needs no pendant at all *and* never uploads audio: speech is recognised on the
phone and only the resulting text, with timing, goes to the server.

## What already exists to build on

- **Audio capture.** `PhoneMicRecorder` (`app/src/main/kotlin/io/github/nytka_app/phonemic/`) already
  opens `AudioRecord` at 16 kHz mono PCM and hands 20 ms buffers to a callback; `PhoneMicService` is the
  foreground-service, notification and mute-aware wrapper around it. The new mode reuses the capture
  path; it does not reopen `AudioRecord` a second way.
- **On-device recognition.** `OnDeviceTranscriber` / `TranscriberEngine`
  (`core/src/main/kotlin/io/github/nytka_app/core/transcribe/OnDeviceTranscriber.kt`) already wraps
  sherpa-onnx (`play` build only; `oss` has no engine). `ModelFiles` already validates an imported model
  folder, and `docs/reference/device.md` already documents the model it is measured against:
  `sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8` (487 MB download, ~670 MB unpacked, CC-BY-4.0, 25
  languages) as the default, with a smaller fast-conformer model as the alternative for phones that
  cannot carry the first. **This spec does not re-choose or re-measure a model**: the size figures above
  are the ones already in the repository, not a new measurement, and this container has no Android
  device or SDK to run one. A real run of "Record with the phone mic" is needed before any RSS/latency
  number can be written for it — that is Step 3 below, like the equivalent step in `phone-mic.md`.
- **Voice-activity segmentation.** `SpeechSegments`
  (`core/src/main/kotlin/io/github/nytka_app/core/transcribe/SpeechSegments.kt`) finds speech spans in
  pendant/phone-mic frames by Opus packet size (silence is ~8 bytes, speech 50 to 120) — it reads
  `ChunkFrame`, already-encoded data. The new mode runs before encoding, on raw PCM, so it needs an
  amplitude-based sibling with the same shape (hang time, padding, a minimum-speech floor, a maximum
  segment length) rather than a reuse of `SpeechSegments` itself.
- **Feature-flag gating.** Every server-dependent screen checks `ServerInfo.has(FEATURE_X)`
  (`ui/ServerNotices.kt`, the convention in `CLAUDE.md`'s Conventions section) and a call result already
  distinguishes `FailureKind.NotFound`/`Unsupported` for an older server. The new client follows the same
  shape as `SpeechClient`/`SpeechApi` (`core/src/main/kotlin/io/github/nytka_app/core/api/SpeechClient.kt`).
- **Offline queue, never deleted before an ack.** `FrameQueue` (Room) is the existing precedent for
  invariant 9 ("a stored chunk is never deleted until the server answers"); a segments queue needs the
  same shape (park on an unrecoverable 4xx, keep on anything retryable, delete only on 200/202), not a
  new policy.

## What is new

1. **A PCM voice-activity detector**, parallel to `SpeechSegments` but over raw samples: energy-based
   speech/silence per 20 ms buffer, the same hang/pad/minimum/maximum constants `SpeechSegments` uses
   today (0.8 s hang, 0.2 s pad, 0.3 s minimum, 30 s maximum), so the two stay easy to compare. Runs
   before any encoding, so the samples it marks as silence are never even looked at by the recogniser,
   matching "no audio leaves the phone" for the one path that would otherwise see raw speech.
2. **A `PhoneSegment`**: client-generated id (a UUID, not a server sequence — the idempotency key), the
   phone's capture start and end time for the span, and the recognised text. Built by feeding each
   voice-activity span's samples to `OnDeviceTranscriber.transcribe`.
3. **An offline queue for `PhoneSegment`** (Room; a new table, schema bump with a migration under
   `core/schemas/`, never a destructive fallback — same rule as every other schema change in this repo).
   A segment is removed only once the server acks the same id with 200 or 202; a retried POST after a
   process death resends the same id, so the server (or, until it exists, the fake one this spec is
   written against) must treat a repeated id as a no-op, not a duplicate.
4. **`SegmentsClient`/`SegmentsApi`** (`core/api`), `POST api/v1/segments`, shaped like `SpeechClient`:
   an `ApiResult<...>` return, `FailureKind` for a `404`/`405` (server too old) distinguished from a
   `400` (body rejected — parked, per invariant 9, not retried forever).
5. **A feature flag.** This spec uses the placeholder name `segments` (`ServerInfo.FEATURE_SEGMENTS`) for
   the flag `/api/v1/info` must carry once nytka-app/server#352–#355 lands; the real name is the server
   PR's choice, not this one's, and this constant is a placeholder until that PR is merged and read.
   Without the flag, the mode refuses with one fixed sentence (no server address, no raw error text —
   invariant 6) and records nothing, matching invariant 10's reasoning for an unreadable codec: refusing
   up front is the only way this cannot lose audio no one asked to keep anyway.
6. **A recorder choice "This phone".** This is the one piece this spec does **not** design, because it is
   a real product decision, not an engineering detail (hence the issue's own `ui-design` gate):
   `RecorderChoice`/`RecorderModel` (`pendant/src/main/kotlin/io/github/nytka_app/pendant/RecorderModel.kt`)
   model a Bluetooth driver — a service UUID, a name pattern, capabilities read from a connected device.
   "This phone" has none of those; it cannot be a `RecorderModel` without changing what that type means
   for every pendant driver that reads it. It also has to sit next to the existing, already-shipped
   "Phone microphone" toggle (raw audio, uploaded) without the two being confused for one setting. Open
   question 1 below is this choice.

## The refusal sentence

Exact wording is also open (question 2), but the shape follows invariant 6 and `ui/ServerNotices.kt`'s
existing pattern: a fixed, server-response-free sentence shown instead of letting the mode start, e.g.
"This server can't yet receive phone transcripts." No audio is captured before the flag is checked, so
refusing never means audio was recorded and then discarded.

## Steps (each its own PR, after approval)

1. This spec; the owner's approval of the open questions below.
2. nytka-app/server#352–#355 (server session): `POST /api/v1/segments`, idempotent by client id, the
   `/api/v1/info` feature flag.
3. PCM voice-activity detector + its tests (silence/speech/hang/pad/min/max, mirroring
   `SpeechSegmentsTest`).
4. `SegmentsClient`/`SegmentsApi` + the Room queue (schema bump, migration, park/ack rules) + their tests,
   built and tested against a fake server contract matching this spec until Step 2 ships; kept draft
   until then.
5. The capture service wiring voice-activity detection to `OnDeviceTranscriber` to the queue, gated on
   the feature flag with the fixed refusal sentence; a real run on a Play-build phone with an imported
   model, measuring size on disk, RSS while running and per-segment latency, written into
   `docs/reference/device.md` next to the existing "Transcribe on this phone" figures (not guessed).
6. The "This phone" recorder choice and chooser UI, once question 1 is answered.
7. README/docs ("Not here" line, consent warning, the Device screen's own-build note for `oss`) —
   same PR as whichever step changes what a user sees, per this repo's convention.

## Open questions for the owner

1. Where does "This phone" live: a new entry in `RecorderChoice`'s list (meaning `RecorderModel` gains a
   non-Bluetooth case), a separate switch next to "Phone microphone" (meaning no pendant pairing step at
   all, closer to how "Phone microphone" already works), or something else? This decides most of Step 6.
2. The exact refusal sentence shown when the server has not advertised the feature.
3. Does "This phone" replace "Phone microphone" when both are on, run alongside it as a second local-only
   pass over the same audio, or are they mutually exclusive? (They would otherwise both read
   `AudioRecord` for the same purpose with different endpoints.)
4. Is the `oss` build's answer the same as today's "Transcribe on this phone" (shown, disabled, with a
   note, since it ships no sherpa-onnx), or hidden entirely since it would otherwise look like a recorder
   that silently cannot work?
5. Model import stays manual, as it is for "Transcribe on this phone" today (no bundled or
   auto-downloaded model) — confirm, since #165 talks about "the model chosen" as if the app picks one.
