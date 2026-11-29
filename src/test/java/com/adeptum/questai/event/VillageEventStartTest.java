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

package com.adeptum.questai.event;

import com.adeptum.questai.model.VillageInfo;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Raids and festivals as the village scan starts them. */
class VillageEventStartTest {

	private static final long EARLY_NIGHT = 14_000L;
	private static final long MORNING = 2_000L;
	private static final VillageInfo VILLAGE = new VillageInfo(true, 4, 3, 0);

	/**
	 * Ground raiders can be spawned on: MockBukkit leaves a mob's
	 * removal when far away unimplemented, so what the spawn sets up past
	 * that call is skipped.
	 */
	private static final class RaidWorld extends AsyncChunkWorldMock {

		RaidWorld(final String name) {
			super(name);
		}

		RaidWorld(final String name, final Material ground) {
			super(name, ground);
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

	private ServerMock server;
	private PluginMock plugin;
	private Standings standings;
	private VillagerProfileStore profiles;
	private VillageEventManager events;
	private PlayerMock player;
	private Location centre;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		standings = mock(Standings.class);
		profiles = spy(new VillagerProfileStore(plugin));
		doReturn(true).when(profiles).hasProfile(any());
		events = new VillageEventManager(plugin, profiles, standings, () -> 0.0);
		server.getPluginManager().registerEvents(events, plugin);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Villager villageOn(final WorldMock world, final long time) {
		server.addWorld(world);
		world.setTime(time);
		centre = new Location(world, 0, world.getHighestBlockYAt(0, 0) + 1, 0);
		player = server.addPlayer();
		player.teleport(centre);
		return world.spawn(centre, Villager.class);
	}

	private void scan() {
		events.onVillageCheck(player, centre, VILLAGE);
	}

	private long raidersIn(final World world) {
		return world.getEntitiesByClass(Zombie.class).size();
	}

	@Test
	void aRaidStartsAtNightWithRaidersAndAHorn() {
		villageOn(new RaidWorld("village"), EARLY_NIGHT);

		scan();

		assertTrue(events.raidUnderWay());
		assertTrue(raidersIn(centre.getWorld()) >= 6);
		assertEquals("§4The dead close in on the village!",
			player.nextMessage());
	}

	@Test
	void aRaidWithNowhereForRaidersToStandIsNeverAnnounced() {
		villageOn(new RaidWorld("roofed", Material.OAK_PLANKS), EARLY_NIGHT);

		scan();

		assertFalse(events.raidUnderWay());
		assertNull(player.nextMessage());
	}

	@Test
	void aRaidThatFoundNoGroundLeavesNoCooldown() {
		final WorldMock world =
			new RaidWorld("roofed", Material.OAK_PLANKS);
		villageOn(world, EARLY_NIGHT);
		scan();
		events.tick();
		for (int x = -40; x <= 40; x++) {
			for (int z = -40; z <= 40; z++) {
				world.setType(x, world.getHighestBlockYAt(x, z), z,
					Material.GRASS_BLOCK);
			}
		}

		scan();

		assertTrue(events.raidUnderWay());
	}

	@Test
	void aVillageRaidedLatelyIsNotRaidedAgain() {
		villageOn(new RaidWorld("village"), EARLY_NIGHT);
		scan();
		centre.getWorld().getEntitiesByClass(Zombie.class)
			.forEach(raider -> raider.setHealth(0));
		assertFalse(events.raidUnderWay());

		scan();

		assertFalse(events.raidUnderWay());
	}

	@Test
	void aVillagerLostToARaidAddsToTheBlame() {
		final Villager villager =
			villageOn(new RaidWorld("village"), EARLY_NIGHT);
		scan();

		villager.setHealth(0);
		centre.getWorld().getEntitiesByClass(Zombie.class)
			.forEach(raider -> raider.setHealth(0));

		assertFalse(events.raidUnderWay());
		verify(standings).change(eq(player), any(Location.class),
			eq(Reputation.RAID_FAILED + Reputation.VILLAGER_LOST));
	}

	@Test
	void noRaidStartsByDay() {
		villageOn(new RaidWorld("village"), MORNING);

		scan();

		assertFalse(events.raidUnderWay());
	}

	@Test
	void aFestivalStartsInTheMorningAndBoostsQuestsInTheVillage() {
		final WorldMock world = new RaidWorld("village");
		villageOn(world, MORNING);
		world.spawn(centre, Villager.class);

		scan();

		assertEquals("§6The villagers gather —"
			+ " a festival breaks out in the village!", player.nextMessage());
		assertTrue(events.festivalBoostApplies(centre));
		assertFalse(events.festivalBoostApplies(
			new Location(world, 500, 64, 500)));
	}

	@Test
	void aFestivalNeedsTwoVillagers() {
		villageOn(new RaidWorld("village"), MORNING);

		scan();

		assertNull(player.nextMessage());
		assertFalse(events.festivalBoostApplies(centre));
	}
}
