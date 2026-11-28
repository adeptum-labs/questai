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

import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A raid as its raiders leave it: slain, fled, or carried off unloaded. */
class VillageEventManagerTest {

	private ServerMock server;
	private WorldMock world;
	private Standings standings;
	private VillageEventManager events;
	private Map<VillageKey, RaidState> raids;
	private Zombie raider;
	private Player defender;

	@BeforeEach
	void setUp() throws ReflectiveOperationException {
		server = MockBukkit.mock();
		final PluginMock plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("village");
		standings = mock(Standings.class);
		events = new VillageEventManager(plugin, new VillagerProfileStore(plugin),
			standings);
		server.getPluginManager().registerEvents(events, plugin);
		final Field field = VillageEventManager.class.getDeclaredField("raids");
		field.setAccessible(true);
		@SuppressWarnings("unchecked")
		final Map<VillageKey, RaidState> held =
			(Map<VillageKey, RaidState>) field.get(events);
		raids = held;

		final Location centre = new Location(world, 0, 64, 0);
		raider = world.spawn(centre.clone().add(30, 0, 0), Zombie.class);
		final VillageKey key = VillageKey.from(world.getUID(), 0, 0);
		raids.put(key, new RaidState(key, StoredLocation.from(centre),
			System.currentTimeMillis() + VillageEvents.RAID_WINDOW_MILLIS,
			Set.of(raider.getUniqueId())));
		defender = server.addPlayer();
		defender.teleport(centre);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private void raiderGone(final EntityRemoveEvent.Cause cause) {
		server.getPluginManager().callEvent(new EntityRemoveEvent(raider, cause));
		raider.remove();
		events.tick();
	}

	@Test
	void aRaiderCarriedOffWithItsChunkLeavesTheRaidToItsDefenders() {
		raiderGone(EntityRemoveEvent.Cause.UNLOAD);

		assertTrue(raids.isEmpty());
		verify(standings).change(eq(defender), any(Location.class),
			eq(Reputation.RAID_DEFENDED));
	}

	@Test
	void aRaidEndingWithNoDefenderNearIsCalledOffWithoutBlame() {
		defender.teleport(new Location(world, 500, 64, 500));

		raiderGone(EntityRemoveEvent.Cause.UNLOAD);

		assertTrue(raids.isEmpty());
		verify(standings, never()).change(any(Player.class), any(Location.class),
			anyInt());
	}

	@Test
	void aRaiderThatFledFailsTheRaid() {
		raiderGone(EntityRemoveEvent.Cause.DESPAWN);

		assertTrue(raids.isEmpty());
		verify(standings).change(eq(defender), any(Location.class), anyInt());
	}
}
