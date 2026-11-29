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

package com.adeptum.questai.caravan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.PlacedEntityStore;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.quest.QuestProgress;
import com.adeptum.questai.quest.QuestSystem;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.VillagerProfileStore;
import com.gmail.nossr50.api.ExperienceAPI;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;
import org.mockbukkit.mockbukkit.map.MapViewMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockito.MockedStatic;

/**
 * A caravan out in a flat world: it appears behind its escort, walks the
 * road while they keep up, pays out on arrival and fades away, and is
 * taken off the road whenever its quest ends another way.
 */
class CaravanManagerTest {

	private ServerMock server;
	private PluginMock plugin;
	private AsyncChunkWorldMock world;
	private VillageRegistry registry;
	private NamedVillage home;
	private NamedVillage away;
	private Standings standings;
	private VillagerProfileStore profiles;
	private QuestSystem quests;
	private CaravanManager caravans;
	private PlayerMock player;
	private MobForge forge;
	private MockedStatic<ExperienceAPI> xp;

	/** Walks a mob straight to where it is sent: no pathfinder here. */
	private static final class TeleportingMover implements CaravanMover {
		@Override
		public void moveTo(final Mob mob, final double x, final double z) {
			mob.teleport(new Location(mob.getWorld(), x,
				AsyncChunkWorldMock.GROUND_Y + 1, z));
		}

		@Override
		public boolean hop(final Mob mob, final double x, final double z) {
			moveTo(mob, x, z);
			return true;
		}

		@Override
		public void halt(final Mob mob) {
			// Teleported mobs stand still between steps anyway
		}
	}

	/**
	 * A flat world MockBukkit can spawn the caravan and its raiders in: it
	 * leaves a mob's removal when far away and a zombie's burning in the day
	 * unimplemented, so what a spawn sets up past those calls is skipped.
	 */
	private static final class RoadWorld extends AsyncChunkWorldMock {

		RoadWorld() {
			super("road");
		}

		@Override
		public <T extends Entity> T spawn(final Location location,
			final Class<T> type, final Consumer<? super T> function,
			final CreatureSpawnEvent.SpawnReason reason,
			final boolean randomizeData, final boolean preSpawn) {

			if (function == null) {
				return super.spawn(location, type, null, reason, randomizeData,
					preSpawn);
			}
			return super.spawn(location, type, entity -> {
				try {
					function.accept(entity);
				} catch (final UnimplementedOperationException e) {
					// Set up as far as MockBukkit goes
				}
			}, reason, randomizeData, preSpawn);
		}
	}

	/** The mock server cannot centre a map or have it track a position. */
	private static final class MapStandInServer extends ServerMock {
		private int maps;

