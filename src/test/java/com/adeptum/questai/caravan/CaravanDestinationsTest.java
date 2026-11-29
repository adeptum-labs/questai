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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.StoredLocation;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CaravanDestinationsTest {

	private final UUID worldId = UUID.randomUUID();
	private final World world = mock(World.class);
	private final VillageRegistry registry = mock(VillageRegistry.class);
	private final NamedVillage home = village("home", 0, 0);
	private final Location giver = new Location(world, 5, 64, 5);

	@BeforeEach
	void setUp() {
		when(world.getUID()).thenReturn(worldId);
		when(registry.find(giver)).thenReturn(home);
	}

	private NamedVillage village(final String id, final double x,
		final double z) {

		return new NamedVillage(id, new StoredLocation(worldId, x, 64, z),
			id, 0);
	}

	private CaravanDestinations destinations(final boolean enabled) {
		return new CaravanDestinations(registry, enabled, 150, 800,
			new Random(7));
	}

	@Test
	void aVillageWithinReachIsTheDestination() {
		final NamedVillage near = village("near", 300, 0);
		when(registry.all()).thenReturn(List.of(home, near));

		final CaravanDestinations.Run run = destinations(true).pick(giver);

		assertEquals(home, run.origin());
		assertEquals(near, run.destination());
	}

	@Test
	void villagesTooCloseTooFarOrElsewhereAreNoDestination() {
		final NamedVillage close = village("close", 100, 0);
		final NamedVillage far = village("far", 0, 900);
		final NamedVillage other = new NamedVillage("other",
			new StoredLocation(UUID.randomUUID(), 300, 64, 0), "other", 0);
		when(registry.all()).thenReturn(List.of(home, close, far, other));

		assertNull(destinations(true).pick(giver));
	}

	@Test
	void aGiverOutsideAnyNamedVillageSendsNoCaravan() {
		when(registry.all()).thenReturn(List.of(home, village("near", 300, 0)));
		final Location wild = new Location(world, 5000, 64, 5000);

		assertNull(destinations(true).pick(wild));
	}

	@Test
	void theDrawAmongSeveralFollowsTheRandom() {
		final NamedVillage east = village("east", 300, 0);
		final NamedVillage west = village("west", -300, 0);
		when(registry.all()).thenReturn(List.of(home, east, west));

		final NamedVillage first = destinations(true).pick(giver).destination();

		assertEquals(first, destinations(true).pick(giver).destination());
	}

	@Test
	void caravansTurnedOffHaveNoDestination() {
		when(registry.all()).thenReturn(List.of(home, village("near", 300, 0)));

		assertNull(destinations(false).pick(giver));
		assertNull(CaravanDestinations.none().pick(giver));
	}
	@Test
	void theConfigCanTurnCaravansOff() {
		when(registry.all()).thenReturn(List.of(home, village("near", 300, 0)));
		final YamlConfiguration config = new YamlConfiguration();
		config.set("villages.caravan.enabled", false);

		assertNull(CaravanDestinations.fromConfig(registry, config).pick(giver));
		config.set("villages.caravan.enabled", true);
		assertEquals("near", CaravanDestinations.fromConfig(registry, config)
			.pick(giver).destination().id());
	}
}
