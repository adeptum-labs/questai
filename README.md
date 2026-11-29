<p align="center">
	<img src="docs/assets/questai-logo.svg" alt="QuestAI logo">
</p>

# QuestAI

[![License: LGPL v3](https://img.shields.io/badge/License-LGPL_v3-blue.svg)](https://www.gnu.org/licenses/lgpl-3.0)

QuestAI is a Paper Minecraft server plugin that turns villagers and wandering peasants into AI-driven quest givers
with persistent personalities. It scans nearby villages and keeps them populated, gives every villager an
AI-generated name and personality, and lets players discover quests through natural conversation. Villagers
remember what each player has done for them, gossip about it to their neighbours, form kinships and rivalries
with each other, defend their homes during night raids, and pay out mcMMO XP, rare relics and other treasures.

The plugin runs on Minecraft 26.3 on Paper, builds against the 26.3 API and uses Java 25.

## Features

### Living villagers

- Assigns every villager an AI-generated name and personality in a single model call, persisted with the rest of
  the villager's profile in `villager-profiles.yml`.
- Per-player memory: villagers remember quests you completed, refused or accepted for them, parcels you carried
  and raids you helped break — and their dialogue reflects it.
- Gossip: villagers near each other exchange memories as hearsay, so a villager you have never met may already
  know your deeds. News travels even through unloaded chunks via stored villager locations.
- Relationships: villagers sharing a surname become kin automatically, and others bond as old friends or rivals
  over time. Ties colour dialogue and steer delivery quests toward family.
- Ambient life: cached greeting call-outs on the action bar as you pass, curious glances from villagers who only
  know you by rumour, and parcel hints when you approach a delivery recipient.
- Commissions: a villager's profession finally means something. Each trade takes on work of its own — arrows
  from the fletcher, dressed stone from the mason, a named and enchanted blade from the weaponsmith — priced in
  roles rather than exact blocks, gated behind how far the village has built and how well it thinks of you.
  Hand over the materials and the craftsman starts work; the piece has to be collected in person later, and the
  village remembers who commissioned it. The toolsmith's Craftsman's Whetstone hones a worn piece back toward
  new, which no vanilla bench can do.
- Repopulates villages around online players based on detected doors and workstations.

### Village works, stones and standing

- Village works: each named village raises a ladder of works, a watchtower, a palisade, a gate and a bell tower,
  from materials players donate through the dialogue, priced in roles (any log, any rough stone) rather than
  exact blocks. A funded work rises stage by stage while somebody is there to watch, and a finished bell tower
  rings the village's quest rewards a quarter richer.
- Teleport stones: a fully fortified village hands a trusted player its Village Teleport Stone, one per village;
  right-clicking it carries the holder back there, behind a per-player cooldown.
- Reputation: every village keeps a standing for each player. Quests done for its villagers and raids broken
  raise it; a raid lost, villagers lost in it and works torn down lower it, and the negative half mends with
  time. Standing scales how often villagers offer work and how well it pays, and a soured village refuses
  trade and donations, then work altogether.

### Quests

- Quest discovery through organic NPC conversation — NPCs hint they need help rather than showing explicit quest
  buttons, and their narratives are coloured by personality, shared history and village gossip.
- Five objective types: `KILL`, `COLLECT`, `TREASURE`, `FIND_NPC` and `DELIVERY` — deliveries carry a sealed
  package to another named villager, preferring the giver's kin and friends, with an in-character reaction on
  handover.
- Quest chains: completing a quest can open a short storyline of follow-ups from the same villager, with scaled
  rewards and a boosted relic chance on the finale.
- Up to three concurrent quests per player, tracked with boss bars, quest maps and a six-hour lifetime. A
  villager with work offers none to a player already on three, and says so.
- A collect quest takes the items it asked for once it is done; what the player held on taking it on stays
  theirs.
- Interactive quest log book — right-click to view all active quests, drop to abandon all quests.
- Rewards completed quests through the mcMMO `ExperienceAPI`, with festival and relic bonuses applied.

### Relics, events, mobs and the fallen star

- Five rare quest-exclusive relics with hand-drawn pixel-art sprites and light effects — bonus quest XP, better
  treasure, more quest offers, a villager-seeking compass and a peasant-summoning bell. Earned through a rare
  roll on quest completion or a treasure chest jackpot.
- Village events: night raids where named raider zombies converge on a village — break the raid and every
  villager present remembers and gossips about it — and rare daytime festivals granting a temporary quest-XP
  bonus.
- Custom mob variants forged from rare natural spawns: the towering **Gravehulk**, swarming knee-high
  **Gravelings** and the blaze-touched **Cinderling**, each with a tiny chance of dropping enchanted gear.
- Forged mobs sound like themselves. The Gravehulk growls an octave down with a ravager roar and a heartbeat
  under it, and thuds as it walks; Gravelings chitter an octave up. Ordinary zombies are untouched.
- Rats: harmless 3D-modelled vermin that scurry through caves — lit or dark — and around villages, squeak,
  never fight back even when struck, and drop Rat Meat. Built from an invisible silverfish carrying a
  cube-built model from the pack, since vanilla clients cannot be given new entity geometry. Furnaces,
  smokers and campfires all cook the meat into sprited Cooked Rat Meat rather than letting the vanilla
  recipe strip its identity into a plain cooked rabbit.
- Starfall: a very rare, visible night event — a star streaks across the sky and blasts a crater into natural
  terrain, guarded by Cinderlings and holding a glowing Star Fragment that villagers pay handsomely for.
- Wandering peasant NPCs that roam the world and offer quests to players they encounter.
- A themed resource pack is built at runtime and served over HTTP: scroll-banner dialogue GUI, custom buttons,
  relic and Star Fragment sprites — all generated pixel art, no bundled assets. The pack declares format range
  34-97.1 and emits item skins in both the legacy predicate format and the modern item definition format, so
  clients from 1.20.2 all the way to 26.3 render the sprites.

## Architecture

```mermaid
flowchart TD
	PluginYml[plugin.yml] --> Root[Plugin]
	Root --> AutoVillager[AutoVillagerPlugin]
	Root --> Lifecycle[villager.VillagerLifecycle]
	Root --> RandomQuest[RandomQuestPlugin]
	Root --> WanderingPeasant[WanderingPeasantPlugin]
	Root --> FlyingPig[FlyingPigPlugin]
	Root --> RelicListener[relic.RelicListener]
	Root --> MobForge[mob.MobForge]
	Root --> StarfallMgr[star.StarfallManager]
	Root --> EventMgr[event.VillageEventManager]
	Root --> QuestLogListener[quest.QuestLogListener]
	Root --> Windows[dialogue.DialogueWindowListener]
	Root --> Fortify[fortify.VillageFortification]
	Root --> Stones[teleport.VillageTeleportStones]
	Root --> Commissions[craft.VillageCommissions]
	Root --> RPM[resourcepack.ResourcePackManager]

	AutoVillager -- village scan callback --> EventMgr
	StarfallMgr --> MobForge
	RPM --> TexGen[resourcepack.TextureGenerator]

	RandomQuest --> QM[quest.QuestManager]
	RandomQuest --> ConvMgr[dialogue.ConversationManager]
	RandomQuest --> PES[quest.PlacedEntityStore]
	RandomQuest --> Ambient[villager.AmbientGreetingTask]
	RandomQuest --> Rewards[quest.QuestRewards]
	RandomQuest --> Namer[villager.VillagerNamer]
	Lifecycle --> Namer
	Lifecycle --> ProfileStore
	Windows --> ConvMgr
	Rewards --> McMMO[mcMMO ExperienceAPI]
	Rewards --> Standings[reputation.Standings]
	ConvMgr --> Standings
	ConvMgr --> Fortify
	ConvMgr --> Stones
	ConvMgr --> Commissions
	WanderingPeasant --> ConvMgr
	RelicListener --> WanderingPeasant

	ConvMgr --> QGS[service.QuestGenerationService]
	ConvMgr --> DialogueGui[dialogue.DialogueGui]
	ConvMgr --> DialoguePrompts[dialogue.DialoguePrompts]
	ConvMgr --> Chat[utility.ChatClient]
	Chat --> OpenAI[utility.OpenAiChatClient]

	ProfileStore[villager.VillagerProfileStore] --> Gossip[villager.GossipSpreader]
	ProfileStore --> Former[villager.RelationshipFormer]
	ProfileStore --> Summarizer[villager.MemorySummarizer]
	RandomQuest --> ProfileStore
	ConvMgr --> ProfileStore
	RelicListener --> ProfileStore
	EventMgr --> ProfileStore
	QGS --> Picker[service.DeliveryRecipientPicker]

	QM --> QP[quest.QuestProgress]
	QM --> QLB[quest.QuestLogBook]
	QM --> Staging[quest.QuestStaging]
	QP --> Quest[Quest]
	Quest --> Objective[QuestObjective]
	QuestLogListener --> QM
	QuestLogListener --> QLG[quest.QuestLogGui]
	RandomQuest --> DMR[quest.DestinationMarkerRenderer]
	AutoVillager --> VillageInfo[model.VillageInfo]
```

### Runtime Modules

| Area | Main files | Responsibility |
| --- | --- | --- |
| Plugin entry point | `Plugin`, `plugin.yml` | Wires the stores and subplugins, starts and stops them, registers listeners. |
| Village maintenance | `AutoVillagerPlugin`, `VillageInfo` | Detects villages by doors and workstations, spawns villagers, and feeds the village event system. |
| Villager profiles | `VillagerProfileStore`, `VillagerProfile`, `VillagerLifecycle`, `VillagerNamer`, `VillagerPersona`, `PlayerMemory`, `MemoryEvent`, `HearsayEvent`, `Relationship`, `ChainState`, `StoredLocation` | Names villagers as they spawn and load, sights them, and persists names, personalities, locations, per-player memory, hearsay, ties and chain state in `villager-profiles.yml`. |
| Social simulation | `GossipSpreader`, `RelationshipFormer`, `MemorySummarizer`, `AmbientGreetingTask` | Spreads memories as hearsay, forms kinships and rivalries, condenses history into dialogue context, and shows ambient greetings. |
| Dialogue system | `ConversationManager`, `ConversationState`, `ConversationPhase`, `DialogueFeatures`, `DialogueOptions`, `QuestGiving`, `DialogueGui`, `DialogueWindowListener`, `DialoguePrompts` | Manages NPC conversation flow, AI-driven dialogue with injected memory context, and inventory GUI screens. |
| Quest system | `RandomQuestPlugin`, `QuestSystem`, `QuestManager`, `QuestStaging`, `QuestCleanup`, `QuestRewards`, `QuestDestinations`, `QuestTags`, `TreasureLoot`, `QuestProgress`, `Quest`, `QuestObjective`, `QuestChains` | Places what a quest needs, tracks progress, advances chains, handles completion, and grants rewards. |
| Quest generation | `QuestGenerationService`, `DeliveryRecipientPicker` | Builds quests with random objectives, picks delivery recipients (preferring ties), and generates AI descriptions. |
| Deliveries | `DeliveryPackage` | The sealed package item carried between villagers. |
| Quest log | `QuestLogBook`, `QuestLogGui`, `QuestLogListener` | Interactive quest log book item and GUI for viewing and abandoning quests. |
| Relics | `QuestRelic`, `RelicItems`, `RelicRoll`, `RelicEffects`, `RelicCompass`, `RelicListener` | The rare relic set: identity, award rolls, passive boosts and right-click actives. |
| Village events | `VillageEventManager`, `VillageEvents`, `VillageKey`, `RaidState`, `FestivalState`, `VillageCheckListener` | Night raids and festivals triggered from the village scan. |
| Village works | `VillageFortification`, `VillageWork`, `VillageWorksStore`, `WorkSiting`, `PalisadeBuilder`, `WorkPayoff`, `WorkRewards` | Takes donations toward each village's next work, sites and raises it stage by stage, and hands out what it brings. |
| Teleport stones | `VillageTeleportStones`, `VillageTeleportStone`, `TeleportStoneStore`, `TeleportStoneCensus` | The one stone a fortified village grants, and the journey home it makes. |
| Reputation | `Reputation`, `Standings`, `VillageReputationStore`, `DemolitionWatch` | Each village's standing per player: what moves it, how it mends and what it changes. |
| Commissions | `VillageCommissions`, `CommissionDesk`, `Commission`, `CommissionStore`, `Whetstones` | Craftsmen's paid pieces of work, made over time and collected in person, and the whetstone that mends gear. |
| Custom mobs | `MobForge`, `MobVariant`, `MobRoll`, `MobTags`, `MobDrops`, `GearItem`, `GearEnchant` | Forges Gravehulks, Graveling swarms and Cinderlings from natural spawns, with enchanted gear drops. |
| Starfall | `StarfallManager`, `Starfall`, `StarFragment`, `FragmentBuyer` | The rare falling star: streak, crater, guarded fragment and the villager sell flow. |
| Resource pack | `ResourcePackManager`, `TextureGenerator` | Builds the themed pack at runtime (GUI sprites, relic and fragment art) and serves it over HTTP. |
| Wandering peasants | `WanderingPeasantPlugin` | Spawns roaming quest NPCs using Wandering Trader entities. |
| Map rendering | `DestinationMarkerRenderer` | Draws destination markers on quest maps for destination-based quests. |
| Placed entity safety | `PlacedEntityStore` | Persists quest-placed chests and hidden NPCs so orphans are swept after a crash. |
| Utility | `Pick`, `ChatClient`, `OpenAiChatClient`, `AiChat`, `GuiItems`, `YamlFile`, `Cooldowns`, `SkillXp`, `Inventories`, `ItemTags`, `Keys`, `GroundSearch` | Random picks, the chat model behind its own interface and its OpenAI implementation, one-shot chat model calls, GUI ItemStack building, the stores' YAML files, cooldowns, mcMMO XP, inventory counts, item tags and a search for open ground. |

## Quest Flow

```mermaid
sequenceDiagram
	actor Player
	participant NPC as Villager / Wandering Peasant
	participant ConvMgr as ConversationManager
	participant Profiles as VillagerProfileStore
	participant OpenAI as OpenAI chat model
	participant QuestManager
	participant QuestRewards
	participant Bukkit
	participant McMMO

	Player->>NPC: Right-click
	NPC->>ConvMgr: Start conversation
	ConvMgr->>Profiles: Fetch personality, memory, gossip, ties
	ConvMgr->>OpenAI: Generate greeting with history context
	OpenAI-->>ConvMgr: Greeting text
	ConvMgr->>Player: Show greeting GUI
	Player->>ConvMgr: Chat with NPC
	ConvMgr->>OpenAI: Generate casual chat (with quest hint if available)
	OpenAI-->>ConvMgr: Chat text hinting at trouble
	ConvMgr->>Player: Show chat with "Offer to help" button
	Player->>ConvMgr: Offer to help
	ConvMgr->>OpenAI: Generate quest narrative (chain and delivery aware)
	OpenAI-->>ConvMgr: Quest story
	ConvMgr->>Player: Show quest offer and accept/reject
	Player->>ConvMgr: Accept quest
	ConvMgr->>QuestManager: Assign quest + give quest log book
	QuestManager->>Bukkit: Create boss bars and progress task
	Player->>Bukkit: Kill, collect, deliver, or reach destination
	Bukkit->>QuestManager: Count progress
	Bukkit->>QuestRewards: Complete quest
	QuestRewards->>McMMO: Award XP (relic, festival, bell and standing scaling)
	QuestRewards->>Profiles: Record the deed, gossip spreads it
```

## Quest Log

Players receive a **Quest Log** book when they accept their first quest. The book serves as
an interactive quest tracker:

- **Right-click** the book to open a GUI showing all active quests with progress, time remaining, and objectives.
- **Click an abandon button** below any quest to cancel it (spawned entities and items are cleaned up).
- **Drop the book** to abandon all active quests — the book evaporates and all quest-related entities are removed.

## Village Scan Flow

```mermaid
flowchart LR
	PlayerTick[Scheduled player scan] --> Location[Player location]
	Location --> Blocks[Count doors and workstations]
	Blocks --> EnoughBlocks{Village blocks found?}
	EnoughBlocks -- no --> Stop[Do nothing]
	EnoughBlocks -- yes --> Events[Notify village event and nameplate systems]
	Events --> Spawn{Villagers below door-based target?}
	Spawn -- no --> Stop
	Spawn -- yes --> Create[Spawn persistent villagers near player]
```

## Village Names

Every village earns a name the first time someone walks into it, and a large
fading title greets the player as they enter. Walking out re-arms the
greeting — with a few seconds of debounce, so skirting the boundary does not
replay it — and walking straight into a neighbouring village swaps titles
without needing a spell outside. A title rather than a boss bar keeps the
name from reading as a progress bar and from stacking with the quest
objective and timer bars.

The two halves run at very different speeds. Naming a village means surveying
tens of thousands of blocks, so it rides the existing five-minute sweep plus a
tightly throttled on-demand probe for villages nobody has visited yet. Deciding
whether a player is *inside* an already-named village is only a distance check
against a cached centre, so it runs every second and reads nothing.

Names come from the language model, seasoned with the biome and the size of the
settlement, and are kept forever once assigned. If the model cannot be reached
the village still gets a name derived from its own coordinates, so it is never
left anonymous and never retried in a loop.

Villages are matched by distance from a stored centre rather than by map cell.
A large village straddling a cell boundary would otherwise answer to two
different names depending on which half you were standing in.

## Mob Voices

A mob's sounds are chosen client-side from its **entity type**, so there is no
way to hand one zombie a different growl, and replacing `entity.zombie.ambient`
in a resource pack would change every zombie in the world. Forged mobs are
therefore silenced outright and given their voices back from the plugin.

That is all-or-nothing: silencing takes the hurt cry and the footsteps with it,
so a variant's voice has to cover everything it should still be heard doing.
`MobVoiceTest` guards against a gap, since a missing entry means silence rather
than a fallback.

Pitch is clamped by the client to 0.5-2.0, one octave either side of normal.
That is not much room, so the Gravehulk's weight comes from layering a ravager
roar and a warden heartbeat beneath the groan rather than from pitch alone. The
Graveling has an easier job going up.

Sounds are named by string rather than by the `Sound` enum, which keeps the
table free of registry-backed types and testable — and means a pack-supplied
`questai:` sound would be a data change rather than a rewrite. They play under
`SoundCategory.HOSTILE`, so a player's Hostile Creatures volume slider governs
them exactly as it would the vanilla growls they stand in for.

## Persistence

| File | Contents |
| --- | --- |
| `config.yml` | OpenAI, resource pack, rat and village feature settings. |
| `villager-profiles.yml` | Villager names, personalities, locations, per-player memory, hearsay, relationships and chain state, stamped with the time the store had reached, so time the server was off ages no memory. |
| `village-names.yml` | The generated name and centre of every village discovered so far. |
| `village-reputation.yml` | Every village's standing per player. |
| `village-works.yml` | Each village's works: the tier reached, what has been donated towards the next, and what stands built. |
| `teleport-stones.yml` | Which village's teleport stone is out in the world, and who holds it. |
| `village-commissions.yml` | The commissions on each village's bench. |
| `placed-entities.yml` | Quest-placed chests and hidden NPCs, swept on startup after a crash. |
| `questai-pack.zip` | The generated resource pack, saved for debugging and manual hosting. |

## Configuration

On first start the plugin writes its defaults to `plugins/questai/config.yml`. It needs an OpenAI API key,
read from that file:

```yaml
openai.api-key: "your-api-key"
openai.model: "gpt-5.4-nano"
openai.timeout-seconds: 10   # how long one call may take before it is given up on
openai.max-retries: 1        # further goes after a call fails
```

When `openai.api-key` is blank, the key is read from the `QUESTAI_OPENAI_API_KEY` environment variable instead.
With neither set, the plugin logs where to put the key and disables itself.

A build can bake a key into the jar's defaults through the `questai.openai.api-key` Maven property, blank
unless set. For a jar that only runs on your own server, set it in an active profile in `~/.m2/settings.xml`:

```xml
<profile>
  <id>questai</id>
  <properties>
    <questai.openai.api-key>your-api-key</questai.openai.api-key>
  </properties>
</profile>
```

Anyone holding such a jar holds the key, so never hand one out.

Optional resource pack settings (defaults shown):

```yaml
resourcepack:
  enabled: true
  port: 8163
  hostname: ""   # public IP or DNS name; auto-detected when empty
```

Optional village nameplate settings (defaults shown):

```yaml
villages:
  nameplate:
    enabled: true
    radius: 64.0   # how far from a village centre still counts as inside
```

Optional village works, teleport stone and commission settings (defaults shown):

```yaml
villages:
  fortify:
    enabled: true
    stage-interval-seconds: 300
    pulse-interval-seconds: 60
    witness-radius: 96
  teleport:
    enabled: true
    cooldown-seconds: 120   # per player, across all of their stones
  commissions:
    enabled: true
    speed: 1.0              # divides every commission's wait
```

Optional rat settings (defaults shown):

```yaml
rats:
  enabled: true
```

The defaults packaged into the jar come from the tracked `src/main/config/config.yml`, which holds every setting the
plugin reads and a blank API key. A local `src/main/resources/config.yml` is ignored by Git and excluded from the
jar, so a key kept there for development never ships.

## Testing

```bash
mvn test
```

Tests use JUnit 5 with Mockito to mock Bukkit server types. No live Minecraft server is needed. Registry-backed
Bukkit types (sounds, attributes, enchantments) cannot initialize off-server, so game logic is kept in pure,
fully-tested classes and only thin glue classes touch those registries.

## Build

Requirements:

- JDK 25 or newer — Paper 26.x ships Java 25 bytecode, so older JDKs cannot even compile against the API
- Maven
- Paper API and mcMMO dependencies available through the configured Maven repositories

The build resolves its JDK through Maven toolchains, so `~/.m2/toolchains.xml` must register a Java 25
installation:

```xml
<toolchains>
	<toolchain>
		<type>jdk</type>
		<provides>
			<version>25</version>
		</provides>
		<configuration>
			<jdkHome>/path/to/jdk-25</jdkHome>
		</configuration>
	</toolchain>
</toolchains>
```

The plugin builds against Minecraft 26.3 (Paper API `26.3.build.200-stable`, plugin
`api-version: '26.3'`). MockBukkit, which backs the GUI tests, ships one artifact per Minecraft
version, so raising the API also means moving to the matching `mockbukkit-v*` artifact.

The jar holds only the plugin's own classes. Paper downloads the OpenAI client library (`langchain4j-open-ai`, listed
under `libraries:` in `plugin.yml`) and its dependencies from a Maven Central mirror on first start.

Useful commands:

```bash
mvn clean compile
mvn test
mvn package
```
