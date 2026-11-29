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

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CaravanTest {

	private static final long START = 1_000L;

	private static CaravanRoute longRoute() {
		return new CaravanRoute(0, 0, 1000, 0, 2);
	}

	@Test
	void aFollowedCaravanWalksTheRoad() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();

		assertEquals(Caravan.Outcome.MOVING, caravan.step(START, world));
		assertEquals(Caravan.Phase.TRAVELLING, caravan.phase());
		assertEquals(1, world.moves.size());
		assertArrayEquals(new double[] {24, 0}, world.moves.get(0));
	}

	@Test
	void aDistantEscortHaltsTheCaravanAndOnlyACloseFollowResumesIt() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.escortDistance = Caravan.WAIT_RADIUS + 1;

		assertEquals(Caravan.Outcome.WAITING, caravan.step(START, world));
		assertEquals(Caravan.Phase.HALTED, caravan.phase());
		assertEquals(1, world.halts);
		assertTrue(world.moves.isEmpty());

		world.escortDistance = Caravan.FOLLOW_RADIUS + 1;
		assertEquals(Caravan.Outcome.WAITING, caravan.step(START, world));
		assertEquals(Caravan.Phase.HALTED, caravan.phase());
		assertTrue(world.moves.isEmpty());

		world.escortDistance = Caravan.FOLLOW_RADIUS;
		assertEquals(Caravan.Outcome.MOVING, caravan.step(START, world));
		assertEquals(Caravan.Phase.TRAVELLING, caravan.phase());
		assertEquals(1, world.moves.size());
	}

	@Test
	void anAmbushHoldsUntilItsFightersAreGoneAndTriggersOnlyOnce() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.traderX = 400;

		assertEquals(Caravan.Outcome.FIGHTING, caravan.step(START, world));
		assertEquals(Caravan.Phase.AMBUSHED, caravan.phase());
		assertEquals(1, world.ambushesSpawned);

		assertEquals(Caravan.Outcome.FIGHTING,
			caravan.step(START + 1_000, world));
		assertTrue(world.moves.isEmpty());

		world.ambushersAlive = 0;
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 2_000, world));
		assertEquals(Caravan.Phase.TRAVELLING, caravan.phase());

		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 3_000, world));
		assertEquals(1, world.ambushesSpawned);

		world.traderX = 750;
		assertEquals(Caravan.Outcome.FIGHTING,
			caravan.step(START + 4_000, world));
		assertEquals(2, world.ambushesSpawned);
	}

	@Test
	void anAmbushLiftsAfterNinetySeconds() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.traderX = 400;

		assertEquals(Caravan.Outcome.FIGHTING, caravan.step(START, world));
		assertEquals(Caravan.Outcome.FIGHTING,
			caravan.step(START + Caravan.AMBUSH_MILLIS - 1, world));
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + Caravan.AMBUSH_MILLIS, world));

		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + Caravan.AMBUSH_MILLIS + 1_000, world));
		assertTrue(world.hops.isEmpty());
	}

	@Test
	void aStalledCaravanHopsAhead() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();

		assertEquals(Caravan.Outcome.MOVING, caravan.step(START, world));
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 5_000, world));
		assertTrue(world.hops.isEmpty());

		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + Caravan.STALL_MILLIS, world));
		assertEquals(1, world.hops.size());
		assertArrayEquals(new double[] {24, 0}, world.hops.get(0));
	}

	@Test
	void waitingForTheEscortIsNotAStall() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.escortDistance = Caravan.WAIT_RADIUS + 1;

		caravan.step(START, world);
		caravan.step(START + 2 * Caravan.STALL_MILLIS, world);
		assertEquals(Caravan.Outcome.WAITING,
			caravan.step(START + 3 * Caravan.STALL_MILLIS, world));

		assertTrue(world.hops.isEmpty());
	}

	@Test
	void fightingAnAmbushIsNotAStall() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.traderX = 400;

		assertEquals(Caravan.Outcome.FIGHTING, caravan.step(START, world));
		assertEquals(Caravan.Outcome.FIGHTING,
			caravan.step(START + 2 * Caravan.STALL_MILLIS, world));

		assertTrue(world.hops.isEmpty());
	}

	@Test
	void resumingAfterAHaltRestartsTheStallClock() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.escortDistance = Caravan.WAIT_RADIUS + 1;
		caravan.step(START, world);

		world.escortDistance = 0;
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 2 * Caravan.STALL_MILLIS, world));
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 2 * Caravan.STALL_MILLIS + 1_000, world));

		assertTrue(world.hops.isEmpty());
	}

	@Test
	void aDeadTraderFailsTheCaravanForGood() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.traderAlive = false;

		assertEquals(Caravan.Outcome.FAILED, caravan.step(START, world));
		assertEquals(Caravan.Phase.FAILED, caravan.phase());
		assertEquals(1, world.halts);

		world.traderAlive = true;
		assertEquals(Caravan.Outcome.FAILED,
			caravan.step(START + 1, world));
		assertEquals(Caravan.Phase.FAILED, caravan.phase());
		assertTrue(world.moves.isEmpty());
	}

	@Test
	void arrivalRecordsTheLlamasStillAlive() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.traderX = 1000;
		world.llamasAlive = 2;

		assertEquals(Caravan.Outcome.ARRIVED, caravan.step(START, world));
		assertEquals(Caravan.Phase.ARRIVED, caravan.phase());
		assertEquals(2, caravan.llamasAtArrival());
		assertEquals(100, caravan.progressPercent());
		assertEquals(1, world.halts);

		world.llamasAlive = 1;
		assertEquals(Caravan.Outcome.ARRIVED,
			caravan.step(START + 1, world));
		assertEquals(2, caravan.llamasAtArrival());
		assertTrue(world.moves.isEmpty());
	}

	@Test
	void progressPercentFollowsTheTraderAlongTheRoad() {
		final Caravan caravan =
			new Caravan(new CaravanRoute(0, 0, 1000, 0, 0), START);
		final FakeWorld world = new FakeWorld();
		world.traderX = 500;

		assertEquals(Caravan.Outcome.MOVING, caravan.step(START, world));
		assertEquals(50, caravan.progressPercent());
	}

	@Test
	void retargetKeepsTriggeredAmbushes() {
		final Caravan caravan = new Caravan(longRoute(), START);
		final FakeWorld world = new FakeWorld();
		world.traderX = 400;
		assertEquals(Caravan.Outcome.FIGHTING, caravan.step(START, world));

		world.ambushersAlive = 0;
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 1_000, world));

		caravan.retarget(2000, 0);
		world.traderX = 800;
		assertEquals(Caravan.Outcome.MOVING,
			caravan.step(START + 2_000, world));
		assertEquals(1, world.ambushesSpawned);

		world.traderX = 1_500;
		assertEquals(Caravan.Outcome.FIGHTING,
			caravan.step(START + 3_000, world));
		assertEquals(2, world.ambushesSpawned);
	}

	/** A stand-in world that only records what the caravan asks of it. */
	private static final class FakeWorld implements CaravanWorld {
		private boolean traderAlive = true;
		private int llamasAlive;
		private double escortDistance;
		private double traderX;
		private double traderZ;
		private int ambushersAlive;
		private final List<double[]> moves = new ArrayList<>();
		private final List<double[]> hops = new ArrayList<>();
		private int halts;
		private int ambushesSpawned;

		@Override
		public boolean traderAlive() {
			return traderAlive;
		}

		@Override
		public int llamasAlive() {
			return llamasAlive;
		}

		@Override
		public double escortDistance() {
			return escortDistance;
		}

		@Override
		public double traderX() {
			return traderX;
		}

		@Override
		public double traderZ() {
			return traderZ;
		}

		@Override
		public int ambushersAlive() {
			return ambushersAlive;
		}

		@Override
		public void moveTo(final double x, final double z) {
			moves.add(new double[] {x, z});
		}

		@Override
		public void hop(final double x, final double z) {
			hops.add(new double[] {x, z});
		}

		@Override
		public void halt() {
			halts++;
		}

		@Override
		public void spawnAmbush() {
			ambushesSpawned++;
			ambushersAlive = 1;
		}
	}
}
