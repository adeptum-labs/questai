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
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.QuestSystem;
import com.adeptum.questai.quest.QuestTags;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.service.DeliveryRecipientPicker;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.TickedServerMock;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerLifecycle;
import com.adeptum.questai.villager.VillagerNamer;
import com.adeptum.questai.villager.VillagerProfile;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.VillagerCareerChangeEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.entity.VillagerMock;
import org.mockbukkit.mockbukkit.entity.ZombieVillagerMock;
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

	private TickedServerMock server;
	private PluginMock plugin;
	private WorldMock world;
	private VillagerProfileStore profiles;
	private VillagerLifecycle villagers;
	private RandomQuestPlugin quests;
	private ConversationManager conversations;
	private QuestSystem questSystem;
	/** The model as naming sees it; a test may swap it for its own. */
	private ChatClient model = prompt -> "Edric Stone\ngruff, kind\nBack again?";
	private final AtomicInteger asked = new AtomicInteger();

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new TickedServerMock());
		plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("village");
		start();
	}

	/** Loads the profiles and hooks the quest side up, as on enable. */
	private void start() {
		profiles = new VillagerProfileStore(plugin);
		conversations = mock(ConversationManager.class);
		final Standings standings = mock(Standings.class);
		questSystem = QuestSystem.create(plugin, profiles, standings,
			mock(VillageEventManager.class), mock(VillageFortification.class));
		final ChatClient counted = prompt -> {
			asked.incrementAndGet();
			return model.ask(prompt);
		};
		final VillagerNamer namer = new VillagerNamer(plugin, counted, profiles);
		villagers = new VillagerLifecycle(plugin, profiles, namer,
			entity -> QuestTags.questIdOf(entity) != null);
		quests = new RandomQuestPlugin(plugin, conversations, counted, profiles,
			standings, questSystem, namer);
		server.getPluginManager().registerEvents(villagers, plugin);
		server.getPluginManager().registerEvents(quests, plugin);
	}

	/** Starts both halves, as the plugin does. */
	private void enable() {
		villagers.onEnable();
		quests.onEnable();
	}

	private void disable() {
		villagers.onDisable();
		quests.onDisable();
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

	private void removed(final Entity entity,
		final EntityRemoveEvent.Cause cause) {

		server.getPluginManager().callEvent(new EntityRemoveEvent(entity, cause));
	}

	/** Spawns a villager and lets naming answer and come back. */
	private Villager namedVillager(final Location location) {
		final Villager villager = world.spawn(location, Villager.class);
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));
		assertTrue(profiles.hasProfile(villager.getUniqueId()));
		return villager;
	}

	private void tickUntil(final BooleanSupplier condition) {
		server.tickUntil(condition);
	}

	/** Gives a call nobody expected the ticks to show up in the count. */
	private void settle() {
		server.getScheduler().performTicks(5);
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
	void aVillagerIsAskedToBeNamedOnceWhileItsNameIsComing() {
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		tickUntil(() -> asked.get() == 1);

		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));

		assertEquals(1, asked.get());
		assertEquals("Edric Stone", profiles.getName(villager.getUniqueId()));
	}

	@Test
	void aVillagerTheModelCouldNotNameIsLeftUnnamedAndNotAskedAgainSoon() {
		model = prompt -> {
			throw new IllegalStateException("timed out");
		};
		plugin.getLogger().setUseParentHandlers(false);
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		settle();

		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));
		settle();

		assertEquals(1, asked.get());
		assertFalse(profiles.hasProfile(villager.getUniqueId()));
		assertNull(villager.getCustomName());
	}

	@Test
	void aVillagerTheModelCouldNotNameIsAskedAgainLater() {
		model = prompt -> {
			throw new IllegalStateException("timed out");
		};
		plugin.getLogger().setUseParentHandlers(false);
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		settle();
		model = prompt -> "Edric Stone";

		server.getScheduler().performTicks(VillagerNamer.RETRY_TICKS);
		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));

		assertEquals(2, asked.get());
		assertEquals("§aEdric Stone", villager.getCustomName());
	}

	@Test
	void aVillagerWhoseReplyHoldsNoNameIsLeftUnnamedAndNotAskedAgainSoon() {
		model = prompt -> "§a§l";
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		settle();

		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));
		settle();

		assertEquals(1, asked.get());
		assertFalse(profiles.hasProfile(villager.getUniqueId()));
	}

	/** Leaves a villager unnamed, as an outage would. */
	private Villager unnamedVillager() {
		model = prompt -> {
			throw new IllegalStateException("timed out");
		};
		plugin.getLogger().setUseParentHandlers(false);
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		settle();
		model = prompt -> "Edric Stone";
		return villager;
	}

	@Test
	void aVillagerThatStaysLoadedUnnamedIsAskedAgainOnTheGossipRound() {
		final Villager villager = unnamedVillager();
		enable();

		server.getScheduler().performTicks(12_000L);
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));

		assertEquals(2, asked.get());
		assertEquals("§aEdric Stone", villager.getCustomName());
		disable();
	}

	/** Else the click would trade past the dialogue and its standing. */
	@Test
	void aClickOnAnUnnamedVillagerOpensTheDialogueAndAsksItsNameAgain() {
		enable();
		final Villager villager = unnamedVillager();
		server.getScheduler().performTicks(VillagerNamer.RETRY_TICKS);
		assertEquals(1, asked.get(), "the gossip round came too early to ask");
		final PlayerMock player = server.addPlayer();
		final PlayerInteractEntityEvent click = new PlayerInteractEntityEvent(
			player, villager, EquipmentSlot.HAND);

		server.getPluginManager().callEvent(click);
		assertFalse(profiles.hasProfile(villager.getUniqueId()),
			"named only once the model answers");
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));

		assertTrue(click.isCancelled());
		verify(conversations).startConversation(eq(player),
			eq(villager.getUniqueId()), eq("Villager"), anyString(),
			anyBoolean(), anyBoolean(), any());
		assertEquals(2, asked.get());
		disable();
	}

	@Test
	void onlyAFewNamesAreAskedForAtOnce() {
		final List<Villager> villagers = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			villagers.add(world.spawn(at(i * 2, 0), Villager.class));
		}
		final IntSupplier named = () -> (int) villagers.stream()
			.filter(villager -> profiles.hasProfile(villager.getUniqueId()))
			.count();
		server.getScheduler().performOneTick();
		assertEquals(2, asked.get(), "the rest wait their turn");

		int mostAtOnce = 0;
		for (int tick = 0; tick < 50 && named.getAsInt() < villagers.size();
			tick++) {
			server.getScheduler().performOneTick();
			mostAtOnce = Math.max(mostAtOnce, asked.get() - named.getAsInt());
		}

		assertEquals(5, asked.get());
		assertEquals(2, mostAtOnce);
	}

	/** Unloads the villager and loads it back, as a new entity. */
	private Villager reloaded(final Villager villager) {
		villager.remove();
		final VillagerMock copy =
			new VillagerMock(server, villager.getUniqueId());
		copy.setLocation(villager.getLocation());
		world.addEntity(copy);
		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			copy.getLocation().getChunk(), List.of(copy)));
		return copy;
	}

	@Test
	void aVillagerReloadedWhileWaitingForItsNameIsNamed() {
		world.spawn(at(0, 0), Villager.class);
		world.spawn(at(2, 0), Villager.class);
		final Villager waiting = world.spawn(at(4, 0), Villager.class);

		final Villager loadedAgain = reloaded(waiting);
		tickUntil(() -> profiles.hasProfile(waiting.getUniqueId()));

		assertEquals("§a" + profiles.getName(waiting.getUniqueId()),
			loadedAgain.getCustomName());
	}

	@Test
	void aVillagerReloadedWhileItsNameIsComingTakesIt() {
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		tickUntil(() -> asked.get() == 1);

		final Villager loadedAgain = reloaded(villager);
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));

		assertEquals("§aEdric Stone", loadedAgain.getCustomName());
		assertEquals(1, asked.get());
	}

	@Test
	void aVillagerGoneWhileItsNameIsComingIsNotRegistered() {
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		tickUntil(() -> asked.get() == 1);

		villager.remove();
		settle();

		assertFalse(profiles.hasProfile(villager.getUniqueId()));
	}

	@Test
	void aVillagerNeverNamedIsNamedWhenItsEntitiesLoad() {
		HandlerList.unregisterAll(plugin);
		final Villager villager = world.spawn(at(0, 0), Villager.class);
		start();
		assertFalse(profiles.hasProfile(villager.getUniqueId()));

		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));
		tickUntil(() -> profiles.hasProfile(villager.getUniqueId()));

		assertEquals("Edric Stone", profiles.getName(villager.getUniqueId()));
		assertEquals("§aEdric Stone", villager.getCustomName());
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
	void aVillagerTakingUpACareerIsRememberedInIt() {
		final Villager villager = namedVillager(at(0, 0));

		server.getPluginManager().callEvent(new VillagerCareerChangeEvent(
			villager, Villager.Profession.FARMER,
			VillagerCareerChangeEvent.ChangeReason.EMPLOYED));

		assertEquals("FARMER",
			profiles.get(villager.getUniqueId()).getProfession());
	}

	/** A villager loaded again is sighted, its work with it. */
	@Test
	void aSightingCatchesUpWithAChangedProfession() {
		final Villager villager = namedVillager(at(0, 0));
		villager.setProfession(Villager.Profession.LIBRARIAN);

		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));

		assertEquals("LIBRARIAN",
			profiles.get(villager.getUniqueId()).getProfession());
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
		enable();
		lastSeenLongAgo(villager);

		disable();

		assertJustSeen(villager);
	}

	@Test
	void everyLoadedVillagerIsSeenAtStopThoughTheQuestCleanupThrows() {
		final Villager villager = namedVillager(at(0, 0));
		enable();
		final QuestObjective objective = new QuestObjective();
		objective.setType(QuestObjective.Type.KILL);
		objective.setTarget("ZOMBIE");
		objective.setAmount(3);
		final Quest broken = new Quest();
		broken.setObjective(objective);
		questSystem.manager().assignQuest(server.addPlayer(), broken);
		broken.setObjective(null);
		lastSeenLongAgo(villager);

		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);

		Plugin.shutDown(List.of(villagers, quests), List.of(), quiet);

		assertJustSeen(villager);
	}

	/** So a crash, which runs no stop, loses at most one round of them. */
	@Test
	void everyLoadedVillagerIsSeenOnTheGossipRound() {
		final Villager villager = namedVillager(at(0, 0));
		enable();
		lastSeenLongAgo(villager);

		server.getScheduler().performTicks(12_000L);

		assertJustSeen(villager);
		disable();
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

	/** Such as a region where mobs may not spawn, or an entity limit. */
	@Test
	void aVillagerSpawnAnotherPluginCancelledIsNotNamed() {
		server.getPluginManager().registerEvents(new Listener() {
			@EventHandler(priority = EventPriority.HIGHEST)
			public void onCreatureSpawn(final CreatureSpawnEvent event) {
				event.setCancelled(true);
			}
		}, plugin);

		world.spawn(at(0, 0), Villager.class);
		settle();

		assertEquals(0, asked.get());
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

	/** The server fires the change before it removes the old entity. */
	private void turned(final Entity from, final Entity into,
		final EntityTransformEvent.TransformReason reason) {

		server.getPluginManager().callEvent(
			new EntityTransformEvent(from, List.of(into), reason));
		removed(from, EntityRemoveEvent.Cause.TRANSFORMATION);
	}

	@Test
	void aVillagerZombifiedAndCuredIsStillItself() {
		final Villager villager = namedVillager(at(0, 0));
		final String name = profiles.getName(villager.getUniqueId());
		final ZombieVillager zombie =
			new ZombieVillagerMock(server, UUID.randomUUID());
		final Villager cured = new VillagerMock(server, UUID.randomUUID());

		turned(villager, zombie, EntityTransformEvent.TransformReason.INFECTION);
		assertEquals(name, profiles.getName(zombie.getUniqueId()));
		turned(zombie, cured, EntityTransformEvent.TransformReason.CURED);

		assertEquals(name, profiles.getName(cured.getUniqueId()));
		assertFalse(profiles.hasProfile(villager.getUniqueId()));
		assertFalse(profiles.hasProfile(zombie.getUniqueId()));
	}

	@Test
	void aZombifiedVillagerIsNoLongerLocatedAndIsAgainOnceCured() {
		final Villager villager = namedVillager(at(0, 0));
		final ZombieVillager zombie =
			new ZombieVillagerMock(server, UUID.randomUUID());
		final Villager cured = new VillagerMock(server, UUID.randomUUID());
		cured.teleport(at(8, 8));

		turned(villager, zombie, EntityTransformEvent.TransformReason.INFECTION);
		assertTrue(profiles.locatedVillagers(world.getUID()).isEmpty(),
			"no delivery goes to a zombie");
		turned(zombie, cured, EntityTransformEvent.TransformReason.CURED);

		assertEquals(List.of(cured.getUniqueId()),
			profiles.locatedVillagers(world.getUID()).stream()
				.map(DeliveryRecipientPicker.Candidate::uuid).toList());
	}

	@Test
	void aZombifiedVillagerThatDiesIsForgotten() {
		final Villager villager = namedVillager(at(0, 0));
		final ZombieVillager zombie =
			new ZombieVillagerMock(server, UUID.randomUUID());
		turned(villager, zombie, EntityTransformEvent.TransformReason.INFECTION);

		removed(zombie, EntityRemoveEvent.Cause.DEATH);

		assertFalse(profiles.hasProfile(zombie.getUniqueId()));
	}

	/** The server deletes a copy loaded under a living villager's id. */
	@Test
	void aDiscardedCopyOfALivingVillagerLeavesItsProfile() {
		final Villager villager = namedVillager(at(0, 0));

		removed(new VillagerMock(server, villager.getUniqueId()),
			EntityRemoveEvent.Cause.DISCARD);

		assertTrue(profiles.hasProfile(villager.getUniqueId()));
	}

	@Test
	void aVillagerOnlyUnloadedKeepsItsProfile() {
		final Villager villager = namedVillager(at(0, 0));

		removed(villager, EntityRemoveEvent.Cause.UNLOAD);

		assertTrue(profiles.hasProfile(villager.getUniqueId()));
	}
}
