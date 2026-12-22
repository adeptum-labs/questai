<p align="center">
	<img src="docs/assets/questai-banner.png" alt="QuestAI banner">
</p>

# QuestAI

[![Latest release](https://img.shields.io/github/release/adeptum-labs/questai.svg?style=flat-square)](https://github.com/adeptum-labs/questai/releases/latest)
[![Tests](https://img.shields.io/github/actions/workflow/status/adeptum-labs/questai/tests.yml?branch=master&label=tests&style=flat-square)](https://github.com/adeptum-labs/questai/actions/workflows/tests.yml)
[![License](https://img.shields.io/github/license/adeptum-labs/questai.svg?style=flat-square)](https://github.com/adeptum-labs/questai/blob/master/LICENSE)
[![Paper](https://img.shields.io/badge/paper-26.3-blue.svg?style=flat-square)](https://papermc.io/software/paper)
[![Java](https://img.shields.io/badge/java-25-orange.svg?style=flat-square)](https://adoptium.net/)

A Paper plugin that turns villagers and wandering peasants into AI-driven quest givers with names,
personalities and memories. Villagers remember what each player did for them, gossip about it, defend their
village in night raids and pay out mcMMO XP, relics and treasure.

Runs on Paper 26.3 with Java 25. Requires mcMMO.

## Features

- **Living villagers.** Every villager gets an AI-generated name and personality. They remember your deeds,
  pass them on as gossip, form kinships and rivalries, and greet you as you pass. Villages are named on first
  visit and kept populated around online players.
- **Quests.** Found through conversation rather than buttons. Six objectives: `KILL`, `COLLECT`, `TREASURE`,
  `FIND_NPC`, `DELIVERY` and `ESCORT`. Quests can chain into short storylines. A player holds at most three at
  once, tracked with boss bars, quest maps and a quest log book.
- **Caravans.** Escort a trader and its pack llamas to a neighbouring village, fending off ambushes on the road.
  Both villages gain standing and remember you, and the surviving llamas pay out their cargo.
- **Village works.** Players donate materials toward a watchtower, palisade, gate and bell tower, which rise
  stage by stage. A fully fortified village grants a trusted player its teleport stone.
- **Reputation.** Each village keeps a standing per player. It scales quest offers and pay; a soured village
  refuses trade and work.
- **Commissions.** Craftsmen take paid work by profession, made over time and collected in person.
- **Relics, events and mobs.** Five rare relics, night raids, festivals, forged mob variants (Gravehulk,
  Gravelings, Cinderling) with their own voices, rats, and a rare starfall that leaves a Star Fragment.
- **Resource pack.** Generated at runtime and served over HTTP: dialogue GUI, relic and fragment sprites. It
  declares formats 34 to 97.1, so clients from 1.20.2 to 26.3 render it.

## Architecture

```mermaid
flowchart LR
	Plugin --> Villages[Village scan and repopulation]
	Plugin --> Villagers[Villager lifecycle and profiles]
	Plugin --> Quests[Quest plugin]
	Plugin --> Features[Works, stones, commissions, reputation]
	Plugin --> World[Events, mobs, starfall, relics]
	Plugin --> Pack[Resource pack]

	Quests --> Dialogue[Conversation manager]
	Dialogue --> Model[OpenAI chat model]
	Dialogue --> Villagers
	Dialogue --> Features
	Quests --> Rewards[Rewards via mcMMO]
	Villages --> World
```

Each box is a sub-plugin started and stopped by `Plugin`. The conversation manager drives every dialogue:
it reads the villager's profile, asks the model for lines and quest stories, and hands accepted quests to the
quest manager.

## Persistence

All files live in `plugins/questai/`:

| File | Contents |
| --- | --- |
| `config.yml` | Settings. |
| `villager-profiles.yml` | Names, personalities, memories, gossip, ties and quest chains. |
| `village-names.yml` | Village names and centres. |
| `village-reputation.yml` | Standing per village and player. |
| `village-works.yml` | Works built and donations so far. |
| `teleport-stones.yml` | Which stones are out and who holds them. |
| `village-commissions.yml` | Open commissions. |
| `placed-entities.yml` | Quest chests and hidden NPCs, cleaned up after a crash. |
| `questai-pack.zip` | The generated resource pack. |

## Configuration

The plugin writes its defaults to `plugins/questai/config.yml` on first start (defaults shown):

```yaml
openai.api-key: ""              # or set QUESTAI_OPENAI_API_KEY
openai.base-url: ""             # OpenAI when empty
openai.model: "gpt-6-luna"
openai.reasoning-effort: "none"
openai.timeout-seconds: 10
openai.max-retries: 1

resourcepack:
  enabled: true
  port: 8163
  hostname: ""                  # auto-detected when empty

rats:
  enabled: true

villages:
  nameplate:
    enabled: true
    radius: 64.0
  fortify:
    enabled: true
    stage-interval-seconds: 300
    pulse-interval-seconds: 60
    witness-radius: 96
  teleport:
    enabled: true
    cooldown-seconds: 120
  commissions:
    enabled: true
    speed: 1.0
```

Set `openai.base-url` to use another server that speaks the OpenAI chat completions API, such as
`http://localhost:11434/v1`, and set `openai.model` to a model it serves. Such a server may not need a key.
Any key that is set, the environment variable's included, is sent to it.

Without an API key and without a base URL the plugin logs where to put a key and disables itself.

To bake a key into a jar for your own server, set the `questai.openai.api-key` Maven property in an active
profile in `~/.m2/settings.xml`. Anyone holding that jar holds the key, so never hand it out.

The packaged defaults come from the tracked `src/main/config/config.yml`. A local
`src/main/resources/config.yml` is ignored by Git and never ships.

## Build and test

Needs JDK 25, registered in `~/.m2/toolchains.xml`, and Maven.

```bash
mvn test
mvn package
```

Tests run on JUnit 5, Mockito and MockBukkit, without a server. MockBukkit ships one artifact per Minecraft
version, so moving the Paper API means moving to the matching `mockbukkit-v*` artifact.

Every push runs the tests on GitHub Actions. Pushing a tag such as `v1.0.0` builds that version and
publishes its jar as a GitHub release; a released jar carries no API key.

The jar holds only the plugin's classes. Paper downloads the OpenAI client (`langchain4j-open-ai`, listed under
`libraries:` in `plugin.yml`) on first start.

## License

Copyright (C) 2026 Adeptum AB, org nr. 559494-1824

QuestAI is free software under the [GNU Lesser General Public License](LICENSE), version 3 or later. It comes
without any warranty.
