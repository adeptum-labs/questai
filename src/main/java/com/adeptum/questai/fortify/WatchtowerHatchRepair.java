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

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Reopens the roof hatch of a watchtower raised before the hatch was
 * drawn over the ladder.
 */
@RequiredArgsConstructor
class WatchtowerHatchRepair {

	private final JavaPlugin plugin;
	/** Rows whose watchtower hatch has been looked at since the start. */
	private final Set<String> hatchesSettled = new HashSet<>();

	/** Forgets the rows gone, taken into another village. */
	/* default */ void forgetBut(final Collection<String> rowIds) {
		hatchesSettled.retainAll(rowIds);
	}

	/**
	 * Earlier watchtowers rose with their roof hatch a cell off the ladder,
	 * leaving the shaft capped and no honest way out. A finished watchtower
	 * is looked at once a run, the first time the works tick finds it loaded,
	 * and never loads a chunk to get there: where that exact untouched cap
	 * still stands, the hatch sinks onto the ladder and the cell it was
	 * stranded in is floored.
	 */
	/* default */ void settle(final String rowId, final WorkState state) {
		final WorkState.BuiltSite site = state.getBuiltSites()
			.get(VillageWork.WATCHTOWER.ordinal());
		final Location origin = site == null || hatchesSettled.contains(rowId)
			? null : site.origin().toLocation();
		final WorkSchematic tower = WorkSchematics.of(VillageWork.WATCHTOWER);
		if (origin == null || tower == null || !origin.isChunkLoaded()) {
			return;
		}
		final SchematicEntry hatch = rotatedCell(tower, site.rotation(),
			WatchtowerHatch.target(tower), PaletteRole.TRAPDOOR,
			"facing=south,open=true");
		final Location hatchAt = offset(origin, hatch);
		final Location floorAt = offset(origin, rotatedCell(tower,
			site.rotation(), WatchtowerHatch.stranded(tower), PaletteRole.PLANKS,
			null));
		if (!hatchAt.isChunkLoaded() || !floorAt.isChunkLoaded()) {
			return;
		}
		hatchesSettled.add(rowId);
		if (healHatch(origin, hatch, hatchAt.getBlock(), floorAt.getBlock())) {
			plugin.getLogger().info("Reopened the "
				+ "watchtower hatch of works row " + rowId + ".");
		}
	}

	/**
	 * Puts one watchtower's hatch right, but only where the untouched cap is
	 * still there: the ladder capped by its roof plank and the hatch stranded
	 * beside it. A tower already mended, or one a player has altered, fails
	 * that check and is left alone. Returns whether it changed anything.
	 */
	private static boolean healHatch(final Location origin,
		final SchematicEntry hatch, final Block hatchBlock,
		final Block floorBlock) {

		final BiomePalette palette =
			BiomePalette.forBiome(origin.getBlock().getBiome());
		final BlockData planks =
			palette.resolve(PaletteRole.PLANKS, null);
		if (planks == null || hatchBlock.getType() != planks.getMaterial()
			|| !Tag.TRAPDOORS.isTagged(floorBlock.getType())) {
			return false;
		}
		hatchBlock.setBlockData(palette.resolve(hatch.role(), hatch.state()),
			false);
		floorBlock.setBlockData(planks, false);
		return true;
	}

	/** Turns one local grid cell into an entry rotated to how it was built. */
	private static SchematicEntry rotatedCell(final WorkSchematic tower,
		final int rotation, final WatchtowerHatch.Cell cell,
		final PaletteRole role, final String state) {

		return WorkSchematic.rotate(new SchematicEntry(cell.x(), cell.y(),
			cell.z(), role, state, BuildStage.DETAIL), rotation,
			tower.getWidth(), tower.getDepth());
	}

	/** Where a rotated entry lands, measured from the origin. */
	private static Location offset(final Location origin,
		final SchematicEntry entry) {

		return new Location(origin.getWorld(), origin.getBlockX() + entry.x(),
			origin.getBlockY() + entry.y(), origin.getBlockZ() + entry.z());
	}
}
