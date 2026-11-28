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
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A watchtower raised with its hatch off the ladder is put right once it
 * is loaded, and only once a run; it never loads a chunk to get there.
 */
class WatchtowerHatchRepairTest {

	private static final WorkSchematic TOWER =
		WorkSchematic.load("structures/watchtower.txt");
	private static final int ORIGIN_X = 100;
	private static final int ORIGIN_Y = 64;
	private static final int ORIGIN_Z = 100;

	private ServerMock server;
	private WorldMock world;
	private VillageFortification fortification;
	private Material planks;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		final PluginMock plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("village");
		final VillageWorksStore works = new VillageWorksStore(plugin);
		works.beginBuild("village", new StoredLocation(world.getUID(),
			ORIGIN_X, ORIGIN_Y, ORIGIN_Z), 0);
		works.completeTier("village");
		fortification = new VillageFortification(plugin,
			mock(VillageRegistry.class), works, new VillagerProfileStore(plugin),
			mock(MobForge.class));
		planks = BiomePalette.forBiome(
			world.getBlockAt(ORIGIN_X, ORIGIN_Y, ORIGIN_Z).getBiome())
			.resolve(PaletteRole.PLANKS, null).getMaterial();
		cap();
	}

	@AfterEach
	void tearDown() {
		fortification.onDisable();
		MockBukkit.unmock();
	}

	/** Lays the old layout: the shaft capped, the hatch stranded beside it. */
	private void cap() {
		at(WatchtowerHatch.target(TOWER)).setType(planks);
		at(WatchtowerHatch.stranded(TOWER)).setType(Material.OAK_TRAPDOOR);
	}

	private Block at(final WatchtowerHatch.Cell cell) {
		return world.getBlockAt(ORIGIN_X + cell.x(), ORIGIN_Y + cell.y(),
			ORIGIN_Z + cell.z());
	}

	private boolean capped() {
		return at(WatchtowerHatch.target(TOWER)).getType() == planks;
	}

	private void runWorks() {
		server.getScheduler().performTicks(100);
	}

	@Test
	void aTowerInAnUnloadedChunkWaitsForItsChunkAndLoadsNone() {
		fortification.onEnable();
		runWorks();

		assertTrue(capped());
		assertFalse(world.isChunkLoaded(ORIGIN_X >> 4, ORIGIN_Z >> 4));

		world.loadChunk(ORIGIN_X >> 4, ORIGIN_Z >> 4);
		runWorks();

		assertTrue(Tag.TRAPDOORS.isTagged(
			at(WatchtowerHatch.target(TOWER)).getType()));
		assertEquals(planks, at(WatchtowerHatch.stranded(TOWER)).getType());
	}

	@Test
	void aTowerIsLookedAtOnceARun() {
		world.loadChunk(ORIGIN_X >> 4, ORIGIN_Z >> 4);
		fortification.onEnable();
		runWorks();
		assertFalse(capped());

		cap();
		runWorks();

		assertTrue(capped());
	}
}
