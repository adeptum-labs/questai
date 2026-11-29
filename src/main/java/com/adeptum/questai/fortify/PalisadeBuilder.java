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
import com.adeptum.questai.utility.SpawnGround;
import com.adeptum.questai.villager.StoredLocation;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

/**
 * Raises a village's palisade: the survey stakes, the two fronts that
 * work round the ring from the gate, the mend pass that keeps offering a
 * standing wall the slots it wrote off, and the cut a gate is hung in.
 */
@RequiredArgsConstructor
class PalisadeBuilder {

	private static final WorkSchematic PIECE_A =
		WorkSchematic.load("structures/palisade-module-a.txt");
	private static final WorkSchematic PIECE_B =
		WorkSchematic.load("structures/palisade-module-b.txt");
	private static final WorkSchematic PIECE_CORNER =
		WorkSchematic.load("structures/palisade-corner.txt");
	private static final WorkSchematic PIECE_END =
		WorkSchematic.load("structures/palisade-end.txt");
	private static final WorkSchematic PIECE_SEAM =
		WorkSchematic.load("structures/palisade-seam.txt");
	/** Every drawing the ring is built from. */
	static final List<WorkSchematic> PIECES =
		List.of(PIECE_A, PIECE_B, PIECE_CORNER, PIECE_END, PIECE_SEAM);
	private static final int MODULES_PER_PULSE = 2;
	/** How far the ground may fall across one piece before it is skipped. */
	private static final int RING_LEVEL_SPREAD = 2;

	private final VillageWorksStore worksStore;
	private final WorkPayoff payoff;
	/** Whether somebody is about to watch the wall go up there. */
	private final Predicate<Location> witnessed;
	/** Where each village's mend pass left off in its list of gaps. */
	private final Map<String, Integer> mendCursors = new HashMap<>();
	/** Each village's ring line as its mend pass last drew it, by row. */
	private final Map<String, DrawnRing> mendRings = new HashMap<>();

	/** Forgets where every mend pass left off, as the works stop. */
	/* default */ void forgetMends() {
		mendCursors.clear();
		mendRings.clear();
	}

	/** Forgets the mend passes of rows gone, taken into another village. */
	/* default */ void forgetMendsBut(final Collection<String> rowIds) {
		mendCursors.keySet().retainAll(rowIds);
		mendRings.keySet().retainAll(rowIds);
	}

	/**
	 * Advances both ring fronts by up to {@link #MODULES_PER_PULSE} slots
	 * each, then checks whether the loop has closed.
	 */
	/* default */ void pulse(final String rowId, final WorkState state,
		final long now) {

		final Location centre = state.getSite().toLocation();
		if (centre == null || !witnessed.test(centre)) {
			return;
		}
		final List<PalisadeRing.RingModule> ring = PalisadeRing.ring(
			centre.getBlockX(), centre.getBlockZ());
		final PulseContext context = new PulseContext(rowId, state, centre,
			new SiteGround(centre.getWorld()), ring,
			PalisadeRing.GATE_INDEX, ring.size());
		final Fronts fronts =
			new Fronts(state.getFrontForward(), state.getFrontBackward());

		for (int step = 0; step < MODULES_PER_PULSE; step++) {
			advanceFront(context, fronts, true);
			advanceFront(context, fronts, false);
		}
		worksStore.advanceFronts(rowId, fronts.forward, fronts.backward, now);

		if (PalisadeRing.complete(fronts.forward, fronts.backward,
			context.size())) {

			sweepStakes(centre.getWorld(), ring, state.getRingGaps());
			celebrateSeam(centre, ring, context.gate(), context.size());
			payoff.payOff(rowId, VillageWork.PALISADE, centre);
		}
	}