		@Override
		public MapViewMock createMap(final World world) {
			return new MapViewMock(world, ++maps) {
				@Override
				public void setTrackingPosition(final boolean tracking) {
					// What the map shows is of no interest here
				}

				@Override
				public void setCenterX(final int x) {
					// What the map shows is of no interest here
				}

				@Override
				public void setCenterZ(final int z) {
					// What the map shows is of no interest here
				}
			};
		}
	}

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new MapStandInServer());
		plugin = MockBukkit.createMockPlugin();
		world = new RoadWorld();
		server.addWorld(world);
		xp = mockStatic(ExperienceAPI.class);
		registry = new VillageRegistry(plugin, 64);
		home = registry.claim(new Location(world, 0, 64, 0), "Oakmere");
		away = registry.claim(new Location(world, 200, 64, 0), "Stonebrook");
		standings = mock(Standings.class);
		profiles = mock(VillagerProfileStore.class);
		quests = QuestSystem.create(plugin, profiles, standings,
			mock(VillageEventManager.class), mock(VillageFortification.class));
		player = server.addPlayer();
		player.teleport(new Location(world, 0, 64, 0));
	}

	@AfterEach
	void tearDown() {
		if (caravans != null) {
			caravans.onDisable();
		}
		xp.close();
		MockBukkit.unmock();
	}

	private void startCaravans(final int ambushes) {
		plugin.getConfig().set("villages.caravan.ambushes", ambushes);
		forge = mock(MobForge.class);
		caravans = new CaravanManager(plugin, registry, standings, profiles,
			forge, quests, new TeleportingMover(), new Random(3));
		server.getPluginManager().registerEvents(caravans, plugin);
		quests.staging().setCaravans(caravans);
		caravans.onEnable();
	}

	private Quest takeEscort() {
		final QuestObjective objective = new QuestObjective();
		objective.setType(QuestObjective.Type.ESCORT);
		objective.setTarget(away.name());
		objective.setAmount(100);
		final Quest quest = new Quest();
		quest.setTitle("The road to Stonebrook");
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quest.setVillagerUuid(UUID.randomUUID());
		quest.setOriginVillageId(home.id());
		quest.setDestinationVillageId(away.id());
		quest.setDestination(away.centre().toLocation());
		quest.setChainStep(1);
		quest.setChainLength(3);
		quests.manager().assignQuest(player, quest);
		quests.staging().accept(player, quest);
		return quest;
	}

	private QuestManager manager() {
		return quests.manager();
	}

	/** One caravan step: the manager ticks once a second. */
	private void step() {
		server.getScheduler().performTicks(20);
	}

	private WanderingTrader trader() {
		final List<WanderingTrader> traders =
			world.getEntitiesByClass(WanderingTrader.class).stream()
				.filter(t -> !t.isDead()).toList();
		return traders.isEmpty() ? null : traders.getFirst();
	}

	private List<Llama> llamas() {
		return world.getEntitiesByClass(Llama.class).stream()
			.filter(l -> !l.isDead()).toList();
	}

	/** Steps with the escort at the trader's side until the quest is over. */
	private void escortUntilOver(final Quest quest) {
		for (int i = 0; i < 60
			&& manager().findQuest(player, quest.getId()) != null; i++) {
			final WanderingTrader trader = trader();
			if (trader != null) {
				player.teleport(trader.getLocation());
			}
			step();
		}
	}

	@Test
	void anAcceptedEscortBringsACaravanUpBehindTheEscort() {
		startCaravans(0);
		takeEscort();

		final WanderingTrader trader = trader();
		assertNotNull(trader);
		final double distance = trader.getLocation().distance(player.getLocation());
		assertTrue(distance >= 17 && distance <= 25, "at " + distance);
		assertTrue(trader.getLocation().toVector()
			.subtract(player.getLocation().toVector())
			.dot(player.getLocation().getDirection()) < 0);
		assertFalse(trader.isPersistent());
		assertEquals(2, llamas().size());
		llamas().forEach(llama -> {
			assertEquals(trader, llama.getLeashHolder());
			assertTrue(llama.isCarryingChest());
			assertNotNull(llama.getInventory().getDecor());
		});
		assertTrue(Component.text("Oakmere caravan").content()
			.equals(((net.kyori.adventure.text.TextComponent)
				trader.customName()).content()));
		assertTrue(player.getInventory().contains(org.bukkit.Material.FILLED_MAP));
	}

	@Test
	void theCaravanJoinsItsEscortAndSetsOut() {
		startCaravans(0);
		final Quest quest = takeEscort();

		step();
		step();

		assertTrue(caravans.onTheRoad(quest.getId()));
	}

	@Test
	void anEscortedCaravanArrivesAndPaysBothVillages() {
		startCaravans(0);
		final Quest quest = takeEscort();

		escortUntilOver(quest);

		assertTrue(manager().getActiveQuests(player).isEmpty());
		final int deed = Reputation.CARAVAN_ARRIVED + 2 * Reputation.CARAVAN_LLAMA;
		verify(standings).change(player, home, deed);
		verify(standings).change(player, away, deed);
		verify(profiles).recordWitnessed(any(), eq(List.of(player.getUniqueId())),
			eq(MemoryEvent.Type.CARAVAN_ESCORTED), anyString());
		xp.verify(() -> ExperienceAPI.addXP(eq(player), anyString(), anyInt(),
			anyString()));
		assertFalse(world.getEntitiesByClass(Item.class).isEmpty());
	}

	@Test
	void anArrivedCaravanLingersThenFadesAway() {
		startCaravans(0);
		escortUntilOver(takeEscort());
		final WanderingTrader trader = trader();
		assertNotNull(trader);

		for (int i = 0; i < 29; i++) {
			step();
		}
		assertTrue(trader.isValid());
		for (int i = 0; i < 4; i++) {
			step();
		}

		assertFalse(trader.isValid());
		assertTrue(llamas().isEmpty());
		assertEquals(0, caravans.caravansOut());
	}

	@Test
	void theRoadShowsOnTheBossBarAsAShareOfTheWay() {
		startCaravans(0);
		final Quest quest = takeEscort();

		for (int i = 0; i < 5; i++) {
			player.teleport(trader().getLocation());
			step();
		}

		final QuestProgress progress = manager().findQuest(player, quest.getId());
		assertTrue(progress.getCurrent() > 0 && progress.getCurrent() < 100);
		assertTrue(progress.getObjectiveBossBar().getTitle().endsWith("%"));
	}

	@Test
	void aCaravanLeftBehindWaitsForItsEscort() {
		startCaravans(0);
		final Quest quest = takeEscort();
		step();
		step();
		player.teleport(new Location(world, -60, 64, 0));
		final Location before = trader().getLocation();

		step();

		assertEquals(before, trader().getLocation());
		assertEquals(Component.text("The caravan waits for you.").content(),
			((net.kyori.adventure.text.TextComponent) player.nextActionBar())
				.content());
		assertTrue(caravans.onTheRoad(quest.getId()));
	}

	@Test
	void anAmbushHoldsTheCaravanUntilItsRaidersFall() {
		startCaravans(1);
		final Quest quest = takeEscort();
		List<Zombie> raiders = List.of();
		for (int i = 0; i < 30 && raiders.isEmpty(); i++) {
			player.teleport(trader().getLocation());
			step();
			raiders = world.getEntitiesByClass(Zombie.class).stream().toList();
		}
		assertTrue(raiders.size() >= 3, "raiders " + raiders.size());
		final Location held = trader().getLocation();
		step();
		assertEquals(held, trader().getLocation());

		raiders.forEach(raider -> raider.setHealth(0));
		step();

		assertFalse(held.equals(trader().getLocation()));
		assertTrue(caravans.onTheRoad(quest.getId()));
	}

	@Test
	void anAmbushAtNightIsLedByOneOfTheForgedDead() {
		world.setTime(14_000L);
		startCaravans(1);
		takeEscort();

		for (int i = 0; i < 30
			&& world.getEntitiesByClass(Zombie.class).isEmpty(); i++) {
			player.teleport(trader().getLocation());
			step();
		}

		verify(forge, atLeastOnce()).forge(any(Zombie.class), any());
	}

	@Test
	void aFallenTraderFailsTheQuestAndBreaksTheChain() {
		startCaravans(0);
		final Quest quest = takeEscort();
		step();
		step();

		trader().setHealth(0);
		step();

		assertTrue(manager().getActiveQuests(player).isEmpty());
		verify(standings).change(player, home, Reputation.CARAVAN_LOST);
		verify(profiles).clearChain(quest.getVillagerUuid(), player.getUniqueId());
		for (int i = 0; i < 8; i++) {
			step();
		}
		assertTrue(llamas().isEmpty());
		assertEquals(0, caravans.caravansOut());
	}

	@Test
	void leavingTheServerTakesTheCaravanAndKeepsTheChain() {
		startCaravans(0);
		takeEscort();
		step();

		server.getPluginManager().callEvent(new PlayerQuitEvent(player,
			Component.empty(), PlayerQuitEvent.QuitReason.DISCONNECTED));
		manager().leaveAllQuests(player);

		assertTrue(trader() == null && llamas().isEmpty());
		assertEquals(0, caravans.caravansOut());
		verify(profiles, never()).clearChain(any(), any());
	}

	@Test
	void aStopTakesEveryCaravanAndKeepsTheChain() {
		startCaravans(0);
		takeEscort();
		step();

		manager().cleanupAllQuests();
		caravans.onDisable();

		assertTrue(trader() == null && llamas().isEmpty());
		verify(profiles, never()).clearChain(any(), any());
	}

	@Test
	void aCrashSweepRemovesTheCaravan() {
		startCaravans(0);
		takeEscort();
		quests.placed().flush();

		assertEquals(3, new PlacedEntityStore(plugin).sweepOrphans());

		assertTrue(trader() == null && llamas().isEmpty());
	}

	@Test
	void aDestinationMergedAwayIsFollowedToItsSurvivor() {
		startCaravans(0);
		final Quest quest = takeEscort();
		final NamedVillage survivor =
			registry.claim(new Location(world, 0, 64, 300), "Ashford");
		registry.absorb(away.id(), survivor.id());

		step();

		assertEquals(survivor.id(), quest.getDestinationVillageId());
		assertEquals("Ashford", quest.getObjective().getTarget());
	}

	@Test
	void noOneTradesWithTheCaravanOrTakesItsLlamas() {
		startCaravans(0);
		takeEscort();
		final PlayerInteractEntityEvent trade =
			new PlayerInteractEntityEvent(player, trader());
		final PlayerUnleashEntityEvent unleash =
			new PlayerUnleashEntityEvent(llamas().getFirst(), player);

		server.getPluginManager().callEvent(trade);
		server.getPluginManager().callEvent(unleash);

		assertTrue(trade.isCancelled());
		assertTrue(unleash.isCancelled());
	}
}
