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

package com.adeptum.questai.teleport;

import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;

/** The census finds every stone the live world will admit to. */
class TeleportStoneCensusTest {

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
	void anEmptyWorldHoldsNoStone() {
		assertEquals(Map.of(), TeleportStoneCensus.found());
	}

	@Test
	void findsAStoneInAPlayerInventory() {
		final PlayerMock player = server.addPlayer();
		player.getInventory()
			.addItem(VillageTeleportStone.create("world_10_20", "Harrowdale", 120));

		assertEquals(Map.of("world_10_20", player.getUniqueId()),
			TeleportStoneCensus.found());
	}

	@Test
	void findsAStoneInAnEnderChest() {
		final PlayerMock player = server.addPlayer();
		player.getEnderChest()
			.addItem(VillageTeleportStone.create("world_10_20", "Harrowdale", 120));

		assertEquals(Map.of("world_10_20", player.getUniqueId()),
			TeleportStoneCensus.carriedBy(player));
	}

	@Test
	void findsADroppedStoneInALoadedChunk() {
		final WorldMock world = server.addSimpleWorld("drop-test");
		world.dropItem(new Location(world, 0, 64, 0),
			VillageTeleportStone.create("world_10_20", "Harrowdale", 120));

		final Map<String, UUID> found = TeleportStoneCensus.found();
		assertTrue(found.containsKey("world_10_20"));
		assertNull(found.get("world_10_20"), "nobody carries a dropped stone");
	}
}
