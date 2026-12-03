<div align="center">
  <img src="src/main/resources/assets/talkingmobs/icon.png" width="96" alt="Talking Mobs" />
  <h1>Talking Mobs</h1>
  <p>Hold a key and talk out loud to anything alive in Minecraft.</p>
  <p>
    <img src="https://img.shields.io/badge/Minecraft-26.2%20%7C%2026.3-62b47a?style=for-the-badge" alt="Minecraft 26.2 and 26.3" />
    <img src="https://img.shields.io/badge/Fabric%20%7C%20NeoForge-client%20only-c9a227?style=for-the-badge" alt="Fabric and NeoForge, client only" />
    <img src="https://img.shields.io/badge/Java-25-e76f51?style=for-the-badge" alt="Java 25" />
  </p>
</div>

---

Hold **V**, say something, let go. Whatever you are looking at hears you and answers in a bubble over its head. It remembers you next time. Tell a wolf to follow you and it might, or it might not. The village gossips about you either way.

Your voice is transcribed on your own machine, and the reply comes from whatever model you point it at, which for most people means LM Studio running something small and local.

Client side only, so you can run it on a normal server without anyone else installing anything.

## What you need

- Minecraft 26.2 or 26.3, with either Fabric Loader 0.20.1 and Fabric API, or NeoForge
- Java 25
- Something to turn your voice into text: [Glimpse](https://tryglimpse.cc), or any OpenAI-compatible `/audio/transcriptions` endpoint
- Something to write the replies: [LM Studio](https://lmstudio.ai), Ollama, llama.cpp, or a hosted provider

macOS and Windows.

## Setting it up

Type `/tmob`. You get a screen with two halves, listening on top and replies underneath. Each takes a provider, an endpoint and a model, and the arrow beside the model box steps through what that server has loaded. Press Test and it tells you what is broken.

Both halves default to something that needs no configuration: Glimpse for listening, LM Studio on `127.0.0.1:1234` for replies. Neither wants a key, so if you have both installed you can close the screen.

**Glimpse** is a dictation app I write, so it is wired in properly here and shells out to the CLI with no server to start. One caveat: while the Glimpse app is running the CLI transcribes with whatever model is active there and ignores what the mod asked for, so if Glimpse is set to remote speech your audio leaves the machine. `/tmob test` checks for this and warns you.

**Glimpse API** posts to `127.0.0.1:11435` if you already have `glimpse api start` running, and takes a key if you started it with one. **Custom** is any OpenAI-compatible transcription endpoint.

Local reply providers need no key, so the screen hides the box for them. Groq, OpenAI, OpenRouter, Cerebras, Together and Mistral read one from the usual environment variable. Type a key in instead and it is masked as you go, but it lands in `settings.json` in plain text.

## Which model to use

I ran the mod's real prompt through a dozen scripted conversations per model, three times each, scoring whether the mob spoke, kept it short, stayed in character, looked things up before answering, did what it agreed to and nothing else, and only named things it had been told about. `harness/` in this repo does the scoring, so you can run it on your own models.

| model | score | median reply |
| --- | --- | --- |
| **Qwen3.5 4B** (GGUF) | 88% | 0.5s |
| Gemma 4 E4B | 82% | 1.4s |
| LFM3 1.7B | 78% | 0.8s |
| Ternary Bonsai 2 2B | 74% | 0.4s |

Timings are on an M2 Pro in LM Studio. **Qwen3.5 4B** is what I would use: it scored best, and it is the only one that reliably walked to the place it was sent. LFM3 is the pick if you are short on memory, at about 2 GB. Bonsai 2 2B is fast, but it tacks on actions nobody asked for, so a villager you greet may start following you.

Most of these are thinking models, and a mob that thinks takes 15 to 50 seconds to answer. The mod asks for no thinking by default (`/tmob set reasoning none`), which made LFM3 twenty times faster and raised its score. Some builds ignore that and always think: the MLX builds of Qwen3.5 and the larger Bonsai 2 models answered fewer than one time in five. Use the GGUF build of Qwen3.5.

For Glimpse, any local model transcribes a short sentence in about a second. `parakeet_unified_en_int8` is the one I would recommend.

## Commands

`/talkingmobs`, or `/tmob` for short. Not `/tm`, which vanilla uses for team chat.

| | |
| --- | --- |
| `/tmob` | the settings screen |
| `/tmob status` | what is configured right now |
| `/tmob test` | why it is not working |
| `/tmob use <provider>` | point replies somewhere and test it |
| `/tmob models [chat\|speech]` | what this provider offers, fetched live |
| `/tmob say <words>` | talk without the microphone |
| `/tmob speech provider\|endpoint\|key\|model\|language` | the listening half |
| `/tmob llm provider\|endpoint\|key\|model` | the replying half |
| `/tmob set <knob> <value>` | tokens, steps, temperature, reasoning, sentences, memory, range, bubble timings |
| `/tmob feature <name> <true\|false>` | actions, events, surroundings, relationships, gossip, overhear, ambient, vision, trace |
| `/tmob stats` | tokens spent this session, this world, and ever |
| `/tmob forget [all]` | make one creature, or everyone, forget you |

Model names tab-complete from whatever you are pointed at.

## What the mobs can do

Before answering, a mob can spend a round looking something up. Then it may speak.

- `<scan/>` who is standing about
- `<inspect>who</inspect>` a closer look at one creature
- `<recall>subject</recall>` further back than its recent memory
- `<listen/>` what has been going around
- `<wares/>` its real trade offers, if it trades
- `<see/>` a render from its own eyes, sent as an image

They act in the same reply they speak in: `follow`, `stay`, `approach`, `flee`, `look`, `jump`, `emote`, `sit`, `stand`, `befriend`, `attack` by kind or by name tag, `name` themselves, `mark` the spot you are standing on, and `goto` somewhere they know. Tell one that is attacking you to stop and it will break off, if you can persuade it.

- **Memory per individual.** That one wolf remembers you, not wolves.
- **Gossip.** Anything within about 64 blocks overhears what you say to someone else, and may confront you about it or pass it on.
- **Events.** They know they were hit, healed or fed, and if they were hit, by whom.
- **Voices.** A mob speaks in its own ambient sound, so variants and modded mobs are covered.
- **Greetings.** Something that already knows you may speak first, heavily rate limited.

Giving orders needs a world you are hosting, singleplayer or open to LAN. On someone else's server mobs still talk, they just do not move.

## When something looks wrong

```
/tmob feature trace true
```

That writes what each mob heard, what it decided, which lookups it ran and whether its actions worked to `config/talkingmobs/trace.log`. `/tmob status` prints the path. It is off by default because it records everything you say out loud.

## What it costs

Every feature is a switch, and turning one off keeps its section out of the prompt:

```
/tmob feature gossip false
/tmob set steps 1
```

A quiet reply is a few hundred prompt tokens, about 1,200 with everything on. Vision is off by default. `/tmob stats` breaks the total down by session, by world, and across every world.

## Building

See [BUILDING.md](BUILDING.md). Short version: `./gradlew build`, and Gradle fetches Java 25 itself. It also covers the model bench and the in-game test.

## License

MIT.
