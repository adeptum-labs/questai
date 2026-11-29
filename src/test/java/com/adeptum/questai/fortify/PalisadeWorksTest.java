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

import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.EnumSet;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** A palisade from the donation that funds it to the ring closing. */
class PalisadeWorksTest {

	private static final int GROUND_Y = AsyncChunkWorldMock.GROUND_Y;
	private static final int BASE_Y = GROUND_Y + 1;
	/** One works tick: every pulse is due at once here. */
	private static final int TICK = 40;

	private LanternServerMock server;
	private AsyncChunkWorldMock world;
	private VillageWorksStore worksStore;
	private VillageFortification fortification;
	private PlayerMock donor;
	private String row;
	private VillageRegistry registry;
	private List<PalisadeRing.RingModule> ring;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new LanternServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		plugin.getConfig().set("villages.fortify.pulse-interval-seconds", 0);
		plugin.getConfig().set("villages.fortify.stage-interval-seconds", 0);
		world = new AsyncChunkWorldMock("village");
		server.addWorld(world);
		for (int x = -5; x <= 5; x++) {
			for (int z = -5; z <= 5; z++) {
				world.loadChunk(x, z);
			}
		}
		final Location centre = new Location(world, 0, BASE_Y, 0);
		registry = new VillageRegistry(plugin, 64.0);
		row = registry.claim(centre, "Ashby").id();
		worksStore = new VillageWorksStore(plugin);
		// Past the watchtower, so the palisade is what is asked for
		worksStore.donate(row, "logs", 1);
		worksStore.completeTier(row);
		final MobForge forge = mock(MobForge.class);
		when(forge.buildGear(any())).thenReturn(new ItemStack(Material.IRON_SWORD));
		fortification = new VillageFortification(plugin, registry, worksStore,
			new VillagerProfileStore(plugin), forge);
		fortification.startWith(EnumSet.allOf(VillageWork.class));
		donor = server.addPlayer();
		donor.teleport(centre);
		ring = PalisadeRing.ring(0, 0);
	}

	@AfterEach
	void tearDown() {
		fortification.onDisable();
		MockBukkit.unmock();
	}

	private void fundPalisade() {
		donor.getInventory().addItem(new ItemStack(Material.OAK_LOG, 192));
		donor.getInventory().addItem(new ItemStack(Material.COBBLESTONE, 64));
		fortification.donate(donor, row);
	}

	private WorkState state() {
		return worksStore.get(row);
	}

	private Material at(final PalisadeRing.RingCell cell, final int y) {
		return world.getBlockAt(cell.x(), y, cell.z()).getType();
	}

	/** Floods the ground under every cell of a ring slot. */
	private void flood(final int index, final Material ground) {
		final PalisadeRing.RingModule slot = ring.get(index);
		for (int i = 0; i < PalisadeRing.length(slot.kind()); i++) {
			final PalisadeRing.RingCell cell = PalisadeRing.cell(slot, i);
			world.getBlockAt(cell.x(), GROUND_Y, cell.z()).setType(ground);
		}
	}

	private void closeTheRing() {
		for (int pulse = 0; pulse < ring.size()
			&& state().getTier() == VillageWork.PALISADE.ordinal(); pulse++) {

			server.getScheduler().performTicks(TICK);
		}
		assertEquals(VillageWork.GATE.ordinal(), state().getTier(),
			"the ring never closed");
	}

	@Test
	void aFundedPalisadeBeginsAndStakesItsRing() {
		fundPalisade();

		assertEquals("§aYou hand over 256 toward a palisade.", donor.nextMessage());
		assertEquals("§6Work begins on a palisade.", donor.nextMessage());
		final PalisadeRing.RingModule gate = ring.get(PalisadeRing.GATE_INDEX);
		assertEquals(Material.OAK_FENCE,
			world.getBlockAt(gate.x(), BASE_Y, gate.z()).getType());
		assertEquals(Material.LANTERN,
			world.getBlockAt(gate.x(), BASE_Y + 1, gate.z()).getType());
	}

	@Test
	void aPalisadeIsRaisedRoundTheVillageItWasFundedFor() {
		registry.claim(new Location(world, 70, BASE_Y, 0), "Brockley");
		donor.teleport(new Location(world, 60, BASE_Y, 0));

		fundPalisade();

		assertEquals(0, state().getSite().x(),
			"the donor standing in the neighbour's claim moves nothing");
	}

	@Test
	void aPulseRaisesBothFrontsFromTheGate() {
		fundPalisade();

		server.getScheduler().performTicks(TICK);

		assertEquals(2, state().getFrontForward());
		assertEquals(2, state().getFrontBackward());
		assertTrue(BuiltBlocks.ringMaterial(at(PalisadeRing.cell(
			ring.get(PalisadeRing.GATE_INDEX), 0), BASE_Y)));
		assertTrue(BuiltBlocks.ringMaterial(at(PalisadeRing.cell(
			ring.get(ring.size() - 1), 0), BASE_Y)));
	}

	@Test
	void groundTheWallCannotStandOnIsSkippedAndTheRunEndsInAPost() {
		flood(1, Material.WATER);
		fundPalisade();

		server.getScheduler().performTicks(2 * TICK);

		assertEquals(List.of(1), state().getRingGaps());
		assertEquals(4, state().getFrontForward(), "the front steps past");
		assertTrue(BuiltBlocks.ringMaterial(
			at(PalisadeRing.cell(ring.get(2), -1), BASE_Y)),
			"the run beyond the gap ends in a post");
	}

	@Test
	void aClosedRingPaysOffOnce() {
		fundPalisade();

		closeTheRing();
		server.getScheduler().performTicks(5 * TICK);

		assertEquals(VillageWork.GATE.ordinal(), state().getTier());
		assertNotNull(state().getBuiltSites()
			.get(VillageWork.PALISADE.ordinal()));
	}

	@Test
	void aGapIsMendedOnceItsGroundWillTakeTheWall() {
		flood(1, Material.WATER);
		fundPalisade();
		closeTheRing();
		assertEquals(List.of(1), state().getRingGaps());

		flood(1, Material.GRASS_BLOCK);
		server.getScheduler().performTicks(TICK);

		assertEquals(List.of(), state().getRingGaps());
		assertTrue(BuiltBlocks.ringMaterial(
			at(PalisadeRing.cell(ring.get(1), 0), BASE_Y)));
	}

	private void fundGate() {
		donor.getInventory().addItem(new ItemStack(Material.STONE_BRICKS, 128));
		donor.getInventory().addItem(new ItemStack(Material.IRON_INGOT, 24));
		donor.getInventory().addItem(new ItemStack(Material.TORCH, 16));
		while (donor.nextMessage() != null) {
			// What the palisade said
		}
		fortification.donate(donor, row);
	}

	@Test
	void theGateCutLeavesSomebodysChestOnTheLineAlone() {
		fundPalisade();
		closeTheRing();
		final PalisadeRing.RingModule gate = ring.get(PalisadeRing.GATE_INDEX);
		// The far end of the cut, on the outer side of the wall line
		world.getBlockAt(gate.x() - 2, BASE_Y + 5, gate.z())
			.setType(Material.CHEST);

		fundGate();

		assertEquals(Material.CHEST,
			world.getBlockAt(gate.x() - 2, BASE_Y + 5, gate.z()).getType());
	}

	@Test
	void theGateIsCutIntoTheStandingWall() {
		fundPalisade();
		closeTheRing();

		fundGate();

		assertEquals("§aYou hand over 168 toward a gate.", donor.nextMessage());
		assertEquals("§6Work begins on a gate.", donor.nextMessage());
		assertEquals(BASE_Y, state().getSite().y());
	}
}
