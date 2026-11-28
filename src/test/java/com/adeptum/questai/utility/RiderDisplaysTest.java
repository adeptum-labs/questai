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

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Pig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;

class RiderDisplaysTest {

	private WorldMock world;
	private final List<Entity> carried = new ArrayList<>();
	private final RiderDisplays riders = new RiderDisplays(
		entity -> "rider".equals(entity.getCustomName()),
		entity -> entity instanceof Pig);

	@BeforeEach
	void setUp() {
		world = MockBukkit.mock().addSimpleWorld("sky");
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private ItemDisplay display(final String name) {
		final ItemDisplay display = world.spawn(
			new Location(world, 0, 80, 0), ItemDisplay.class);
		display.setCustomName(name);
		return display;
	}

	private ItemDisplay ridingAPig() {
		final Pig pig = world.spawn(new Location(world, 0, 80, 0), Pig.class);
		final ItemDisplay rider = display("rider");
		pig.addPassenger(rider);
		riders.track(rider);
		return rider;
	}

	private void pass() {
		riders.forEachRiding((rider, carrier) -> carried.add(carrier));
	}

	@Test
	void aRiderIsHandedOverWithItsCarrier() {
		final ItemDisplay rider = ridingAPig();

		pass();

		assertEquals(List.of(rider.getVehicle()), carried);
	}

	/** It outlives the mob it rode, and would hang in the air for good. */
	@Test
	void aRiderWhoseCarrierIsGoneIsRemoved() {
		final ItemDisplay rider = ridingAPig();
		rider.getVehicle().remove();

		pass();

		assertTrue(carried.isEmpty());
		assertFalse(rider.isValid());
		assertEquals(0, riders.size());
	}

	@Test
	void strayRidersAreClearedWithoutAnyHandedOver() {
		final ItemDisplay stray = ridingAPig();
		final ItemDisplay kept = ridingAPig();
		stray.getVehicle().remove();

		riders.clearStrays();

		assertFalse(stray.isValid());
		assertTrue(kept.isValid());
		assertEquals(1, riders.size());
	}

	@Test
	void aRiderUnloadedIsLetGo() {
		final ItemDisplay rider = ridingAPig();
		rider.remove();

		pass();

		assertTrue(carried.isEmpty());
		assertEquals(0, riders.size());
	}

	@Test
	void onlyRidersAreTakenUpAsEntitiesLoad() {
		riders.admit(List.of(display("rider"), display("sign")));

		assertEquals(1, riders.size());
	}
}