	/**
	 * Keeps offering a standing wall the slots it once wrote off. Some were
	 * refused for reasons that have since gone: a survey stake capping the
	 * column, a tree that has been felled, a hollow somebody has filled in.
	 * Those close. The rest at least get their terminus posts, so a run
	 * beside a lake or a cliff ends deliberately instead of in mid air.
	 *
	 * <p>Runs for any village whose palisade already stands, whatever the
	 * ladder has moved on to since, and only where somebody can watch.
	 */
	/* default */ void mend(final String rowId, final WorkState state) {
		final WorkState.BuiltSite palisade = state.getBuiltSites()
			.get(VillageWork.PALISADE.ordinal());
		if (palisade == null || state.getRingGaps().isEmpty()) {
			mendCursors.remove(rowId);
			mendRings.remove(rowId);
			return;
		}
		final Location centre = palisade.origin().toLocation();
		if (centre != null && witnessed.test(centre)) {
			mendGaps(rowId, state, centre.getWorld(), mendRing(rowId,
				(int) palisade.origin().x(), (int) palisade.origin().z()));
		}
	}

	/**
	 * The ring round this origin, drawn again only once the row's palisade
	 * stands round another: some hundred pieces, asked for at each tick of
	 * the works.
	 */
	private List<PalisadeRing.RingModule> mendRing(final String rowId,
		final int x, final int z) {

		final DrawnRing drawn = mendRings.get(rowId);
		if (drawn != null && drawn.x() == x && drawn.z() == z) {
			return drawn.ring();
		}
		final List<PalisadeRing.RingModule> ring = PalisadeRing.ring(x, z);
		mendRings.put(rowId, new DrawnRing(x, z, ring));
		return ring;
	}

	/** A ring line and the origin it was drawn round. */
	private record DrawnRing(int x, int z, List<PalisadeRing.RingModule> ring) {
	}

	/**
	 * Works down the recorded gaps a couple of slots per tick, taking them
	 * in turn round the list rather than from the top, so one long stretch
	 * of water cannot keep the pass from ever reaching the rest.
	 */
	private void mendGaps(final String rowId, final WorkState state,
		final World world,
		final List<PalisadeRing.RingModule> ring) {

		final List<Integer> gaps = List.copyOf(state.getRingGaps());
		final SiteGround ground = new SiteGround(world);
		final int cursor = mendCursors.getOrDefault(rowId, 0);
		for (int step = 0; step < MODULES_PER_PULSE && step < gaps.size();
			step++) {

			mendSlot(rowId, state, ground, world, ring,
				gaps.get(Math.floorMod(cursor + step, gaps.size())));
		}
		mendCursors.put(rowId,
			Math.floorMod(cursor + MODULES_PER_PULSE, gaps.size()));
	}

	/**
	 * Offers one skipped slot again. Ground that now reads as buildable
	 * closes the gap for good; ground that still refuses is left as it is,
	 * but the runs either side of it are given their end posts.
	 */
	private void mendSlot(final String rowId, final WorkState state,
		final SiteGround ground, final World world,
		final List<PalisadeRing.RingModule> ring, final int index) {

		final PalisadeRing.RingModule slot = slotAt(ring, index);
		if (slot == null || !slotLoaded(world, slot)) {
			return;
		}
		pullStakes(world, slot);
		final Integer baseY = slotBase(ground, world, slot);
		if (baseY == null) {
			capBothEnds(ground, world, state, ring, index);
			return;
		}
		underpin(ground, world, slot, baseY);
		placePiece(world, pieceFor(slot.kind(), false), slot, baseY);
		worksStore.clearGap(rowId, index);
		buttressGaps(state, world, ring, index, baseY);
	}

	/**
	 * Posts both ends of a gap that is here to stay. Ends that run into the
	 * next gap along are left open, so a lake keeps one terminus at each
	 * shore rather than a picket of them out in the water.
	 */
	private void capBothEnds(final SiteGround ground,
		final World world, final WorkState state,
		final List<PalisadeRing.RingModule> ring, final int index) {

		final int size = ring.size();
		if (!state.getRingGaps().contains(Math.floorMod(index - 1, size))) {
			capGap(ground, world, ring, index, true);
		}
		if (!state.getRingGaps().contains(Math.floorMod(index + 1, size))) {
			capGap(ground, world, ring, index, false);
		}
	}

