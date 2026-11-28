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


package com.adeptum.questai.fortify;

import com.adeptum.questai.utility.NaturalTerrain;
import java.util.List;
import java.util.function.Predicate;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

/**
 * Lays a drawing's entries out on the ground and writes them into the
 * world, for the point structures and the palisade alike.
 */
final class WorkBlocks {

	private WorkBlocks() {
	}

	/** The entries turned the way the plan lies, in the order they go in. */
	static List<SchematicEntry> laidOut(final WorkSchematic schematic,
		final List<SchematicEntry> entries, final int rotation) {

		return entries.stream()
			.map(entry -> WorkSchematic.rotate(entry, rotation,
				schematic.getWidth(), schematic.getDepth()))
			.sorted(PlacementOrder.comparator()).toList();
	}

	/** Writes the entries from the origin given, into the blocks accepted. */
	static void write(final World world, final int x, final int y,
		final int z, final BiomePalette palette,
		final List<SchematicEntry> entries, final Predicate<Block> accepted) {

		for (final SchematicEntry entry : entries) {
			final Block block = world.getBlockAt(
				x + entry.x(), y + entry.y(), z + entry.z());
			if (!accepted.test(block)) {
				continue;
			}
			final BlockData data = palette.resolve(entry.role(), entry.state());
			if (data != null) {
				block.setBlockData(data,
					PlacementOrder.needsPhysics(entry.role()));
			}
		}
	}

	/**
	 * Never overwrite a player's work; the crater carver's rule. A path the
	 * village trod itself is the one exception: works whose line is already
	 * drawn have to cross the roads, and a footing that refuses to go into
	 * one leaves the wall standing a course proud of itself there.
	 */
	static boolean replaceable(final Block block) {
		return block.getType().isAir() || !block.getType().isSolid()
			|| block.getType() == Material.DIRT_PATH
			|| NaturalTerrain.isSurface(block.getType());
	}
}
