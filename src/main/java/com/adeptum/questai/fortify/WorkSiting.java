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

import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageCrowd;
import java.util.List;
import org.bukkit.World;

/**
 * Where a funded work goes up: a point structure in the band round the
 * village, the gate on the palisade's ring line at its opening.
 */
final class WorkSiting {

	// Tried in this order from the recorded gate index: the line itself,
	// then the slots bracketing it outward, so a puddle at the exact gate
	// line does not block the gate forever
	private static final int[] GATE_SLOT_OFFSETS =
		{0, 1, -1, 2, -2, 3, -3, 4, -4};

	private WorkSiting() {
	}

	/**
	 * Searches the band around the village for a footprint worth levelling.
	 * Returns null rather than forcing a bad site, the same way the raid
	 * spawner skips a spawn it cannot ground.
	 */
	static WorkSite.Candidate findSite(final SiteSearch search,
		final VillageExtent.Extent extent, final VillageWork work) {

		final WorkSchematic schematic = WorkSchematics.of(work);
		final int[] band = VillageExtent.band(extent, work);
		if (schematic == null || band == null) {
			return null;
		}
		return search.find(extent, band, schematic.getWidth());
	}

	/**
	 * The village as its people describe it. A stored centre is only where
	 * its finder happened to stand, so everything sited around a village is
	 * measured from the villagers themselves where enough are about.
	 */
	static VillageExtent.Extent measureExtent(final NamedVillage village) {
		return VillageExtent.measure(
			VillageCrowd.points(village.centre().toLocation(),
				VillageCrowd.CROWD_RADIUS),
			village.centre().x(), village.centre().z());
	}

	/** The ring slot a gate is cut into, and where the gate then stands. */
	record GateSite(PalisadeRing.RingModule slot, WorkSite.Candidate site) {
	}

	/**
	 * Where the gate goes, or null when no palisade stands yet or no slot
	 * near the recorded opening has ground. Tries the gate slot first, then
	 * the slots bracketing it outward. A slot is read the way the wall was
	 * laid on it, so one the wall already stands in still takes the gate.
	 */
	static GateSite gateSite(final World world, final WorkState state) {
		final WorkState.BuiltSite palisade = state == null ? null
			: state.getBuiltSites().get(VillageWork.PALISADE.ordinal());
		if (palisade == null) {
			return null;
		}
		final List<PalisadeRing.RingModule> ring = PalisadeRing.ring(
			(int) palisade.origin().x(), (int) palisade.origin().z());
		final SiteGround ground = new SiteGround(world);
		for (final int offset : GATE_SLOT_OFFSETS) {
			final PalisadeRing.RingModule slot = ring.get(
				Math.floorMod(PalisadeRing.GATE_INDEX + offset, ring.size()));
			world.getChunkAt(slot.x() >> 4, slot.z() >> 4);
			final Integer baseY =
				RingGround.base(ground, world, PalisadeRing.cell(slot, 0));
			if (baseY != null) {
				return new GateSite(slot, gateAt(slot, baseY));
			}
		}
		return null;
	}

	/**
	 * The gate stands on the ring line at the given slot, opening toward the
	 * road. Its rotation is the ring slot's plus a half turn, because point
	 * structures are drawn with the outside on row one where ring pieces put
	 * it on their last row.
	 */
	private static WorkSite.Candidate gateAt(final PalisadeRing.RingModule slot,
		final int baseY) {

		final int rotation = Math.floorMod(slot.rotation() + 2, 4);
		final WorkSchematic gate = WorkSchematics.of(VillageWork.GATE);
		// The passage centre, grid (5, 3), lands on the ring at the slot
		final SchematicEntry anchor = WorkSchematic.rotate(
			new SchematicEntry(5, 0, 3, PaletteRole.AIR, null,
				BuildStage.SHELL),
			rotation, gate.getWidth(), gate.getDepth());
		return new WorkSite.Candidate(slot.x() + 2 - anchor.x(), baseY,
			slot.z() - anchor.z(), rotation);
	}
}
