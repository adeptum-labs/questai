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

/**
 * The straight road of one caravan run, measured on the flat XZ plane:
 * where a point lies along it, where the next step goes and where the
 * ambushes wait. Pure arithmetic, so it can be reasoned about and tested
 * without a server.
 */
public final class CaravanRoute {

	/** How far ahead of the trader each step leads, in blocks. */
	public static final double SPACING = 24;
	/** How close to the destination counts as arrived, in blocks. */
	public static final double ARRIVAL_RADIUS = 16;
	/** Routes shorter than this hold at most one ambush, in blocks. */
	public static final double SHORT_ROUTE = 300;

	private final double startX;
	private final double startZ;
	private final double endX;
	private final double endZ;
	private final int ambushes;

	public CaravanRoute(final double startX, final double startZ,
		final double endX, final double endZ, final int ambushes) {

		this.startX = startX;
		this.startZ = startZ;
		this.endX = endX;
		this.endZ = endZ;
		this.ambushes = ambushes;
	}

	/** How long the road is, in blocks. */
	public double length() {
		return Math.hypot(endX - startX, endZ - startZ);
	}

	/**
	 * How far along the road a point projects, from 0 at the start to 1 at
	 * the end; points before or past the road clamp to its ends.
	 */
	public double fractionDone(final double x, final double z) {
		final double dx = endX - startX;
		final double dz = endZ - startZ;
		final double squared = dx * dx + dz * dz;
		if (squared == 0) {
			return 1;
		}
		final double fraction =
			((x - startX) * dx + (z - startZ) * dz) / squared;
		return Math.max(0, Math.min(1, fraction));
	}

	/**
	 * The point one step further along the road from where a point
	 * projects, never past the end.
	 */
	public double[] nextWaypoint(final double x, final double z) {
		final double fraction =
			Math.min(1, fractionDone(x, z) + SPACING / length());
		return new double[] {
			startX + fraction * (endX - startX),
			startZ + fraction * (endZ - startZ)
		};
	}

	/** True when a point is within the arrival radius of the far end. */
	public boolean arrived(final double x, final double z) {
		return Math.hypot(endX - x, endZ - z) <= ARRIVAL_RADIUS;
	}

	/**
	 * Where along the road the ambushes wait, as fractions: one in the
	 * middle of a short road or a run with a single ambush, two on a long
	 * road, and none when none were asked for.
	 */
	public List<Double> ambushPoints() {
		if (ambushes <= 0) {
			return List.of();
		}
		if (ambushes == 1 || length() < SHORT_ROUTE) {
			return List.of(0.5);
		}
		return List.of(0.35, 0.70);
	}

	/** The same road with a new far end. */
	public CaravanRoute retarget(final double newEndX, final double newEndZ) {
		return new CaravanRoute(startX, startZ, newEndX, newEndZ, ambushes);
	}
}
