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

package com.adeptum.questai.fortify;

import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.adeptum.questai.villager.StoredLocation;
import java.util.List;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

/** Where the gate is hung on a palisade that already stands. */
class WorkSitingTest {

	private static final int BASE_Y = AsyncChunkWorldMock.GROUND_Y + 1;

	private AsyncChunkWorldMock world;
	private WorkState state;
	private List<PalisadeRing.RingModule> ring;

	@BeforeEach
	void setUp() {
		MockBukkit.mock().addWorld(world = new AsyncChunkWorldMock("village"));
		state = new WorkState();
		state.getBuiltSites().put(VillageWork.PALISADE.ordinal(),
			new WorkState.BuiltSite(
				new StoredLocation(world.getUID(), 0, BASE_Y, 0), 0));
		ring = PalisadeRing.ring(0, 0);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	/** Stands the wall in a slot, its lowest course sunk in the ground. */
	private void wallIn(final int index) {
		final PalisadeRing.RingModule slot =
			ring.get(Math.floorMod(index, ring.size()));
		for (int i = 0; i < PalisadeRing.length(slot.kind()); i++) {
			final PalisadeRing.RingCell cell = PalisadeRing.cell(slot, i);
			for (int y = BASE_Y - 1; y <= BASE_Y + 3; y++) {
				world.getBlockAt(cell.x(), y, cell.z()).setType(Material.OAK_LOG);
			}
		}
	}

	@Test
	void noGateIsSitedBeforeThePalisadeStands() {
		assertNull(WorkSiting.gateSite(world, new WorkState()));
	}

	@Test
	void theGateGoesInTheGateSlotOfOpenGround() {
		final WorkSiting.GateSite gate = WorkSiting.gateSite(world, state);

		assertEquals(ring.get(PalisadeRing.GATE_INDEX), gate.slot());
		assertEquals(BASE_Y, gate.site().baseY());
	}

	@Test
	void theGateIsHungInTheWallStandingAcrossItsSlot() {
		for (int offset = -4; offset <= 4; offset++) {
			wallIn(PalisadeRing.GATE_INDEX + offset);
		}

		final WorkSiting.GateSite gate = WorkSiting.gateSite(world, state);

		assertNotNull(gate);
		assertEquals(ring.get(PalisadeRing.GATE_INDEX), gate.slot());
		assertEquals(BASE_Y, gate.site().baseY());
	}

	@Test
	void theGateMovesAlongPastASlotOverWater() {
		final PalisadeRing.RingModule gateSlot = ring.get(PalisadeRing.GATE_INDEX);
		world.getBlockAt(gateSlot.x(), AsyncChunkWorldMock.GROUND_Y,
			gateSlot.z()).setType(Material.WATER);

		final WorkSiting.GateSite gate = WorkSiting.gateSite(world, state);

		assertEquals(ring.get(PalisadeRing.GATE_INDEX + 1), gate.slot());
	}
}
