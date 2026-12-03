# Building

```
./gradlew build
./gradlew -Pmc=26.2 build
```

Each builds a Fabric and a NeoForge jar for one Minecraft version, in `fabric/build/libs/` and `neoforge/build/libs/`. Gradle provisions Java 25 through the foojay resolver if you do not already have it.

To launch a dev client with the mod loaded:

```
./gradlew :fabric:runClient
./gradlew :neoforge:runClient
```

## Toolchain

Mojang official mappings, Java 25. Shared versions live in `gradle.properties`, and the ones that change with Minecraft live in `versions/<mc>.properties`:

| | 26.2 | 26.3 |
| --- | --- | --- |
| Fabric API | 0.161.0+26.2 | 0.168.0+26.3 |
| NeoForge | 26.2.0.95 | 26.3.0.119 |

Fabric Loader 0.20.1, Loom 1.19.7, ModDevGradle 2.0.149, Gradle 9.9.3. Check https://fabricmc.net/develop and https://projects.neoforged.net/neoforged/neoforge before bumping.

## Layout

```
common/src/main/     everything, written against vanilla Minecraft only
common/src/<mc>/     the few lines that differ between Minecraft versions
common/src/e2e/      the in-game test driver
fabric/  neoforge/   one small entrypoint each: config dir, key bindings, commands, HUD, tick
harness/             the model bench, which runs without Minecraft
```

Inside `common/src/main/java/com/glimpse/talkingmobs/`:

```
net/         one HTTP client, provider presets, diagnostics, speech, model catalog
llm/         the agent loop, the XML dialogue protocol, prompts, token ledger
entity/      what a mob knows about itself, its memory, gossip, places, actions
render/      the speech bubble, the point-of-view camera, mob voices
audio/       push-to-talk capture
ui/          the settings screen
config/      settings and their defaults
util/        json on disk
```

Everything is client side. Two Mixins, `MobSoundAccessor` and `MobTargetAccessor`, are declared `"required": false` with `defaultRequire: 0`, so if one fails to apply the mod keeps working.

## Benching models

The prompt, the parser and the agent loop have no Minecraft types in them, so `harness/` runs them against any OpenAI-compatible endpoint with scripted mobs from `harness/scenarios/`:

```
harness/tm bench --model lfm3-1.7b --runs 3
harness/tm chat --model lfm3-1.7b --scenario wolf-follow
harness/tm prompt --scenario villager-trades
harness/bench-models lfm3-1.7b ternary-bonsai-2-4b-mlx
```

`bench` scores each reply on whether the mob spoke, kept it short, stayed in character, looked things up before answering, did what it agreed to and nothing it was not asked to, and only named things it was told about. Every run, with its raw model output, lands in `harness/results/`. `bench-models` loads each model in LM Studio in turn and prints one table at the end.

A scenario is a JSON file: the mob and its facts, what its lookups return, the line said to it, and what a good answer contains.

## Testing in the game

```
harness/e2e [model]
```

Launches a real client for each of Fabric and NeoForge on 26.2 and 26.3, creates a world, talks to a villager and a tamed wolf through `/tmob say`, and checks the wolf actually follows when it says it will. Each run writes `run/e2e-<loader>-<mc>/talkingmobs-e2e.txt` and screenshots of the bubbles. `TARGETS="26.3:fabric"` narrows it down. It needs LM Studio running.

## Releasing

Set `mod_version` in `gradle.properties`, then:

```
git tag -a v0.3.0 -m "0.3.0" -m "What changed, in a line or two."
git push origin v0.3.0
```

`.github/workflows/release.yml` checks the tag against `mod_version`, builds all four jars, makes a GitHub release, and publishes each jar to Modrinth as its own version. The tag message after its first line becomes the release notes and the Modrinth changelog. The Modrinth step needs a `MODRINTH_TOKEN` repository secret with the "Create versions" scope, and skips itself with a warning if there is none.

`.github/workflows/build.yml` builds both Minecraft versions on every push and pull request.
