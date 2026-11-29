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
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.bukkit.Location;
import org.bukkit.entity.Drowned;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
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
	private VillagerProfileStore profiles;
	private VillageEventManager events;
	private Zombie raider;
	private PlayerMock defender;
	private Location centre;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		final PluginMock plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("village");
		standings = mock(Standings.class);
		profiles = spy(new VillagerProfileStore(plugin));
		events = new VillageEventManager(plugin, profiles, standings);
		server.getPluginManager().registerEvents(events, plugin);

		centre = new Location(world, 0, 64, 0);
		raider = world.spawn(centre.clone().add(30, 0, 0), Zombie.class);
		trackRaidOf(Set.of(raider));
		defender = server.addPlayer();
		defender.teleport(centre);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private void trackRaidOf(final Set<Zombie> raiders) {
		events.track(new RaidState(VillageKey.from(world.getUID(), 0, 0),
			StoredLocation.from(centre),
			System.currentTimeMillis() + VillageEvents.RAID_WINDOW_MILLIS,
			raiders.stream().map(Zombie::getUniqueId)
				.collect(Collectors.toUnmodifiableSet())));
	}

	private void gone(final Zombie zombie, final EntityRemoveEvent.Cause cause) {
		server.getPluginManager().callEvent(new EntityRemoveEvent(zombie, cause));
		zombie.remove();
		events.tick();
	}

	private void raiderGone(final EntityRemoveEvent.Cause cause) {
		gone(raider, cause);
	}

	@Test
	void aRaidWhoseRaidersAllUnloadedUnslainIsCalledOffWithoutPay() {
		raiderGone(EntityRemoveEvent.Cause.UNLOAD);

		assertFalse(events.raidUnderWay());
		verify(standings, never()).change(any(Player.class), any(Location.class),
			anyInt());
	}

	@Test
	void aRaiderSlainAfterAnotherUnloadedDefendsTheVillage() {
		final Zombie slain = world.spawn(centre.clone().add(-30, 0, 0),
			Zombie.class);
		trackRaidOf(Set.of(raider, slain));

		gone(raider, EntityRemoveEvent.Cause.UNLOAD);
		assertTrue(events.raidUnderWay());
		slain.setHealth(0);

		assertFalse(events.raidUnderWay());
		verify(standings).change(eq(defender), any(Location.class),
			eq(Reputation.RAID_DEFENDED));
		assertEquals(
			"\u00a7aThe raid is broken! The villagers will remember this.",
			defender.nextMessage());
		verify(profiles).recordWitnessed(anyCollection(),
			eq(List.of(defender.getUniqueId())),
			eq(MemoryEvent.Type.DEFENDED_VILLAGE), anyString());
	}

	@Test
	void aRaidEndingWithNoDefenderNearIsCalledOffWithoutBlame() {
		defender.teleport(new Location(world, 500, 64, 500));

		raiderGone(EntityRemoveEvent.Cause.UNLOAD);

		assertFalse(events.raidUnderWay());
		verify(standings, never()).change(any(Player.class), any(Location.class),
			anyInt());
	}

	@Test
	void aRaiderTurnedDrownedIsStillToBeSlain() {
		final Drowned drowned = world.spawn(raider.getLocation(), Drowned.class);
		server.getPluginManager().callEvent(new EntityTransformEvent(raider,
			List.of(drowned), EntityTransformEvent.TransformReason.DROWNED));
		raiderGone(EntityRemoveEvent.Cause.TRANSFORMATION);
		assertTrue(events.raidUnderWay());

		drowned.setHealth(0);

		assertFalse(events.raidUnderWay());
		verify(standings).change(eq(defender), any(Location.class),
			eq(Reputation.RAID_DEFENDED));
	}

	@Test
	void aRaiderWhoseDeathWasCancelledStillRaids() {
		final EntityDeathEvent death = new EntityDeathEvent(raider,
			DamageSource.builder(DamageType.GENERIC).build(), List.of());
		death.setCancelled(true);

		server.getPluginManager().callEvent(death);

		assertTrue(events.raidUnderWay());
	}

	@Test
	void aRaiderThatFledFailsTheRaid() {
		raiderGone(EntityRemoveEvent.Cause.DESPAWN);

		assertFalse(events.raidUnderWay());
		verify(standings).change(eq(defender), any(Location.class), anyInt());
	}
}
