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
import java.util.function.Function;
import java.util.stream.Stream;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.plugin.Plugin;

/**
 * Where a quest leads. A destination is chosen when the quest is offered,
 * as a column only, since most offers are never taken up and it may lie
 * in a chunk no one has generated yet; its ground is settled once the
 * quest is accepted, without loading anything on the server thread.
 */
public final class QuestDestinations {

	private static final double MIN_RADIUS = 500;
	private static final double MAX_RADIUS = 15_000;
	/** Draws before a column past the border is pulled inside it. */
	private static final int DRAWS = 8;
	/** How far inside the border a pulled-in column stands. */
	private static final double BORDER_MARGIN = 32;
	/**
	 * Places tried after the chosen one, a load each: some near it, then,
	 * should it lie out at sea, some chosen afresh.
	 */
	private static final int NEAR_PLACES = 2;
	private static final int FRESH_PLACES = 3;
	private static final int NEARBY_MIN = 64;
	private static final int NEARBY_MAX = 256;
	/** Where in a loaded chunk to look further, spread over it. */
	private static final int[] COLUMNS_IN_CHUNK = {2, 7, 12};

	private QuestDestinations() {
	}

	/**
	 * A column 500 to 15 000 blocks from spawn, the distance drawn evenly
	 * on a log scale so that near and far destinations are alike common,
	 * and inside the world border. Its height is the world's sea level
	 * until the ground is settled.
	 */
	public static Location choose(final World world) {
		final WorldBorder border = world.getWorldBorder();
		Location place = drawn(world);
		for (int draw = 1; draw < DRAWS && !border.isInside(place); draw++) {
			place = drawn(world);
		}
		return insideBorder(place);
	}

	private static Location drawn(final World world) {
		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		final Location spawn = world.getSpawnLocation();
		final double radius = Math.exp(
			rng.nextDouble(Math.log(MIN_RADIUS), Math.log(MAX_RADIUS)));
		final double theta = rng.nextDouble(0, 2 * Math.PI);
		return column(world, spawn.getX() + radius * Math.cos(theta),
			spawn.getZ() + radius * Math.sin(theta));
	}

	private static Location column(final World world, final double x,
		final double z) {

		return new Location(world, Math.floor(x) + 0.5, world.getSeaLevel(),
			Math.floor(z) + 0.5);
	}

	/** The place, or the nearest column just inside the border to it. */
	private static Location insideBorder(final Location place) {
		final WorldBorder border = place.getWorld().getWorldBorder();
		if (border.isInside(place)) {
			return place;
		}
		final Location centre = border.getCenter();
		final double reach = Math.max(0, border.getSize() / 2 - BORDER_MARGIN);
		return column(place.getWorld(),
			Math.clamp(place.getX(), centre.getX() - reach, centre.getX() + reach),
			Math.clamp(place.getZ(), centre.getZ() - reach, centre.getZ() + reach));
	}

	/**
	 * Loads the destination's ground off the server thread and hands the
	 * spot to place the quest's find at back on it: natural ground with
	 * room above, inside the world border, at the destination or elsewhere
	 * in its chunk, or else at a few places near it, or else at a few
	 * chosen afresh. Runs {@code lost} when none of them has any.
	 */
	public static void settle(final Plugin plugin, final Location destination,
		final Consumer<Location> found, final Runnable lost) {

		final World world = destination.getWorld();
		final Iterator<Location> places = Stream.of(Stream.of(destination),
			Stream.generate(() -> near(destination)).limit(NEAR_PLACES),
			Stream.generate(() -> choose(world)).limit(FRESH_PLACES))
			.flatMap(Function.identity()).iterator();
		GroundSearch.find(plugin, places::next, 1 + NEAR_PLACES + FRESH_PLACES,
			QuestDestinations::groundIn, found, lost);
	}

	private static Location near(final Location destination) {
		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		final double angle = rng.nextDouble(0, 2 * Math.PI);
		final double distance = rng.nextDouble(NEARBY_MIN, NEARBY_MAX);
		return insideBorder(destination.clone().add(distance * Math.cos(angle),
			0, distance * Math.sin(angle)));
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
