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

import com.adeptum.questai.utility.GroundSearch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Where a quest leads. A destination is chosen when the quest is offered,
 * as a column only, since most offers are never taken up and it may lie
 * in a chunk no one has generated yet; its ground is settled once the
 * quest is accepted, without loading anything on the server thread.
 */
public final class QuestDestinations {

	private static final double MIN_RADIUS = 500;
	private static final double MAX_RADIUS = 15_000;

	private QuestDestinations() {
	}

	/**
	 * A column 500 to 15 000 blocks from spawn, the distance drawn evenly
	 * on a log scale so that near and far destinations are alike common.
	 * Its height is the world's sea level until the ground is settled.
	 */
	public static Location choose(final World world) {
		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		final Location spawn = world.getSpawnLocation();
		final double radius = Math.exp(
			rng.nextDouble(Math.log(MIN_RADIUS), Math.log(MAX_RADIUS)));
		final double theta = rng.nextDouble(0, 2 * Math.PI);
		final int x = (int) Math.floor(spawn.getX() + radius * Math.cos(theta));
		final int z = (int) Math.floor(spawn.getZ() + radius * Math.sin(theta));
		return new Location(world, x + 0.5, world.getSeaLevel(), z + 0.5);
	}

	/**
	 * Loads the destination's ground off the server thread and hands the
	 * spot to place the quest's find at back on it, or runs {@code lost}
	 * when there is none to be had.
	 */
	public static void settle(final Location destination,
		final Consumer<Location> found, final Runnable lost) {

		GroundSearch.find(() -> destination, 1,
			QuestDestinations::onTopOf, found, lost);
	}

	private static Location onTopOf(final Location column) {
		final World world = column.getWorld();
		final int x = column.getBlockX();
		final int z = column.getBlockZ();
		return new Location(world, x + 0.5,
			world.getHighestBlockYAt(x, z) + 1.0, z + 0.5);
	}
}
