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

import org.bukkit.World;

/**
 * The chunks a stretch of blocks touches, by chunk coordinates.
 *
 * @param minX the westmost chunk
 * @param minZ the northmost chunk
 * @param maxX the eastmost chunk
 * @param maxZ the southmost chunk
 */
public record ChunkArea(int minX, int minZ, int maxX, int maxZ) {

	/** The chunks the blocks from the one corner to the other touch. */
	public static ChunkArea spanning(final int minBlockX, final int minBlockZ,
		final int maxBlockX, final int maxBlockZ) {

		return new ChunkArea(minBlockX >> 4, minBlockZ >> 4, maxBlockX >> 4,
			maxBlockZ >> 4);
	}

	/**
	 * Whether every one of the chunks is loaded: reading or writing a block
	 * in one that is not loads it, or generates it, on the server thread.
	 */
	public boolean loadedIn(final World world) {
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				if (!world.isChunkLoaded(x, z)) {
					return false;
				}
			}
		}
		return true;
	}
}