	/**
	 * The fixed facts of one pulse, bundled so the helpers stay narrow. The
	 * ground reading is shared across the pulse because both fronts, their
	 * terminus posts and the buttresses all ask about the same columns.
	 */
	private record PulseContext(String rowId, WorkState state,
		Location centre, SiteGround ground,
		List<PalisadeRing.RingModule> ring, int gate, int size) {

		World world() {
			return centre.getWorld();
		}
	}

	/** How far each ring front has got, mutated in place across one pulse. */
	private static final class Fronts {
		private int forward;
		private int backward;

		Fronts(final int forward, final int backward) {
			this.forward = forward;
			this.backward = backward;
		}
	}

	/**
	 * Advances one front by one slot, when the ring is not already closed
	 * and the slot could be built. A front that must wait for a chunk to
	 * load, or that only recorded a gap, does not move — it retries the
	 * same slot next pulse.
	 */
	private void advanceFront(final PulseContext context, final Fronts fronts,
		final boolean forwards) {

		if (PalisadeRing.complete(fronts.forward, fronts.backward,
			context.size())) {
			return;
		}
		final int placed = forwards ? fronts.forward : fronts.backward;
		final int index = forwards
			? PalisadeRing.nextForward(context.gate(), placed, context.size())
			: PalisadeRing.nextBackward(context.gate(), placed, context.size());
		final boolean lastSlot =
			fronts.forward + fronts.backward == context.size() - 1;
		if (!buildSlot(context, index, lastSlot)) {
			return;
		}
		if (context.state().getRingGaps().contains(index)) {
			capBehind(context, index, forwards, placed);
		}
		if (forwards) {
			fronts.forward++;
		} else {
			fronts.backward++;
		}
	}

	/**
	 * Stands the wall's terminus the moment a front writes a slot off. The
	 * run behind it has already gone up, and nothing else will ever come
	 * back to it — without this the wall simply stops in mid air, which is
	 * what makes a finished palisade read as an abandoned one.
	 */
	private void capBehind(final PulseContext context, final int index,
		final boolean forwards, final int placed) {

		final int behind = Math.floorMod(index + (forwards ? -1 : 1),
			context.size());
		if (placed == 0 || context.state().getRingGaps().contains(behind)) {
			return;
		}
		capGap(context.ground(), context.world(), context.ring(), index,
			forwards);
	}

	/**
	 * Stands a terminus post at one end of a skipped slot. The post takes
	 * the ground at its own cell, so a run ending on a slope still meets it
	 * squarely; where that cell reads no footing at all — open water,
	 * somebody's floor — the wall just ends, because a post standing in a
	 * lake is worse than none.
	 */
	private void capGap(final SiteGround ground, final World world,
		final List<PalisadeRing.RingModule> ring, final int index,
		final boolean forwards) {

		final PalisadeRing.RingModule slot = ring.get(index);
		final PalisadeRing.RingCell cell =
			PalisadeRing.terminus(slot, forwards);
		standPost(world, cell, slot.rotation(),
			() -> ringBase(ground, world, cell));
	}

	/**
	 * Stands an end post in the cell, on the base read once the survey
	 * stakes are out of it, or nowhere when that reads none.
	 */
	private void standPost(final World world,
		final PalisadeRing.RingCell cell, final int rotation,
		final Supplier<Integer> base) {

		final PalisadeRing.RingModule post = new PalisadeRing.RingModule(
			cell.x(), cell.z(), rotation, PalisadeRing.Kind.CORNER);
		pullStakes(world, post);
		final Integer baseY = base.get();
		if (baseY != null) {
			placePiece(world, PIECE_END, post, baseY);
		}
	}

