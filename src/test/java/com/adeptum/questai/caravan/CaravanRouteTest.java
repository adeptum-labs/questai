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

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CaravanRouteTest {

	@Test
	void lengthMeasuresTheRoadInBlocks() {
		assertEquals(100, new CaravanRoute(0, 0, 60, 80, 0).length(), 1e-9);
	}

	@Test
	void fractionDoneProjectsOntoTheRoadAndClampsToItsEnds() {
		final CaravanRoute route = new CaravanRoute(0, 0, 100, 0, 0);

		assertEquals(0, route.fractionDone(0, 0), 1e-9);
		assertEquals(0.5, route.fractionDone(50, 0), 1e-9);
		assertEquals(1, route.fractionDone(100, 0), 1e-9);
		assertEquals(0, route.fractionDone(-30, 20), 1e-9);
		assertEquals(1, route.fractionDone(130, -20), 1e-9);
		assertEquals(0.5, route.fractionDone(50, 30), 1e-9);
	}

	@Test
	void nextWaypointStepsTwentyFourBlocksAndStopsAtTheEnd() {
		final CaravanRoute route = new CaravanRoute(0, 0, 100, 0, 0);

		assertArrayEquals(new double[] {24, 0}, route.nextWaypoint(0, 0));
		assertArrayEquals(new double[] {74, 0}, route.nextWaypoint(50, 0));
		assertArrayEquals(new double[] {100, 0}, route.nextWaypoint(90, 0));
		assertArrayEquals(new double[] {74, 0}, route.nextWaypoint(50, 20));
	}

	@Test
	void arrivedWithinSixteenBlocksOfTheEnd() {
		final CaravanRoute route = new CaravanRoute(0, 0, 100, 0, 0);

		assertTrue(route.arrived(84, 0));
		assertTrue(route.arrived(100, 12));
		assertFalse(route.arrived(83, 0));
		assertFalse(route.arrived(100, 17));
	}

	@Test
	void ambushPointsFollowTheRoadLengthAndAmbushCount() {
		assertEquals(List.of(), new CaravanRoute(0, 0, 1000, 0, 0)
			.ambushPoints());
		assertEquals(List.of(), new CaravanRoute(0, 0, 1000, 0, -1)
			.ambushPoints());
		assertEquals(List.of(0.5), new CaravanRoute(0, 0, 1000, 0, 1)
			.ambushPoints());
		assertEquals(List.of(0.35, 0.70), new CaravanRoute(0, 0, 1000, 0, 2)
			.ambushPoints());
		assertEquals(List.of(0.5), new CaravanRoute(0, 0, 200, 0, 2)
			.ambushPoints());
	}

	@Test
	void retargetKeepsTheStartAndAmbushCount() {
		final CaravanRoute route = new CaravanRoute(0, 0, 100, 0, 2);
		final CaravanRoute moved = route.retarget(0, 80);

		assertEquals(0, moved.fractionDone(0, 0), 1e-9);
		assertEquals(0.5, moved.fractionDone(0, 40), 1e-9);
		assertTrue(moved.arrived(0, 80));
		assertEquals(route.ambushPoints(), moved.ambushPoints());
	}
}
