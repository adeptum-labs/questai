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

package com.adeptum.questai.quest;

import org.bukkit.Location;
import org.bukkit.WorldBorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;

class QuestDestinationsTest {

	private WorldMock world;

	@BeforeEach
	void setUp() {
		final ServerMock server = MockBukkit.mock();
		world = server.addSimpleWorld("quest");
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	/** One past it could never be placed, and went cold once taken on. */
	@Test
	void aDestinationIsChosenInsideTheWorldBorder() {
		final WorldBorder border = world.getWorldBorder();
		border.setCenter(world.getSpawnLocation());
		border.setSize(2_000);

		for (int quest = 0; quest < 500; quest++) {
			final Location destination = QuestDestinations.choose(world);
			assertTrue(border.isInside(destination), destination::toString);
		}
	}

	@Test
	void aDestinationIsChosenInsideABorderCentredAwayFromSpawn() {
		final WorldBorder border = world.getWorldBorder();
		border.setCenter(new Location(world, 5_000, 64, -3_000));
		border.setSize(2_000);

		for (int quest = 0; quest < 500; quest++) {
			final Location destination = QuestDestinations.choose(world);
			assertTrue(border.isInside(destination), destination::toString);
		}
	}

	/** Narrower than the margin kept inside it: its centre is all there is. */
	@Test
	void aDestinationIsChosenInsideATinyBorder() {
		final WorldBorder border = world.getWorldBorder();
		border.setCenter(world.getSpawnLocation());
		border.setSize(40);

		for (int quest = 0; quest < 100; quest++) {
			final Location destination = QuestDestinations.choose(world);
			assertTrue(border.isInside(destination), destination::toString);
		}
	}

	@Test
	void aDestinationIsAsFarFromSpawnAsTheBorderAllows() {
		world.getWorldBorder().setCenter(world.getSpawnLocation());
		world.getWorldBorder().setSize(2_000);

		for (int quest = 0; quest < 500; quest++) {
			assertTrue(QuestDestinations.choose(world)
				.distance(world.getSpawnLocation()) > 400);
		}
	}
}
