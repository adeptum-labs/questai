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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;

class ChunkAreaTest {

	private WorldMock world;

	@BeforeEach
	void setUp() {
		world = MockBukkit.mock().addSimpleWorld("area");
		world.getChunkAt(0, 0);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	@Test
	void blocksInOneChunkTouchOnlyIt() {
		assertEquals(new ChunkArea(0, 0, 0, 0), ChunkArea.spanning(0, 0, 15, 15));
		assertTrue(ChunkArea.spanning(0, 0, 15, 15).loadedIn(world));
	}

	@Test
	void anAreaReachingIntoAChunkNotLoadedIsNotLoaded() {
		assertFalse(world.isChunkLoaded(1, 0));

		assertFalse(ChunkArea.spanning(0, 0, 16, 15).loadedIn(world));
		assertFalse(ChunkArea.spanning(-1, 0, 15, 15).loadedIn(world));
	}
}
