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

import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Finds somewhere a mob can actually stand. The motion-blocking heightmap
 * counts leaves, water surfaces and player-built roofs as the top block,
 * so placing a mob one above it drops raiders into tree canopies and onto
 * rooftops; this checks that the ground is natural and that the mob has
 * room to occupy before handing back a location.
 */
public final class SpawnGround {

	/** Blocks of clear air a default-sized mob needs above the ground. */
	private static final int HEADROOM = 2;

	/** How far up and down to look when hugging an already-placed mob. */
	private static final int SEARCH = 4;

	/** Blocks a mob walks into but is trapped, frozen or burnt in. */
	private static final Set<Material> HARMFUL = Set.of(Material.POWDER_SNOW,
		Material.COBWEB, Material.SWEET_BERRY_BUSH, Material.FIRE,
		Material.SOUL_FIRE, Material.LAVA, Material.WITHER_ROSE);

	private SpawnGround() {
	}

	/**
	 * A standing spot near this height, or null when the column offers no
	 * floor within the search band. Used to place companions beside a mob
	 * that is already somewhere specific: unlike {@link #findSurface} it
	 * stays at the given depth, so mates of a mob in a cave are not lifted
	 * to the roof of the world.
	 */
	public static Location findNear(final World world, final int x,
		final int y, final int z) {

		for (int dy = 0; dy <= SEARCH; dy++) {
			if (standable(world, x, y - dy, z)) {
				return new Location(world, x + 0.5, y - dy, z + 0.5);
			}
			if (dy > 0 && standable(world, x, y + dy, z)) {
				return new Location(world, x + 0.5, y + dy, z + 0.5);
			}
		}
		return null;
	}

	/** True when a mob standing with its feet here has floor and room. */
	private static boolean standable(final World world, final int x,
		final int y, final int z) {

		if (y <= world.getMinHeight() || y + HEADROOM > world.getMaxHeight()
			|| world.getBlockAt(x, y - 1, z).isPassable()) {
			return false;
		}
		for (int step = 0; step < HEADROOM; step++) {
			if (!roomIn(world.getBlockAt(x, y + step, z))) {
				return false;
			}
		}
		return true;
	}

	private static boolean roomIn(final Block block) {
		return block.isPassable() && !HARMFUL.contains(block.getType());
	}

	/**
	 * The standing spot above the surface at these coordinates, or null
	 * when the column offers no natural ground with room above it. Getting
	 * the chunk loads it, generating it if need be, on the server thread:
	 * for spots near a player, where it is loaded already, or one loaded
	 * asynchronously beforehand.
	 */
	public static Location findSurface(final World world, final int x,
		final int z) {

		world.getChunkAt(x >> 4, z >> 4);

		final int y = world.getHighestBlockYAt(x, z);
		if (y <= world.getMinHeight()
			|| !NaturalTerrain.isSurface(world.getBlockAt(x, y, z).getType())) {
			return null;
		}
		for (int step = 1; step <= HEADROOM; step++) {
			final int above = y + step;
			if (above >= world.getMaxHeight()
				|| !roomIn(world.getBlockAt(x, above, z))) {
				return null;
			}
		}
		return new Location(world, x + 0.5, y + 1.0, z + 0.5);
	}
}
