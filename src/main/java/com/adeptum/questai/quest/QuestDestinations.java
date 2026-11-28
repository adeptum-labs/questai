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
import com.adeptum.questai.utility.SpawnGround;
import java.util.Iterator;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.stream.Stream;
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
	/** Places tried, the chosen one and then others near it: a load each. */
	private static final int PLACES_TRIED = 4;
	private static final int NEARBY_MIN = 64;
	private static final int NEARBY_MAX = 256;
	/** Where in a loaded chunk to look further, spread over it. */
	private static final int[] COLUMNS_IN_CHUNK = {2, 7, 12};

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
	 * spot to place the quest's find at back on it: natural ground with
	 * room above, inside the world border, at the destination or elsewhere
	 * in its chunk, or else at a few places near it. Runs {@code lost}
	 * when none of them has any, out at sea or past the border.
	 */
	public static void settle(final Location destination,
		final Consumer<Location> found, final Runnable lost) {

		final Iterator<Location> places = Stream.concat(Stream.of(destination),
			Stream.generate(() -> near(destination))).iterator();
		GroundSearch.find(places::next, PLACES_TRIED,
			QuestDestinations::groundIn, found, lost);
	}

	private static Location near(final Location destination) {
		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		final double angle = rng.nextDouble(0, 2 * Math.PI);
		final double distance = rng.nextDouble(NEARBY_MIN, NEARBY_MAX);
		return destination.clone().add(distance * Math.cos(angle), 0,
			distance * Math.sin(angle));
	}

	/** Ground at the place, or elsewhere in its chunk, which is loaded. */
	private static Location groundIn(final Location place) {
		final World world = place.getWorld();
		final Location ground = groundAt(world, place.getBlockX(),
			place.getBlockZ());
		if (ground != null) {
			return ground;
		}
		final int chunkX = place.getBlockX() & ~15;
		final int chunkZ = place.getBlockZ() & ~15;
		for (final int dx : COLUMNS_IN_CHUNK) {
			for (final int dz : COLUMNS_IN_CHUNK) {
				final Location other = groundAt(world, chunkX + dx, chunkZ + dz);
				if (other != null) {
					return other;
				}
			}
		}
		return null;
	}

	private static Location groundAt(final World world, final int x,
		final int z) {

		final Location ground = SpawnGround.findSurface(world, x, z);
		return ground != null && world.getWorldBorder().isInside(ground)
			? ground : null;
	}
}
