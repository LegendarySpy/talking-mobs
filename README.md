<div align="center">
  <img src="src/main/resources/assets/talkingmobs/icon.png" width="96" alt="Talking Mobs" />
  <h1>Talking Mobs</h1>
  <p>Hold a key and talk out loud to anything alive in Minecraft.</p>
  <p>
    <img src="https://img.shields.io/badge/Minecraft-26.2-62b47a?style=for-the-badge" alt="Minecraft 26.2" />
    <img src="https://img.shields.io/badge/Fabric-client%20only-c9a227?style=for-the-badge" alt="Fabric, client only" />
    <img src="https://img.shields.io/badge/Java-25-e76f51?style=for-the-badge" alt="Java 25" />
  </p>
</div>

---

Hold **V**, say something, let go. Whatever you are looking at hears you and answers in a bubble over its head. It remembers you next time. Tell a wolf to follow you and it might, or it might not. The village gossips about you either way.

Your voice gets transcribed on your own machine, and the reply comes from whatever model you point it at, which for most people means LM Studio running something small and local. Nothing is hosted, there is no account, and no key is needed unless you actually want to use a paid API.

Client side only, so you can run it on a normal server without anyone else installing anything.

## What you need

- Minecraft 26.2, Fabric Loader 0.19.3 or newer, and Fabric API
- Java 25
- Something to turn your voice into text: [Glimpse](https://tryglimpse.cc), or any OpenAI-compatible `/audio/transcriptions` endpoint
- Something to write the replies: [LM Studio](https://lmstudio.ai), Ollama, llama.cpp, or a hosted provider

macOS and Windows.

## Setting it up

Type `/tmob` in game. You get a screen with two halves, listening on top and replies underneath. Each takes a provider, an endpoint, and a model, and the arrow beside the model box steps through whatever that server actually has loaded. Press Test and it tells you what is broken.

Both halves default to something that needs no configuration. Listening goes to Glimpse, which runs on your machine and wants no endpoint and no key. Replies go to LM Studio on `127.0.0.1:1234`, which also wants no key. If you have both installed, the defaults are already right and you can close the screen.

If you would rather type, `/tmob use lmstudio` and `/tmob use groq` do the same job, and run a real request afterwards to prove it worked. There is a bindable key for the settings screen under Controls too, though it sits under Miscellaneous rather than next to the push to talk key.

### The listening half

**Glimpse** is a dictation app I write, which is why it is wired in properly here. The mod shells out to the `glimpse` CLI, so there is no server to start and no API to enable.

One caveat worth spelling out. The mod names a local model on every call, but while the Glimpse app is running the CLI transcribes with whatever model is active in the app and ignores what was asked for. So if you have Glimpse switched to remote speech, your audio goes to that service regardless of what the mod wanted. `/tmob test` checks for exactly this and warns you. Pick a local model in Glimpse and the check goes green.

**Glimpse API** posts to `127.0.0.1:11435` instead, for when you already have `glimpse api start` running. That server takes an API key if you started it with one, so it gets an endpoint and a key box like any other.

**Custom** is any OpenAI-compatible transcription endpoint, if you would rather send audio elsewhere.

### The replies half

LM Studio, Ollama, and llama.cpp are local and need no key, so the settings screen hides the key box for them entirely. Groq, OpenAI, OpenRouter, Cerebras, Together, and Mistral all want one, read from the usual environment variable (`GROQ_API_KEY` and so on). If you type a key into the box instead it is masked as you type and never drawn back on screen, but it does get saved to `settings.json` in plain text, which the environment variable route avoids. There is an `x` beside the box to forget it again.

When a provider rejects one of the optional parameters, the reply request drops it and retries, and remembers not to send it again until the game restarts. Mistral refusing `reasoning_effort` used to be a hard failure.

## Which model to use

I ran the mod's real prompt through everything I had loaded locally, scoring whether the mob actually spoke, stayed in character, kept it short, and used the right lookup before answering.

- **LFM2.5 2.6B** is what I use. Around nine seconds a reply, fifteen at worst when it stops to look something up first. It keeps to one or two sentences reliably. Whether it remembers to use a lookup before answering is more like a coin flip, so a villager asked about its trades will sometimes just make something up.
- **Gemma 4 12B** writes better lines and gets the lookups right every time, but averaged about a minute an exchange for me and once took a minute and a half. Too slow to hold a conversation with unless your GPU is better than mine.
- **LFM2.5 1.2B** is quick and sometimes replies with a bare action and no words at all.
- **LFM2.5 230M** repeats your own question back at you and leaks its instructions.

All timings are on an M2 MacBook Pro, so scale them to whatever you have.

Below about 1B the XML falls apart completely. And all of the small ones will occasionally answer "what AI model are you" honestly instead of staying a creeper, which I have not found a way to prompt out of them.

For Glimpse, all the local models transcribe a short sentence in about a second, near enough identically. `parakeet_unified_en_int8` is the one I would recommend. It is small, quick, and punctuates sensibly.

## Commands

`/talkingmobs`, or `/tmob` for short. Not `/tm`, which vanilla already uses for team chat. All client side, so they need no permissions and work on servers that have never heard of this mod.

| | |
| --- | --- |
| `/tmob` | the settings screen |
| `/tmob status` | what is configured right now |
| `/tmob use <provider>` | point replies somewhere and test it |
| `/tmob test` | why it is not working |
| `/tmob models [chat\|speech]` | what this provider offers, fetched live |
| `/tmob say <words>` | talk without the microphone |
| `/tmob speech provider\|endpoint\|key\|model\|language` | the listening half |
| `/tmob llm provider\|endpoint\|key\|model` | the replying half |
| `/tmob set <knob> <value>` | tokens, steps, temperature, reasoning, vision-width, memory, range, output, bubble-seconds, bubble-range, ambient-cooldown |
| `/tmob feature <name> <true\|false>` | actions, events, surroundings, relationships, gossip, overhear, ambient, vision |
| `/tmob stats` | tokens spent this session, this world, and ever |
| `/tmob forget [all]` | make one creature, or everyone, forget you |

Model names tab-complete from a live model list: a `/models` call for chat, and whatever Glimpse reports installed for speech.

## What the mobs can actually do

Before answering, a mob can spend a round looking something up. Only its final reply gets spoken:

- `<scan/>` who is standing about
- `<inspect>who</inspect>` a closer look at one creature
- `<recall>subject</recall>` further back than its recent memory
- `<listen/>` what has been going around
- `<wares/>` its real trade offers, if it trades
- `<see/>` a render from its own eyes, sent as an image

They act in the same reply they speak in: `follow`, `stay`, `approach`, `flee`, `look`, `jump`, `emote`, `sit`, `stand`, `befriend`, `attack` by kind or by name tag, `name` themselves, `remember` where you are standing, and `goto` somewhere they have been told about. Tell one that is attacking you to stop and it will actually break off, if you can persuade it.

Beyond that:

- **Memory per individual.** Keyed on entity UUID. That one wolf remembers you.
- **Gossip.** What happens to a mob is left at the place it happened, and others bring it up later. Anything within about 64 blocks overhears what you say to someone else, and may confront you about it or pass it on. Neither costs an extra model call.
- **Events.** They know they were hit, healed, or fed, and if they were hit, by whom.
- **Voices.** A mob speaks in its own ambient sound, pulled through a Mixin so variants and modded mobs are covered. If the accessor fails to apply, it falls back to a small table.
- **Greetings.** Something that already knows you may speak first. Heavily rate limited, because every greeting is a paid reply.

Giving orders needs a world your client is hosting, since moving a mob is the server's job. Everything else works anywhere.

## What it costs

Every feature is a switch, and turning one off keeps its section out of the prompt:

```
/tmob feature gossip false
/tmob set steps 1
```

A quiet reply is a few hundred prompt tokens. With the lookups and everything else on it runs about 1,200. Vision is off by default and only costs anything on the turns a mob chooses to look. `/tmob stats` breaks the total down by session, by world, and across every world, which is the number that matters on a metered endpoint.

Replies are loose XML rather than native tool calls. A 1B model on your own machine cannot do reliable function calling, and tool-call deltas fight with streaming the words into the bubble as they arrive.

## Building

See [BUILDING.md](BUILDING.md). Short version: `./gradlew build`, and Gradle fetches Java 25 itself if you do not have it.

## License

MIT.
