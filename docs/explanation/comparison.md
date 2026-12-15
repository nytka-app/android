# How Nytka compares

Nytka against the official Omi app and the open-source projects that do a nearby job, checked on 2026-12-15. Back to the
[README](../../README.md).

Every cell ends with a link to the page it was read from; the link text is the date it was read. A fact the project's
own page does not state is left out of the table rather than guessed, so the rows are the ones every project can be
checked on. Projects change: if a cell is wrong, open an issue with the link that shows it.

| | Nytka | [Omi](https://github.com/BasedHardware/omi) (official app and backend) | [Chronicle](https://github.com/SimpleOpenSoftware/chronicle) | [LocusTether](https://github.com/thecloudcowboy/locus-tether) | [Riffado](https://github.com/riffado/riffado) (was OpenPlaud) |
|---|---|---|---|---|---|
| License | Apache-2.0 [2026-12-15](https://github.com/nytka-app/android/blob/main/LICENSE) | MIT [2026-12-15](https://github.com/BasedHardware/omi#license) | MIT [2026-12-15](https://github.com/SimpleOpenSoftware/chronicle#readme) | MIT [2026-12-15](https://github.com/thecloudcowboy/locus-tether#readme) | AGPL-3.0 [2026-12-15](https://github.com/riffado/riffado#readme) |
| Recorders | Omi pendant (supported); Limitless Pendant (pairable, not verified on real hardware); phone microphone, off by default [2026-12-15](../devices.md) | Omi devices, with connectors for other wearables in the app source [2026-12-15](https://github.com/BasedHardware/omi/tree/main/app/lib/services/devices/connectors) | "OMI / Neo 1 Bluetooth wearables and phone mic capture" [2026-12-15](https://github.com/SimpleOpenSoftware/chronicle#whats-included) | Omi wearable [2026-12-15](https://github.com/thecloudcowboy/locus-tether#readme) | Plaud Note family [2026-12-15](https://github.com/riffado/riffado#readme) |
| Phone app | Android only [2026-12-15](../../README.md#recorders) | Flutter, iOS and Android [2026-12-15](https://github.com/BasedHardware/omi#readme) | Native iOS client; no Android client listed [2026-12-15](https://github.com/SimpleOpenSoftware/chronicle#whats-included) | Android only, "no iOS build has been attempted" [2026-12-15](https://github.com/thecloudcowboy/locus-tether#readme) | Web app, no phone app [2026-12-15](https://github.com/riffado/riffado#readme) |
| Self-host effort | Install script and Docker Compose [2026-12-15](https://github.com/nytka-app/server#quick-start) | Your own Google Cloud project with Firebase, Redis, Pinecone and an OpenAI key; no Compose file [2026-12-15](https://github.com/BasedHardware/omi/blob/main/backend/README.md) | Install script, Docker or Kubernetes [2026-12-15](https://github.com/SimpleOpenSoftware/chronicle#readme) | An NVIDIA GPU host with CUDA, Docker, Ollama and Syncthing [2026-12-15](https://github.com/thecloudcowboy/locus-tether#readme) | Install script, Docker Compose, plus a Plaud account [2026-12-15](https://github.com/riffado/riffado#quick-start) |
| Choose your models | Any OpenAI-compatible transcription and language-model endpoint [2026-12-15](https://github.com/nytka-app/server#what-it-does) | Backend is set up with an OpenAI key; a request for other providers is open [2026-12-15](https://github.com/BasedHardware/omi/issues/6878) | Deepgram and OpenAI, or local Parakeet and Ollama [2026-12-15](https://github.com/SimpleOpenSoftware/chronicle#readme) | faster-whisper and Ollama [2026-12-15](https://github.com/thecloudcowboy/locus-tether#readme) | Any OpenAI-compatible provider, or Whisper in the browser [2026-12-15](https://github.com/riffado/riffado#features) |
| Cost and quotas | Your own server and provider bills; Nytka sets no quota [2026-12-15](https://github.com/nytka-app/server#why) | Free plan with transcripts, recaps and to-dos "ready later"; Pro, $269 a year, for live transcripts and the best cloud AI [2026-12-15](https://www.omi.me/pages/pricing) | Your own provider bills; the README states no quota [2026-12-15](https://github.com/SimpleOpenSoftware/chronicle#readme) | Your own hardware; the README states no quota [2026-12-15](https://github.com/thecloudcowboy/locus-tether#readme) | Your own provider bills; the README states no quota [2026-12-15](https://github.com/riffado/riffado#readme) |

## What the table leaves out

Rows for offline sync of the recorder's own storage, tags, raw-audio export and TV-and-media filtering were in an earlier
version of this page. They are gone because the other projects' pages do not state them, and a cell nobody can check is
not a comparison. What Nytka does on those points is in the [README](../../README.md#what-it-does) and in the server's
[feature guide](https://github.com/nytka-app/server/blob/main/docs/explanation/features.md).

Omi's free plan was quoted in October as 300 minutes and 30 questions a month. Its pricing page no longer says that
(2026-12-15), so this page does not repeat the figure.

Omi's offline mode template (`backend/.env.offline.template`, "hermetic offline providers") exists in its source; its
README does not describe it as a self-host path, so it is not counted here.
