# Building

```
./gradlew build
```

The jar lands in `build/libs/`. Gradle provisions Java 25 through the foojay resolver if you do not already have it, so a fresh clone should build with nothing installed but Gradle itself.

To launch a dev client with the mod already loaded:

```
./gradlew runClient
```

## Toolchain

Fabric, Mojang official mappings, Java 25. Versions live in `gradle.properties` and are the only place they are written down:

| | |
| --- | --- |
| `minecraft_version` | 26.2 |
| `loader_version` | 0.19.3 |
| `loom_version` | 1.17.17 |
| `fabric_api_version` | 0.156.0+26.2 |

Check these against https://fabricmc.net/develop before bumping. Loom is pinned to a release, `1.17-SNAPSHOT` moved under me twice.

## Layout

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

Everything is client side. There is one Mixin, `MobSoundAccessor`, which reaches the ambient sound for an entity type so a mob can speak in its own voice. It is declared `"required": false` with `defaultRequire: 0`, so if it ever fails to apply the mod keeps working and falls back to a small hardcoded table.

## Talking to a model without the game

The prompt and the reply parser are ordinary classes with no Minecraft types in them, which makes them easy to poke at directly:

- `PromptBuilder.system()` builds the system prompt from an `EntityContext`
- `Dialogue.parse()` turns a raw reply into speech plus a list of actions
- `AgentLoop.run()` is the multi-step loop, and takes a `ToolBox` you can stub

If you are testing a new model, that is the path worth exercising. A model that scores well on chat can still be useless here because it never emits `<say>`, or emits an action tag with no words beside it.

## CI

`.github/workflows/build.yml` builds every push and pull request and uploads the jar as an artifact.

`.github/workflows/release.yml` fires on a tag matching `v*` and creates a GitHub release with the mod jar and generated notes. Just the mod jar, the sources one is skipped.

```
git tag v0.2.0
git push origin v0.2.0
```

Set `mod_version` in `gradle.properties` to match the tag first. CI checks they agree.
