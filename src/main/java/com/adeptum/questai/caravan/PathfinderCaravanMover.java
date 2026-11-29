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

import com.adeptum.questai.utility.SpawnGround;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Mob;

/**
 * Moves a caravan with Paper's pathfinder, and hops it only onto ground
 * already loaded: a hop never loads or generates a chunk on the server
 * thread.
 */
public final class PathfinderCaravanMover implements CaravanMover {

	/** A pace an escort on foot keeps up with. */
	private static final double SPEED = 0.8;

	@Override
	public void moveTo(final Mob mob, final double x, final double z) {
		final World world = mob.getWorld();
		final int blockX = (int) Math.floor(x);
		final int blockZ = (int) Math.floor(z);
		if (loaded(world, blockX, blockZ)) {
			mob.getPathfinder().moveTo(new Location(world, blockX + 0.5,
				world.getHighestBlockYAt(blockX, blockZ) + 1.0, blockZ + 0.5),
				SPEED);
		}
	}

	@Override
	public boolean hop(final Mob mob, final double x, final double z) {
		final World world = mob.getWorld();
		final int blockX = (int) Math.floor(x);
		final int blockZ = (int) Math.floor(z);
		if (!loaded(world, blockX, blockZ)) {
			return false;
		}
		final Location ground = SpawnGround.findSurface(world, blockX, blockZ);
		return ground != null && mob.teleport(ground);
	}

	@Override
	public void halt(final Mob mob) {
		mob.getPathfinder().stopPathfinding();
	}

	private static boolean loaded(final World world, final int x, final int z) {
		return world.isChunkLoaded(x >> 4, z >> 4);
	}
}
