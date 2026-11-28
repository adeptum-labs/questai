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

import com.adeptum.questai.dialogue.ConversationManager;
import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.service.QuestGenerationService;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfile;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.VillagerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A named villager's life as the quest side sees it: named once it
 * spawns, sighted wherever it turns up, and forgotten only once it is gone
 * for good, and never before the rest of the plugin has heard of its death.
 */
class VillagerLifecycleTest {

	private static final long FORTY_DAYS_MILLIS = 40L * 24 * 60 * 60 * 1000;

	private ServerMock server;
	private PluginMock plugin;
	private WorldMock world;
	private VillagerProfileStore profiles;
	private RandomQuestPlugin quests;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("village");
		start();
	}

	/** Loads the profiles and hooks the quest side up, as on enable. */
	private void start() {
		profiles = new VillagerProfileStore(plugin);
		final VillageEventManager events =
			new VillageEventManager(plugin, profiles, mock(Standings.class));
		quests = new RandomQuestPlugin(plugin,
			mock(ConversationManager.class), mock(QuestGenerationService.class),
			prompt -> "Edric Stone\ngruff, kind\nBack again?", profiles,
			events, null);
		// In the order the plugin registers them
		server.getPluginManager().registerEvents(quests, plugin);
		server.getPluginManager().registerEvents(events, plugin);
	}

	private void restart() {
		HandlerList.unregisterAll(plugin);
		start();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Location at(final double x, final double z) {
		return new Location(world, x, 64, z);
	}

	private void removed(final Villager villager,
		final EntityRemoveEvent.Cause cause) {

		server.getPluginManager().callEvent(new EntityRemoveEvent(villager, cause));
	}

	/** Spawns a villager and lets naming answer and come back. */
	private Villager namedVillager(final Location location) {
		final Villager villager = world.spawn(location, Villager.class);
		server.getScheduler().performOneTick();
		server.getScheduler().waitAsyncTasksFinished();
		server.getScheduler().performOneTick();
		assertTrue(profiles.hasProfile(villager.getUniqueId()));
		return villager;
	}

	/** Makes the villager look last seen long ago, and somewhere else. */
	private void lastSeenLongAgo(final Villager villager) {
		final VillagerProfile profile = profiles.get(villager.getUniqueId());
		profile.setLocation(null);
		profile.setSeen(System.currentTimeMillis() - FORTY_DAYS_MILLIS);
	}

	private void assertJustSeen(final Villager villager) {
		final VillagerProfile profile = profiles.get(villager.getUniqueId());
		assertEquals(StoredLocation.from(villager.getLocation()),
			profile.getLocation());
		assertTrue(profile.getSeen() > System.currentTimeMillis() - 60_000L);
	}

	@Test
	void aVillagerNamedIsSeenWhereItStands() {
		assertJustSeen(namedVillager(at(10, 20)));
	}

	@Test
	void aVillagerIsSeenWhenItsEntitiesLoad() {
		final Villager villager = namedVillager(at(0, 0));
		lastSeenLongAgo(villager);

		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));

		assertJustSeen(villager);
	}

	@Test
	void aVillagerIsSeenWhenItsEntitiesUnload() {
		final Villager villager = namedVillager(at(0, 0));
		lastSeenLongAgo(villager);

		server.getPluginManager().callEvent(new EntitiesUnloadEvent(
			villager.getLocation().getChunk(), List.of(villager)));

		assertJustSeen(villager);
	}

	/** One whose chunk never unloaded would otherwise look long vanished. */
	@Test
	void everyLoadedVillagerIsSeenAtStop() {
		final Villager villager = namedVillager(at(0, 0));
		quests.onEnable();
		lastSeenLongAgo(villager);

		quests.onDisable();

		assertJustSeen(villager);
	}

	/**
	 * Raids, which only blame a death on their defenders while the dead
	 * villager still has its profile, listen at the default priority and
	 * are registered after the quest side, as the probe here is.
	 */
	@Test
	void everyDeathHandlerStillFindsTheDeadVillagersProfile() {
		final Villager villager = namedVillager(at(0, 0));
		final List<Boolean> profiledAtDeath = new ArrayList<>();
		server.getPluginManager().registerEvents(new Listener() {
			@EventHandler
			public void onEntityDeath(final EntityDeathEvent event) {
				profiledAtDeath.add(profiles.hasProfile(villager.getUniqueId()));
			}
		}, plugin);

		villager.setHealth(0);
		removed(villager, EntityRemoveEvent.Cause.DEATH);

		assertEquals(List.of(true), profiledAtDeath);
		assertFalse(profiles.hasProfile(villager.getUniqueId()),
			"the dead are forgotten once their body is gone");
	}

	/** Zombified or struck into a witch, removed by a plugin, or discarded. */
	@Test
	void aVillagerGoneForGoodIsForgotten() {
		for (final EntityRemoveEvent.Cause cause : List.of(
			EntityRemoveEvent.Cause.DEATH, EntityRemoveEvent.Cause.DESPAWN,
			EntityRemoveEvent.Cause.OUT_OF_WORLD,
			EntityRemoveEvent.Cause.TRANSFORMATION,
			EntityRemoveEvent.Cause.PLUGIN, EntityRemoveEvent.Cause.DISCARD)) {

			final Villager villager = namedVillager(at(0, 0));
			removed(villager, cause);
			assertFalse(profiles.hasProfile(villager.getUniqueId()),
				cause + " leaves no villager to remember");
		}
	}

	@Test
	void aDeadVillagerWhoseProfileCouldNotBeReadIsForgotten()
		throws IOException {

		final Villager villager = new VillagerMock(server, UUID.randomUUID());
		final String row = "villagers." + villager.getUniqueId();
		final File saved = new File(plugin.getDataFolder(),
			"villager-profiles.yml");
		saved.getParentFile().mkdirs();
		Files.writeString(saved.toPath(), "villagers:\n  "
			+ villager.getUniqueId() + ":\n    traits: [kind]\n");
		restart();

		removed(villager, EntityRemoveEvent.Cause.DEATH);
		profiles.flush();

		assertFalse(YamlConfiguration.loadConfiguration(saved).contains(row));
	}

	@Test
	void aVillagerOnlyUnloadedKeepsItsProfile() {
		final Villager villager = namedVillager(at(0, 0));

		removed(villager, EntityRemoveEvent.Cause.UNLOAD);

		assertTrue(profiles.hasProfile(villager.getUniqueId()));
	}

	@Test
	void aDeathThatDoesNotGoAheadKeepsTheProfile() {
		final Villager villager = namedVillager(at(0, 0));
		server.getPluginManager().registerEvents(new Listener() {
			@EventHandler
			public void onEntityDeath(final EntityDeathEvent event) {
				event.setCancelled(true);
			}
		}, plugin);

		villager.setHealth(0);

		assertTrue(profiles.hasProfile(villager.getUniqueId()));
	}
}
