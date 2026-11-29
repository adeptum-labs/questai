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
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Reads the ground under the palisade's ring line the way the wall itself
 * was laid on it, looking past the wall's own work.
 */
final class RingGround {

	private RingGround() {
	}

	/**
	 * Where the wall would stand in one cell of the ring line, or null when
	 * the ground refuses it.
	 *
	 * <p>The wall's own work is looked past rather than read as somebody's
	 * build: a terminus post an earlier pass stood in a skipped slot caps
	 * the column, and taking that at face value would freeze for good the
	 * very slot the mend pass keeps offering back. Its lowest course went in
	 * where the ground block was, so reading from there gives the same
	 * answer every time and nothing creeps up or sinks.
	 */
	static Integer base(final SiteGround ground, final World world,
		final PalisadeRing.RingCell cell) {

		final int footing = ownFooting(world, cell);
		if (footing > world.getMinHeight()) {
			return footing + 1;
		}
		final SiteGround.Column column = ground.columnAt(cell.x(), cell.z());
		return column == null || !column.verdict().footable()
			? null : column.groundY() + 1;
	}

	/**
	 * The lowest course of the village's own wall standing in this column,
	 * or the world floor when there is none. Only a column that bottoms out
	 * on natural ground counts, so a player's cobbled build along the line
	 * is never read through.
	 */
	private static int ownFooting(final World world,
		final PalisadeRing.RingCell cell) {

		final int top = world.getHighestBlockYAt(cell.x(), cell.z());
		int y = top;
		while (y > world.getMinHeight()
			&& isRingWork(world.getBlockAt(cell.x(), y, cell.z()))) {

			y--;
		}
		return y < top
			&& WorkBlocks.replaceable(world.getBlockAt(cell.x(), y, cell.z()))
			? y + 1 : world.getMinHeight();
	}

	/** Wall stock that is not also ordinary ground the wall stands on. */
	static boolean isRingWork(final Block block) {
		return BuiltBlocks.ringMaterial(block.getType())
			&& !NaturalTerrain.isSurface(block.getType());
	}
}
