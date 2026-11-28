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

package com.adeptum.questai.utility;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class NearbyTest {

	private ServerMock server;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	@Test
	void playersCountsOnlyThoseInsideTheRadiusOfTheSameWorld() {
		final World world = server.addSimpleWorld("village");
		final World elsewhere = server.addSimpleWorld("elsewhere");
		final PlayerMock inside = server.addPlayer();
		inside.teleport(new Location(world, 30, 64, 0));
		final PlayerMock onTheEdge = server.addPlayer();
		onTheEdge.teleport(new Location(world, 0, 64, 48));
		final PlayerMock outside = server.addPlayer();
		outside.teleport(new Location(world, 49, 64, 0));
		final PlayerMock otherWorld = server.addPlayer();
		otherWorld.teleport(new Location(elsewhere, 0, 64, 0));

		final List<Player> near = Nearby.players(new Location(world, 0, 64, 0), 48);

		assertEquals(List.of(inside, onTheEdge), near);
	}

	@Test
	void villagersFindsOnlyVillagersInsideTheRadius() {
		final World world = server.addSimpleWorld("village");
		final Villager close = world.spawn(new Location(world, 10, 64, 0),
			Villager.class);
		world.spawn(new Location(world, 60, 64, 0), Villager.class);
		world.spawn(new Location(world, 5, 64, 0), Cow.class);

		assertEquals(List.of(close),
			Nearby.villagers(new Location(world, 0, 64, 0), 48));
	}

	@Test
	void villagersFindsOnlyVillagersWithinSixteenBlocksInHeight() {
		final World world = server.addSimpleWorld("village");
		final Villager above = world.spawn(new Location(world, 0, 78, 0),
			Villager.class);
		final Villager below = world.spawn(new Location(world, 0, 50, 0),
			Villager.class);
		world.spawn(new Location(world, 0, 84, 0), Villager.class);
		world.spawn(new Location(world, 0, 44, 0), Villager.class);

		assertEquals(Set.of(above, below), Set.copyOf(
			Nearby.villagers(new Location(world, 0, 64, 0), 48)));
	}
}
