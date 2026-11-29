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

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One caravan run from village to village. A step lets the trader walk on
 * while the player escorts it, stops it while the escort is far, holds it
 * during an ambush and spurs it on when it has stood still too long. The
 * run knows nothing of Bukkit: {@link CaravanWorld} is all it sees.
 */
public final class Caravan {

	/** How close the escort must be for the caravan to keep walking. */
	public static final double FOLLOW_RADIUS = 24;
	/** How far the escort may stray before the caravan stops. */
	public static final double WAIT_RADIUS = 48;
	/** How long the caravan may stand still before it hops on. */
	public static final long STALL_MILLIS = 10_000;
	/** How long an ambush holds the caravan before it breaks off. */
	public static final long AMBUSH_MILLIS = 90_000;
	/** How much progress counts as movement, in blocks. */
	public static final double STALL_PROGRESS = 0.5;

	/** What the caravan is doing between steps. */
	public enum Phase {TRAVELLING, HALTED, AMBUSHED, ARRIVED, FAILED}

	/** What a step found the caravan doing. */
	public enum Outcome {MOVING, WAITING, FIGHTING, ARRIVED, FAILED}

	private final Set<Integer> triggeredAmbushes = new HashSet<>();

	private CaravanRoute route;
	private Phase phase = Phase.TRAVELLING;
	private long lastProgressMillis;
	private double progressMark;
	private long ambushStart;
	private int percent;
	private int llamasAtArrival;

	public Caravan(final CaravanRoute route, final long startMillis) {
		this.route = route;
		this.lastProgressMillis = startMillis;
	}

	/**
	 * Advances the run to the given moment and tells what it is doing now.
	 * The world is asked to move, stop or spur the trader, and to raise an
	 * ambush; once arrived or failed, the run stays so.
	 */
	public Outcome step(final long now, final CaravanWorld world) {
		if (phase == Phase.ARRIVED || phase == Phase.FAILED) {
			return phase == Phase.ARRIVED ? Outcome.ARRIVED : Outcome.FAILED;
		}
		if (!world.traderAlive()) {
			phase = Phase.FAILED;
			world.halt();
			return Outcome.FAILED;
		}

		final double x = world.traderX();
		final double z = world.traderZ();
		final double fraction = route.fractionDone(x, z);
		percent = (int) Math.round(fraction * 100);

		if (route.arrived(x, z)) {
			phase = Phase.ARRIVED;
			world.halt();
			llamasAtArrival = world.llamasAlive();
			return Outcome.ARRIVED;
		}

		final Phase before = phase;
		if (phase == Phase.AMBUSHED) {
			if (now - ambushStart < AMBUSH_MILLIS && world.ambushersAlive() > 0) {
				world.halt();
				return Outcome.FIGHTING;
			}
			phase = Phase.TRAVELLING;
		}

		final double distance = world.escortDistance();
		if (distance > WAIT_RADIUS) {
			phase = Phase.HALTED;
			world.halt();
			return Outcome.WAITING;
		}
		if (phase == Phase.HALTED && distance > FOLLOW_RADIUS) {
			return Outcome.WAITING;
		}
		if (before == Phase.HALTED || before == Phase.AMBUSHED) {
			markProgress(now, fraction);
		}
		phase = Phase.TRAVELLING;

		final List<Double> ambushPoints = route.ambushPoints();
		for (int i = 0; i < ambushPoints.size(); i++) {
			if (ambushPoints.get(i) <= fraction && triggeredAmbushes.add(i)) {
				phase = Phase.AMBUSHED;
				ambushStart = now;
				world.spawnAmbush();
				world.halt();
				return Outcome.FIGHTING;
			}
		}

		final double progress = fraction * route.length();
		if (progress - progressMark >= STALL_PROGRESS) {
			markProgress(now, fraction);
		} else if (now - lastProgressMillis >= STALL_MILLIS) {
			final double[] waypoint = route.nextWaypoint(x, z);
			world.hop(waypoint[0], waypoint[1]);
			markProgress(now, fraction);
		}

		final double[] waypoint = route.nextWaypoint(x, z);
		world.moveTo(waypoint[0], waypoint[1]);
		return Outcome.MOVING;
	}

	/** Sends the caravan to a new destination, keeping its past ambushes. */
	public void retarget(final double endX, final double endZ) {
		route = route.retarget(endX, endZ);
		// Progress is measured in blocks of the road it replaced
		progressMark = 0;
	}

	public Phase phase() {
		return phase;
	}

	/** How far along the road the trader stood at the last step, 0 to 100. */
	public int progressPercent() {
		return percent;
	}

	/** How many llamas were alive on arrival; zero before it. */
	public int llamasAtArrival() {
		return llamasAtArrival;
	}

	public CaravanRoute route() {
		return route;
	}

	private void markProgress(final long now, final double fraction) {
		progressMark = fraction * route.length();
		lastProgressMillis = now;
	}
}
