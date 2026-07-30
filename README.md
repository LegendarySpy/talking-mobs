<div align="center">
  <h1>Talking Mobs</h1>
  <p>Hold a key and talk out loud to anything alive in Minecraft.</p>
  <p>
    <img src="https://img.shields.io/badge/Minecraft-26.2-62b47a?style=for-the-badge" alt="Minecraft 26.2" />
    <img src="https://img.shields.io/badge/Fabric-client%20only-c9a227?style=for-the-badge" alt="Fabric, client only" />
    <img src="https://img.shields.io/badge/Java-25-e76f51?style=for-the-badge" alt="Java 25" />
  </p>
</div>

---

Hold **V**, say something, let go. The mob you are looking at hears you and answers in a bubble above its head. It remembers you the next time, it can follow you or refuse to, and the village talks about you behind your back.

Your voice is transcribed on-device by [Glimpse](https://tryglimpse.cc), so the audio never leaves your machine. The reply comes from any OpenAI-compatible endpoint you point it at, local or hosted.

This is a tech demo. It exists to show what a dictation engine is good for once it stops being a text box.

## Requirements

- Minecraft 26.2 with Fabric Loader 0.19.3+ and Fabric API
- Java 25
- [Glimpse](https://tryglimpse.cc) with at least one on-device speech model installed. This is what does the listening, and nothing has to be running: the mod shells out to the `glimpse` CLI.
- Somewhere to get replies from: LM Studio, Ollama, llama.cpp, or a hosted provider

macOS and Windows.

## Setup

Type `/tm` in game. That opens a settings screen: pick a provider, paste an endpoint or a key, step through the models the server actually offers, and press **Test**.

```
Listening   [ Glimpse        ]   on this machine
Endpoint    [ http://127.0.0.1:11435    ]
API key     [ none needed               ]
Model       [ whisper_large_v3_turbo  ] [>]

Replies     [ Groq           ]
Endpoint    [ https://api.groq.com/openai/v1 ]
API key     [ ****************          ]
Model       [ qwen/qwen3.6-27b        ] [>]

[ Test ]                          [ Done ]
```

The key field is masked as you type and is never filled in with the key you already have, so the real value is never drawn on screen. Leaving it blank keeps whatever is saved; its placeholder tells you where the current key comes from. There is a bindable key for the screen under Controls, if you would rather not type a command.

If you prefer chat, one command does the same job:

```
/tm use groq
```

That points **replies** at Groq, takes the key from `GROQ_API_KEY` if it is set, and immediately runs a real round trip to prove it works.

Listening stays with Glimpse, which is the point: your voice is transcribed on your own machine and the audio never leaves it.

There are two ways to reach it, and the default needs no setup at all:

| Listening | |
| --- | --- |
| **Glimpse** | shells out to the `glimpse` CLI. No server, no API to enable, no key. Around 180 ms for a short sentence. |
| **Glimpse API** | posts to the local API on `127.0.0.1:11435`, for when you already have it running (`glimpse api start`). |
| **Custom** | any OpenAI-compatible `/audio/transcriptions` endpoint, if you really want your voice leaving the machine. |

The CLI path always names an on-device model explicitly, so it will not quietly fall through to a remote one just because that happens to be active in the app.

Providers for replies: `lmstudio`, `ollama`, `llamacpp`, `groq`, `openai`, `openrouter`, `cerebras`, `together`, `mistral`, `custom`. Keys come from that provider's usual environment variable (`GROQ_API_KEY`, `OPENAI_API_KEY`, and so on), so a key need never be written to disk. Keys are never printed back to you, not even partially.

### When it does not work

Press **Test** on the settings screen, or run `/tm test`.

Parameters a provider rejects are dropped and the request retried, so a model that does not accept `reasoning_effort` (Mistral, for one) stops being a hard failure and the mod remembers not to send it again.

Every check names the actual cause rather than a status code. `nothing is listening at http://127.0.0.1:1234` is a different problem from `the API key was rejected`, and neither is `no such endpoint here; check the URL, and the model name`. The speech check transcribes a fraction of a second of silence, which exercises the real path instead of only asking whether the door opens.

## Commands

`/talkingmobs`, or `/tm` for short. All client-side, so they need no permissions and work on servers that have never heard of this mod.

| Command | |
| --- | --- |
| `/tm` | open the settings screen |
| `/tm status` | what is configured right now, as text |
| `/tm use <provider>` | point replies at a provider and test it |
| `/tm test` | why it is not working |
| `/tm models [chat\|speech]` | what this provider actually offers, fetched live |
| `/tm say <words>` | talk without the microphone |
| `/tm speech provider\|endpoint\|key\|model\|language` | the listening half |
| `/tm llm provider\|endpoint\|key\|model` | the replying half |
| `/tm set <knob> <value>` | tokens, steps, temperature, reasoning, vision-width, memory, range, output, bubble-seconds, bubble-range, ambient-cooldown |
| `/tm feature <name> <true\|false>` | actions, events, surroundings, relationships, gossip, overhear, ambient, vision |
| `/tm stats` | tokens spent this session, this world, and ever |
| `/tm forget [all]` | make one creature, or everyone, forget you |

Model names tab-complete from a live `/models` call against whatever you are pointed at.

## What the mobs can do

They are agents, not chatbots. Before answering, a creature may spend a round looking something up, and only its final reply is ever spoken:

| | |
| --- | --- |
| `<scan/>` | take stock of who is standing about |
| `<inspect>who</inspect>` | look closer at one particular creature |
| `<recall>subject</recall>` | think back further than its recent memory |
| `<listen/>` | what has been going around lately |
| `<wares/>` | its real trade offers, if it trades |
| `<see/>` | a render from its own eyes, sent as an image |

And they act in the same breath they speak: `follow`, `stay`, `approach`, `flee`, `look`, `jump`, `emote`, `sit`, `stand`, `befriend`, `attack` (by kind or by name tag), `name` themselves, `remember` a place you are standing in, and `goto` a place they have been told about.

Beyond that:

- **Memory per individual.** Keyed on entity UUID, so it is that specific wolf that remembers you, not wolves generally.
- **Gossip.** What happens to one creature is left at the place it happened, and others nearby repeat it later. Nearby mobs also overhear what you say to someone else. Both cost zero extra model calls.
- **Event awareness.** They know they were hit, healed, or fed, and by whom.
- **A voice.** A mob sounds like itself when it speaks. The sound is taken from the game's own ambient sound for that creature, through a Mixin, so per-variant and modded mobs are covered; if that accessor ever fails to apply it falls back to a small table rather than losing the reply.
- **Unprompted greetings.** Someone who already knows you may speak first, heavily rate limited because every greeting is a paid reply.

Carrying out orders needs a world this client is hosting, since moving a mob is the server's business. Everything else works anywhere.

## What it costs

Every feature is a switch, and each one turned off keeps a section out of the prompt:

```
/tm feature gossip false
/tm set steps 1
```

`/tm stats` breaks down tokens by session, by world, and across every world, which is the number that matters on a metered endpoint. A quiet reply runs a few hundred prompt tokens; leaving lookups and vision on can take it past nine hundred. Vision is off by default and is only paid for on the turns a creature actually chooses to look.

## How it is put together

Client-only. Fabric, Mojang official mappings, Java 25.

```
net/         one HTTP client, provider presets, diagnostics, speech, model catalog
llm/         the agent loop, the XML dialogue protocol, prompts, token ledger
entity/      what a mob knows about itself, its memory, gossip, places, actions
render/      the speech bubble, the point-of-view camera, mob voices
audio/       push-to-talk capture
```

Replies are loose XML rather than native tool calls, because a 1.2b model running on your own machine cannot do reliable function calling, and tool-call deltas fight against streaming the words into the bubble as they arrive.

## Building

```
./gradlew build
```

The jar lands in `build/libs/`. Gradle provisions Java 25 itself if you do not have it.

## License

MIT.
