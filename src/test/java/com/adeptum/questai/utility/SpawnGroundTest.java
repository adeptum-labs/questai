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

import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

class SpawnGroundTest {

	private static final int FEET_Y = AsyncChunkWorldMock.GROUND_Y + 1;

	private AsyncChunkWorldMock world;

	@BeforeEach
	void setUp() {
		MockBukkit.mock();
		world = new AsyncChunkWorldMock("ground");
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	@Test
	void aMobStandsOnClearGround() {
		assertEquals(new Location(world, 0.5, FEET_Y, 0.5),
			SpawnGround.findNear(world, 0, FEET_Y, 0));
	}

	@Test
	void noMobStandsWhereItWouldBeTrappedFrozenOrBurnt() {
		for (final Material harmful : List.of(Material.POWDER_SNOW,
			Material.COBWEB, Material.SWEET_BERRY_BUSH, Material.FIRE,
			Material.SOUL_FIRE, Material.LAVA, Material.WITHER_ROSE)) {

			world.getBlockAt(0, FEET_Y + 1, 0).setType(harmful);

			final Location spot = SpawnGround.findNear(world, 0, FEET_Y, 0);

			assertTrue(spot == null || spot.getBlockY() > FEET_Y + 1,
				"no room in " + harmful);
		}
	}
}
