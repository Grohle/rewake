# Voice assistant

Rewake's assistant is designed for a bedside tablet with a slow CPU (Lenovo Tab K10: 8× Cortex-A53,
3 GB RAM) and a strict rule: **it never interferes with the alarms** and **nothing leaves the
tablet** unless you configure a cloud model.

## Pipeline

```
tap ─▶ microphone (16 kHz) ─▶ Vosk small (streaming STT)
         │  stops after 1.8 s of silence, 6 s without speech, 15 s max, or one tap anywhere
         ▼
   clause splitter ("… y pon …", "… and then …")
         ▼
   deterministic parser (ES/EN) ──────────────▶ actions (instant)
         │ not a command?                              │
         ▼                                             ▼
   small talk (grounded on real data) ──▶ reply   confirmation rules ─▶ tools ─▶ cards
         │ a real request the parser can't map?        ▲
         ▼                                             │
   Qwen3 0.6B via llama-server (JSON grammar) ─▶ repair/validate ─┘
         │ open question?
         ▼
   cloud assistant (optional, with MCP tools)
         ▼
   Piper voice (sherpa-onnx), streamed sentence by sentence; whisper at night or if you spoke softly
```

### 1. Speech to text: Vosk

- Models: `vosk-model-small-es-0.42` and `vosk-model-small-en-us-0.15` (about 40 MB each), downloaded in
  Settings.
- Recording starts **at once** and the model loads in parallel, so your first words are never lost.
  In "always loaded" mode the model stays in RAM.
- One tap anywhere while you speak ends the recording and answers.
- **Language you speak** (Settings, or the ES/EN button in the voice bar) picks the speech model
  and the voice. Spoken answers follow it, whatever the app language.

### 2. Deterministic parser

[`CommandParser.kt`](../android/app/src/main/java/app/rewake/CommandParser.kt) turns most
requests into actions with no model at all. It understands:
- number words ("siete y cuarto", "twenty five");
- relative dates ("pasado mañana", "el viernes", "next Monday");
- times of day ("a las seis de la tarde", "at half past 7 pm");
- repeat days ("entre semana", "weekends");
- durations ("una hora y media", "ten minutes").

It covers:
- alarms: create, one-time on a date, turn off or delete by time or by name;
- timers: start (with a label), cancel;
- reminders: with time, date and title, including indirect phrasings ("ponme algo para acordarme de…");
- the stopwatch; snooze and stop while ringing;
- the time, the next alarm, weather today and tomorrow, and the agenda for a day.

When something is missing it **asks** ("¿A qué hora la pongo?" with chips for common answers) and
remembers the half-built action for your next sentence.

### 3. Small talk

[`SmallTalk.kt`](../android/app/src/main/java/app/rewake/SmallTalk.kt) answers everyday phrases
instantly, using the clock's real state:
- greetings and thanks;
- "estoy cansado", "no puedo dormir" (with the hours of sleep left);
- "buenas noches" (with tomorrow's alarm), "buenos días" (with the weather and the first event);
- "¿cuánto me queda para dormir?", jokes, the date.

A 0.6 B model is poor at chit-chat: it parrots and takes seconds. These answers never reach it.

### 4. Local LLM: llama.cpp + Qwen3 0.6B

Only requests that clearly ask for something (a request verb plus a topic) reach the model.

- **Model**: Qwen3 0.6B Q4_0 (382 MB). FunctionGemma 270M is also offered: faster, but unreliable
  without fine-tuning.
- **Process**: `llama-server` built for arm64 (see `scripts/build-llama-server.sh`), run as a
  **separate process** on a random local port. A crash can never take the app or the alarms with it.
- **Always loaded, dormant**: 0 % CPU while idle, and a watchdog restarts it if Android kills it.
  It uses about 440 MB of its own RAM (q8_0 KV cache, flash attention, small batches). It can also unload
  after 5/15/60 idle minutes.
- **Two slots**: one for actions and one for chat. Each keeps its system prompt in the KV cache: the
  fixed text goes first and the clock last, so only your words are evaluated per request.
- **Constrained output**: a JSON schema, compiled into a GBNF grammar, allows only the action types
  your sentence is about. Times and dates are canonicalised (`HH:MM`, `YYYY-MM-DD`) before the
  model sees them, so it only has to copy them.
- **Validation**: times and dates are re-read from your words, and labels are checked against them.
  If no time was said, the model's guess is dropped and Rewake asks for it.

### 5. Confirmations, cards and undo

- **Confirmation is asked** when the model guessed, when something is deleted, or for several alarm
  changes at once. *Settings → Ask before acting* can make it *Always* or *Never*.
- Answer **"sí / vale / confirma"** or **"no / cancela"**, by voice or with the chips, or **correct
  it**: "no, mejor a las seis y cuarto".
- Results appear as **live cards**: a countdown ring for timers, a toggle for alarms, a check
  circle for reminders, a calendar tile for events, weather. Each has **Undo**.

### 6. Speech: Piper voices on sherpa-onnx

- Voices (downloaded in Settings): `es_ES davefx` (recommended), `es_ES sharvard`, `es_ES carlfm`,
  `en_US lessac`, `en_US amy`. All are fp32: on Cortex-A53, which lacks int8 dot-product
  instructions, they synthesise about **2× faster than the int8 builds** (≈0.5× real time,
  1–2 s per sentence).
- Audio is streamed into an `AudioTrack` **sentence by sentence**: speech starts before the whole
  answer is synthesised. One tap stops it.
- **Voice volume** is independent of the media volume. It is set only while speaking, then restored.
- **Whisper** (like Alexa): during your night hours, or when you spoke softly, answers are quieter
  and slightly slower. When a spoken answer is a question, the microphone re-opens by itself
  (*Listen for the answer*).

## Measured on the Lenovo Tab K10

| | Time |
|---|---|
| Speech to text (after you stop talking) | 2–3.5 s |
| Parser command, end to end (API round trip) | about 1 s |
| Small talk | about 1 s |
| Qwen3 0.6B action (model already loaded) | 6–11 s |
| First audio of a spoken answer | 1–2 s |
| llama-server RAM (resident, idle) | about 440 MB anonymous + mapped model |

## Privacy and the alarm

- The microphone is **only on after you tap**. There is no wake word, by design.
- The speech recogniser, the model and the voice are separate from the alarm path. Alarms
  are scheduled with `AlarmManager.setAlarmClock` and ring from a foreground service, whatever the
  assistant is doing. While an alarm rings, the assistant does not speak.
- Model downloads come straight from their authors (alphacephei.com, Hugging Face, the sherpa-onnx
  releases). Nothing is uploaded.