	/** The topping-out moment happens at the seam, on the far side. */
	private static void celebrateSeam(final Location centre,
		final List<PalisadeRing.RingModule> ring, final int gate,
		final int size) {

		final PalisadeRing.RingModule seam =
			ring.get(Math.floorMod(gate + size / 2, size));
		final Location top = new Location(centre.getWorld(),
			seam.x(), centre.getBlockY() + 4, seam.z());
		centre.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
			top, 40, 2.0, 2.0, 2.0);
		centre.getWorld().playSound(top,
			Sound.ENTITY_VILLAGER_CELEBRATE, 1.0f, 1.0f);
	}

	/**
	 * Builds one ring slot. Returns false only when the slot's chunk is not
	 * loaded — that front simply waits for a wanderer to load it. Ground the
	 * wall cannot stand on becomes a recorded gap the front steps past.
	 */
	private boolean buildSlot(final PulseContext context, final int index,
		final boolean lastSlot) {

		final PalisadeRing.RingModule slot = context.ring().get(index);
		final World world = context.world();
		if (!slotLoaded(world, slot)) {
			return false;
		}

		pullStakes(world, slot);
		final Integer baseY = slotBase(context.ground(), world, slot);
		if (baseY == null) {
			worksStore.recordGap(context.rowId(), index);
			return true;
		}
		underpin(context.ground(), world, slot, baseY);
		placePiece(world, pieceFor(slot.kind(), lastSlot), slot, baseY);
		buttressGaps(context.state(), world, context.ring(), index, baseY);
		return true;
	}

	/**
	 * True when all a slot's work, its end posts too, lies in chunks
	 * somebody has loaded. A module is four cells long and can straddle a
	 * border; reading the far side unloaded would write the slot off for a
	 * reason that has nothing to do with the ground, and the server would
	 * load it to be read.
	 */
	private static boolean slotLoaded(final World world,
		final PalisadeRing.RingModule slot) {

		return PalisadeRing.reach(slot).loadedIn(world);
	}

	/**
	 * The levelled base for a slot, or null when the ground refuses it. The
	 * column is read the way a building crew reads it rather than the way a
	 * spawner does: down through canopy and undergrowth to the ground under
	 * them, and across the village's own paths, so a tree overhanging the
	 * line no longer costs the wall four cells.
	 */
	private static Integer slotBase(final SiteGround ground,
		final World world, final PalisadeRing.RingModule slot) {

		final int length = PalisadeRing.length(slot.kind());
		final int[] heights = new int[length];
		for (int i = 0; i < length; i++) {
			final Integer base =
				ringBase(ground, world, PalisadeRing.cell(slot, i));
			if (base == null) {
				return null;
			}
			heights[i] = base;
		}
		return WorkSite.levelFits(heights, RING_LEVEL_SPREAD)
			? WorkSite.medianHeight(heights) : null;
	}

	/**
	 * Carries a piece's footing down to the ground under each of its cells.
	 * One run takes one base, so on anything but a table the low end would
	 * stand a course clear of the ground; filling that shortfall is what
	 * lets the wall follow a slope instead of refusing it. Only downward —
	 * a rise is taken by the wall standing in it, and nothing here quarries.
	 */
	private static void underpin(final SiteGround ground,
		final World world, final PalisadeRing.RingModule slot,
		final int baseY) {

		final BlockData footing =
			BiomePalette.forBiome(world.getBlockAt(slot.x(), baseY, slot.z())
				.getBiome()).resolve(PaletteRole.ROUGH_STONE, null);
		if (footing == null) {
			return;
		}
		for (int i = 0; i < PalisadeRing.length(slot.kind()); i++) {
			final PalisadeRing.RingCell cell = PalisadeRing.cell(slot, i);
			final Integer cellBase = ringBase(ground, world, cell);
			for (int y = cellBase == null ? baseY : cellBase - 1;
				y < baseY - 1; y++) {

				final Block block =
					world.getBlockAt(cell.x(), y, cell.z());
				if (WorkBlocks.replaceable(block)) {
					block.setBlockData(footing, false);
				}
			}
		}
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
	private static Integer ringBase(final SiteGround ground,
		final World world, final PalisadeRing.RingCell cell) {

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
	private static boolean isRingWork(final Block block) {
		return BuiltBlocks.ringMaterial(block.getType())
			&& !NaturalTerrain.isSurface(block.getType());
	}

	/** The filler columns reuse the corner post — a lone braced post reads
	 * as deliberate punctuation against the corners, right where fillers
	 * stand. */
	private static WorkSchematic pieceFor(final PalisadeRing.Kind kind,
		final boolean lastSlot) {

		if (lastSlot) {
			return PIECE_SEAM;
		}
		return switch (kind) {
			case MODULE_A -> PIECE_A;
			case MODULE_B -> PIECE_B;
			case CORNER, FILLER -> PIECE_CORNER;
		};
	}

	/**
	 * Buttresses this piece's ends wherever the ring had to skip its
	 * neighbour, so a gap reads as a deliberate terminus rather than a run
	 * that stopped halfway. The posts take the wall's own base — measuring the
	 * ground again here would find the piece that has just gone up.
	 */
	private void buttressGaps(final WorkState state,
		final World world,
		final List<PalisadeRing.RingModule> ring, final int index,
		final int baseY) {

		final PalisadeRing.RingModule slot = ring.get(index);
		final int size = ring.size();
		if (state.getRingGaps().contains(Math.floorMod(index - 1, size))) {
			standPost(world, PalisadeRing.cell(slot, -1), slot.rotation(),
				() -> baseY);
		}
		if (state.getRingGaps().contains(Math.floorMod(index + 1, size))) {
			standPost(world, PalisadeRing.cell(slot,
				PalisadeRing.length(slot.kind())), slot.rotation(), () -> baseY);
		}
	}

	/** Anchors a piece by its first wall cell — local {@code (0, z=1)}. */
	private static void placePiece(final World world,
		final WorkSchematic piece, final PalisadeRing.RingModule slot,
		final int baseY) {

		final SchematicEntry anchor = WorkSchematic.rotate(
			new SchematicEntry(0, 0, 1, PaletteRole.AIR, null,
				BuildStage.SHELL),
			slot.rotation(), piece.getWidth(), piece.getDepth());
		final List<SchematicEntry> entries = Arrays.stream(BuildStage.values())
			.flatMap(stage -> piece.stage(stage).stream()).toList();
		// A wall goes through the canopy it stands in, but never through the
		// timber of somebody's cabin
		WorkBlocks.write(world, slot.x() - anchor.x(), baseY,
			slot.z() - anchor.z(),
			BiomePalette.forBiome(
				world.getBlockAt(slot.x(), baseY, slot.z()).getBiome()),
			WorkBlocks.laidOut(piece, entries, slot.rotation()),
			block -> WorkBlocks.replaceable(block)
				|| GroundCover.isGrowth(block.getType()));
	}

	/** Opening the wall is loud and deliberate, not a silent swap. */
	/* default */ void demolishRingRun(final World world,
		final PalisadeRing.RingModule slot, final int baseY) {

		final int[] along = slot.rotation() % 2 == 0
			? new int[] {1, 0} : new int[] {0, 1};
		clearRingCells(world, slot, along, baseY);
		closeRingCut(world, slot, along, baseY);
	}

	/** Breaks every palisade block standing across the gate's 9-wide run. */
	private void clearRingCells(final World world,
		final PalisadeRing.RingModule slot, final int[] along,
		final int baseY) {

		for (int offset = -4; offset <= 4; offset++) {
			final int x = slot.x() + (2 + offset) * along[0];
			final int z = slot.z() + (2 + offset) * along[1];
			clearRingColumn(world, x, z, baseY);
		}
	}

	/** Breaks the palisade blocks standing in one column of the cut. */
	private static void clearRingColumn(final World world,
		final int x, final int z, final int baseY) {

		for (int y = baseY - 1; y <= baseY + 5; y++) {
			final Block block = world.getBlockAt(x, y, z);
			if (block.getType().isAir()
				|| NaturalTerrain.isSurface(block.getType())) {
				continue;
			}
			world.spawnParticle(Particle.BLOCK,
				block.getLocation().add(0.5, 0.5, 0.5), 12,
				block.getBlockData());
			block.setType(Material.AIR, false);
		}
	}

	/**
	 * Closes the cut with an end post one cell beyond each side of the run,
	 * flush with the gate's own base — the ground either side is under the
	 * wall the cut was opened in, so it cannot be measured for this.
	 */
	private void closeRingCut(final World world,
		final PalisadeRing.RingModule slot, final int[] along,
		final int baseY) {

		for (final int side : new int[] {-5, 5}) {
			standPost(world, new PalisadeRing.RingCell(
				slot.x() + (2 + side) * along[0],
				slot.z() + (2 + side) * along[1]), slot.rotation(), () -> baseY);
		}
	}

	/** The whole plan visible at night, the moment the tier is funded. */
	/* default */ void placeStakeRing(final World world,
		final StoredLocation centre) {

		final List<PalisadeRing.RingModule> ring = PalisadeRing.ring(
			(int) centre.x(), (int) centre.z());
		for (int i = 0; i < ring.size(); i += 2) {
			final PalisadeRing.RingModule slot = ring.get(i);
			if (!world.isChunkLoaded(slot.x() >> 4, slot.z() >> 4)) {
				continue;
			}
			final Location ground =
				SpawnGround.findSurface(world, slot.x(), slot.z());
			if (ground == null) {
				continue;
			}
			// findSurface hands back the feet position, so this is the first
			// cell above the ground: a stake driven in, not floating over it
			world.getBlockAt(slot.x(), ground.getBlockY(), slot.z())
				.setType(Material.OAK_FENCE, false);
			if (i % 4 == 0) {
				world.getBlockAt(slot.x(), ground.getBlockY() + 1, slot.z())
					.setType(Material.LANTERN, false);
			}
		}
	}

	/**
	 * Pulls the survey stakes out of a slot's columns. This has to happen
	 * before the ground is measured: a stake caps the column it stands in, and
	 * a fence is not natural ground, so a staked slot would measure as
	 * unbuildable and be written off as a gap the wall never returns to.
	 */
	private static void pullStakes(final World world,
		final PalisadeRing.RingModule slot) {

		for (int i = 0; i < PalisadeRing.length(slot.kind()); i++) {
			final PalisadeRing.RingCell cell = PalisadeRing.cell(slot, i);
			int y = stakeTop(world, cell);
			while (y >= 0 && isStake(world.getBlockAt(cell.x(), y, cell.z()))) {
				world.getBlockAt(cell.x(), y, cell.z())
					.setType(Material.AIR, false);
				y--;
			}
		}
	}

	/**
	 * The top of the stake capping this column, or -1 where there is none.
	 * A stake is a fence post — with a lantern over it every fourth slot —
	 * standing on nothing but ground, which is what tells it apart from the
	 * fences the wall itself is topped with: those stand on its own logs.
	 */
	private static int stakeTop(final World world,
		final PalisadeRing.RingCell cell) {

		final int top = world.getHighestBlockYAt(cell.x(), cell.z());
		int y = top;
		while (y > world.getMinHeight()
			&& isStake(world.getBlockAt(cell.x(), y, cell.z()))) {

			y--;
		}
		return y < top
			&& WorkBlocks.replaceable(world.getBlockAt(cell.x(), y, cell.z()))
			? top : -1;
	}

	/** A stake is one of the fence posts and lanterns the survey planted. */
	private static boolean isStake(final Block block) {
		return Tag.FENCES.isTagged(block.getType())
			|| block.getType() == Material.LANTERN;
	}

	/** The last stakes standing — those in the slots the wall skipped. */
	private static void sweepStakes(final World world,
		final List<PalisadeRing.RingModule> ring, final List<Integer> gaps) {

		for (final int index : gaps) {
			final PalisadeRing.RingModule slot = slotAt(ring, index);
			if (slot != null && slotLoaded(world, slot)) {
				pullStakes(world, slot);
			}
		}
	}

	/** The slot a recorded index names, or null once the ring has changed. */
	private static PalisadeRing.RingModule slotAt(
		final List<PalisadeRing.RingModule> ring, final int index) {

		return index < 0 || index >= ring.size() ? null : ring.get(index);
	}
}
