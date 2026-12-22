/*
 * Copyright (C) 2026 Adeptum AB, org nr. 559494-1824
 *
 * This file is part of QuestAI.
 *
 * QuestAI is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation, either version 3 of
 * the License, or (at your option) any later version.
 *
 * QuestAI is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with QuestAI. If not, see
 * <https://www.gnu.org/licenses/>.
 */

package com.adeptum.questai;

import com.adeptum.questai.caravan.CaravanDestinations;
import com.adeptum.questai.caravan.CaravanManager;
import com.adeptum.questai.dialogue.ConversationManager;
import com.adeptum.questai.dialogue.DialogueFeatures;
import com.adeptum.questai.dialogue.DialogueWindowListener;
import com.adeptum.questai.dialogue.QuestGiving;
import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.fortify.VillageWorksStore;
import com.adeptum.questai.village.VillageMerger;
import com.adeptum.questai.village.VillageNameplate;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.mob.RatCooking;
import com.adeptum.questai.mob.RatSpawner;
import com.adeptum.questai.quest.QuestLogListener;
import com.adeptum.questai.quest.QuestSystem;
import com.adeptum.questai.quest.QuestTags;
import com.adeptum.questai.relic.RelicListener;
import com.adeptum.questai.reputation.DemolitionWatch;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.reputation.VillageReputationStore;
import com.adeptum.questai.resourcepack.ResourcePackManager;
import com.adeptum.questai.craft.CommissionDesk;
import com.adeptum.questai.craft.CommissionStore;
import com.adeptum.questai.craft.VillageCommissions;
import com.adeptum.questai.craft.Whetstones;
import com.adeptum.questai.teleport.TeleportStoneStore;
import com.adeptum.questai.teleport.VillageTeleportStones;
import com.adeptum.questai.star.StarfallManager;
import com.adeptum.questai.service.QuestGenerationService;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.OpenAiChatClient;
import com.adeptum.questai.villager.VillagerLifecycle;
import com.adeptum.questai.villager.VillagerNamer;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public class Plugin extends JavaPlugin {
	static final String API_KEY_VARIABLE = "QUESTAI_OPENAI_API_KEY";
	/** Earlier releases shipped it in place of a key; old configs keep it. */
	private static final String OLD_KEY_PLACEHOLDER = "YOUR_OPENAI_API_KEY_HERE";

	/** The sub-plugins begun, in order: only these are stopped. */
	private final List<SubPlugin> started = new ArrayList<>();
	/** The stores this class owns, each saving a moment after a change. */
	private final List<Runnable> storeFlushes = new ArrayList<>();

	@Override
	public void onEnable() {
		saveDefaultConfig();
		final FileConfiguration config = getConfig();

		final Optional<String> apiKey = apiKey(config, System.getenv());
		final ModelSettings model = modelSettings(config);
		if (lacksRequiredKey(apiKey, model.baseUrl())) {
			getLogger().severe("OpenAI API key is not set. Put it in openai.api-key"
				+ " in " + new File(getDataFolder(), "config.yml")
				+ " or in the " + API_KEY_VARIABLE + " environment variable.");
			Bukkit.getPluginManager().disablePlugin(this);
			return;
		}

		final ChatClient chatClient = new OpenAiChatClient(apiKey.orElse(null),
			model.baseUrl(), model.name(), model.reasoningEffort(),
			model.timeout(), model.maxRetries());

		final VillagerProfileStore profileStore = new VillagerProfileStore(this);
		storeFlushes.add(profileStore::flush);
		final PluginManager pm = getServer().getPluginManager();

		// Wider than EVENT_RADIUS: the stored centre is wherever the
		// discoverer stood, so a tight radius greets big villages late
		final VillageRegistry registry = new VillageRegistry(this,
			config.getDouble("villages.nameplate.radius", 64.0));
		storeFlushes.add(registry::flush);
		final VillageReputationStore reputationStore =
			new VillageReputationStore(this);
		storeFlushes.add(reputationStore::flush);
		final Standings standings = new Standings(registry, reputationStore);
		final VillageEventManager eventManager =
			new VillageEventManager(this, profileStore, standings);
		final MobForge mobForge = new MobForge(this);
		final VillageWorksStore worksStore = new VillageWorksStore(this);
		storeFlushes.add(worksStore::flush);
		final VillageFortification fortification = new VillageFortification(
			this, registry, worksStore, profileStore, mobForge);
		final TeleportStoneStore teleportStoneStore = new TeleportStoneStore(this);
		storeFlushes.add(teleportStoneStore::flush);
		final VillageTeleportStones teleportStones = new VillageTeleportStones(
			this, registry, teleportStoneStore);
		final CommissionStore commissionStore = new CommissionStore(this);
		storeFlushes.add(commissionStore::flush);
		final CommissionDesk commissionDesk =
			new CommissionDesk(commissionStore, worksStore, standings);
		final VillageCommissions commissions = new VillageCommissions(this,
			commissionStore, commissionDesk, registry, profileStore, mobForge,
			standings);
		// A feature turned off keeps its entry out of the dialogue GUI
		final DialogueFeatures features = new DialogueFeatures(
			fortification.isEnabled() ? new DialogueFeatures.Works(worksStore,
				fortification::canBuild, fortification::donate) : null,
			teleportStones.isEnabled() ? new DialogueFeatures.Stones(registry,
				teleportStones::stoneIssued, teleportStones::grant) : null,
			commissions.isEnabled() ? new DialogueFeatures.Commissions(
				commissionDesk, commissions::order, commissions::collect) : null);
		final QuestSystem quests = QuestSystem.create(this, profileStore,
			standings, eventManager, fortification);
		storeFlushes.add(quests.placed()::flush);
		final CaravanManager caravans = new CaravanManager(this, registry,
			standings, profileStore, mobForge, quests);
		quests.staging().setCaravans(caravans);
		final ConversationManager conversationManager = new ConversationManager(
			this, chatClient, profileStore, new QuestGiving(quests.manager(),
				new QuestGenerationService(this, chatClient, profileStore,
					CaravanDestinations.fromConfig(registry, config)),
				quests.staging()::accept),
			standings, features);
		final VillagerNamer namer =
			new VillagerNamer(this, chatClient, profileStore);
		final VillagerLifecycle villagers = new VillagerLifecycle(this,
			profileStore, namer, entity -> QuestTags.questIdOf(entity) != null);
		final RandomQuestPlugin randomQuestPlugin = new RandomQuestPlugin(this,
			conversationManager, chatClient, profileStore, standings, quests,
			namer);
		final WanderingPeasantPlugin peasantPlugin = new WanderingPeasantPlugin(
			this, conversationManager, chatClient);
		final VillageMerger merger = new VillageMerger(registry, reputationStore,
			worksStore, teleportStoneStore, commissionStore);
		// Registry hygiene, not display: rows that name one settlement twice
		// are collapsed whatever the greeting title is set to, and before any
		// sub-plugin has had a chance to read a ledger under a doomed id
		final int absorbed = merger.sweep();
		if (absorbed > 0) {
			getLogger().info("Took in " + absorbed
				+ " village row(s) that named one settlement twice.");
		}
		final VillageNameplate nameplate = new VillageNameplate(this, chatClient,
			registry, standings, merger);
		final AutoVillagerPlugin autoVillager =
			new AutoVillagerPlugin(this, List.of(eventManager, nameplate));
		// The scanner also feeds the nameplate its village checks, so the
		// on-demand half is wired back in once both exist
		nameplate.setScanner(autoVillager);

		final List<SubPlugin> plugins = List.of(autoVillager, nameplate,
			villagers, randomQuestPlugin, caravans,
			new QuestLogListener(quests.manager()),
			new DialogueWindowListener(this, conversationManager), peasantPlugin,
			new FlyingPigPlugin(this), new RelicListener(profileStore, peasantPlugin),
			mobForge,
			new RatSpawner(this, mobForge, autoVillager), new RatCooking(),
			new StarfallManager(this, mobForge), eventManager, fortification,
			teleportStones, commissions, new Whetstones(),
			new DemolitionWatch(registry, worksStore, standings),
			new ResourcePackManager(this));
		startUp(plugins, started, p -> pm.registerEvents(p, this));
	}

	/**
	 * Registers and starts each sub-plugin in turn, noting each before it
	 * starts, so one that fails midway is still stopped and undoes what it
	 * got done. A failure ends the start-up there, and the server then
	 * disables the plugin: what never began is not stopped.
	 */
	static void startUp(final List<SubPlugin> plugins,
		final List<SubPlugin> started, final Consumer<SubPlugin> register) {

		for (final SubPlugin plugin : plugins) {
			register.accept(plugin);
			started.add(plugin);
			plugin.onEnable();
		}
	}

	/**
	 * The key set in the data-folder config, or the environment variable's
	 * when the config leaves it blank or at the old placeholder, so a server
	 * can keep the key out of its plugin files altogether.
	 */
	static Optional<String> apiKey(final FileConfiguration config,
		final Map<String, String> environment) {

		return Stream.of(config.getString("openai.api-key"),
				environment.get(API_KEY_VARIABLE))
			.filter(Objects::nonNull)
			.map(String::strip)
			.filter(key -> !key.isEmpty() && !OLD_KEY_PLACEHOLDER.equals(key))
			.findFirst();
	}

	/**
	 * OpenAI's own endpoint refuses calls without a key, while a server set
	 * in openai.base-url may not ask for one.
	 */
	static boolean lacksRequiredKey(final Optional<String> apiKey,
		final String baseUrl) {

		return apiKey.isEmpty() && baseUrl == null;
	}

	/**
	 * A player sits in front of an open dialogue for the whole of a call,
	 * so the defaults bound it to seconds rather than the library's minute,
	 * and give it one further go rather than two. Left unbounded, a single
	 * hung request holds the window blank for three minutes before the
	 * fallback line ever shows.
	 */
	static ModelSettings modelSettings(final FileConfiguration config) {
		return new ModelSettings(config.getString("openai.model", "gpt-6-luna"),
			config.getString("openai.reasoning-effort", "none"),
			Duration.ofSeconds(
				Math.max(1L, config.getLong("openai.timeout-seconds", 10))),
			Math.max(0, config.getInt("openai.max-retries", 1)),
			Optional.ofNullable(config.getString("openai.base-url"))
				.map(String::strip)
				.filter(url -> !url.isEmpty())
				.orElse(null));
	}

	record ModelSettings(String name, String reasoningEffort, Duration timeout,
		int maxRetries, String baseUrl) {
	}

	@Override
	public void onDisable() {
		shutDown(started, storeFlushes, getLogger());
	}

	/**
	 * Disables every sub-plugin, then saves every store: last, so whatever a
	 * sub-plugin changed while stopping is written too. Each disable and each
	 * save runs on its own, so one that throws costs no other.
	 */
	static void shutDown(final List<SubPlugin> plugins,
		final List<Runnable> flushes, final Logger logger) {

		for (final SubPlugin plugin : plugins) {
			runLogged(plugin::onDisable, logger,
				"Could not stop " + plugin.getClass().getSimpleName());
		}
		for (final Runnable flush : flushes) {
			runLogged(flush, logger, "Could not save a store on stop");
		}
	}

	private static void runLogged(final Runnable step, final Logger logger,
		final String failure) {

		try {
			step.run();
		} catch (final RuntimeException e) {
			logger.log(Level.SEVERE, failure, e);
		}
	}
}
