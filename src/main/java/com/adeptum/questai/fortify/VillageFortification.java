package com.adeptum.questai.fortify;

import com.adeptum.questai.SubPlugin;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.utility.Nearby;
import com.adeptum.questai.utility.SkillXp;
import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageCrowd;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Turns donated material into buildings that go up stage by stage.
 *
 * <p>Deliberately thin: every decision it makes lives in a pure class beside
 * it, because this one cannot be constructed without a running server.
 */
public class VillageFortification implements SubPlugin {

	private static final long TICK_INTERVAL = 40L;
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
	private static final List<WorkSchematic> PIECES =
		List.of(PIECE_A, PIECE_B, PIECE_CORNER, PIECE_END, PIECE_SEAM);
	private static final int MODULES_PER_PULSE = 2;
	/** How far the ground may fall across one piece before it is skipped. */
	private static final int RING_LEVEL_SPREAD = 2;
	// Tried in this order from the recorded gate index: the line itself,
	// then the slots bracketing it outward, so a puddle at the exact gate
	// line does not block the gate forever
	private static final int[] GATE_SLOT_OFFSETS =
		{0, 1, -1, 2, -2, 3, -3, 4, -4};

	private final JavaPlugin plugin;
	private final VillageRegistry registry;
	private final VillageWorksStore worksStore;
	private final VillagerProfileStore profileStore;
	private final MobForge mobForge;
	private final boolean enabled;
	private final long stageIntervalMillis;
	private final long pulseIntervalMillis;
	private final double witnessRadius;
	/** The tiers whose drawings can be written, found at the start. */
	private final Set<VillageWork> buildable = EnumSet.noneOf(VillageWork.class);
	/** Where each village's mend pass left off in its list of gaps. */
	private final Map<String, Integer> mendCursors = new java.util.HashMap<>();
	/** Each village's ring line as its mend pass last drew it, by row. */
	private final Map<String, DrawnRing> mendRings = new java.util.HashMap<>();
	/** Rows whose watchtower hatch has been looked at since the start. */
	private final Set<String> hatchesSettled = new java.util.HashSet<>();
	private BukkitTask task;

	public VillageFortification(final JavaPlugin plugin,
		final VillageRegistry registry, final VillageWorksStore worksStore,
		final VillagerProfileStore profileStore, final MobForge mobForge) {

		this.plugin = plugin;
		this.registry = registry;
		this.worksStore = worksStore;
		this.profileStore = profileStore;
		this.mobForge = mobForge;
		this.enabled =
			plugin.getConfig().getBoolean("villages.fortify.enabled", true);
		this.stageIntervalMillis = plugin.getConfig()
			.getLong("villages.fortify.stage-interval-seconds", 300L) * 1000L;
		this.pulseIntervalMillis = plugin.getConfig()
			.getLong("villages.fortify.pulse-interval-seconds", 60L) * 1000L;
		this.witnessRadius =
			plugin.getConfig().getDouble("villages.fortify.witness-radius", 96.0);
	}

	@Override
	public void onEnable() {
		if (!enabled) {
			return;
		}
		buildable.addAll(writableWorks());
		this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick,
			TICK_INTERVAL, TICK_INTERVAL);
	}

	/**
	 * The tiers whose drawings every palette can write; one that cannot is
	 * said once and set aside, taking no donations and building nothing.
	 */
	private Set<VillageWork> writableWorks() {
		final Set<VillageWork> works = EnumSet.noneOf(VillageWork.class);
		for (final VillageWork work : VillageWork.values()) {
			final List<WorkSchematic> drawings = work == VillageWork.PALISADE
				? PIECES : Stream.ofNullable(WorkSchematics.of(work)).toList();
			final Optional<String> fault = drawings.stream()
				.map(BiomePalette::unwritable).flatMap(Optional::stream)
				.findFirst();
			if (fault.isEmpty()) {
				works.add(work);
			} else {
				plugin.getLogger().severe("[VillageFortification] The plans for "
					+ work.getDisplayName() + " cannot be built, so it is set "
					+ "aside: " + fault.get());
			}
		}
		return works;
	}

	/**
	 * Earlier watchtowers rose with their roof hatch a cell off the ladder,
	 * leaving the shaft capped and no honest way out. A finished watchtower
	 * is looked at once a run, the first time the works tick finds it loaded,
	 * and never loads a chunk to get there: where that exact untouched cap
	 * still stands, the hatch sinks onto the ladder and the cell it was
	 * stranded in is floored.
	 */
	private void settleHatch(final String rowId, final WorkState state) {
		final WorkState.BuiltSite site = state.getBuiltSites()
			.get(VillageWork.WATCHTOWER.ordinal());
		final Location origin = site == null || hatchesSettled.contains(rowId)
			? null : site.origin().toLocation();
		final WorkSchematic tower = WorkSchematics.of(VillageWork.WATCHTOWER);
		if (origin == null || tower == null || !chunkLoaded(origin)) {
			return;
		}
		final SchematicEntry hatch = rotatedCell(tower, site.rotation(),
			WatchtowerHatch.target(tower), PaletteRole.TRAPDOOR,
			"facing=south,open=true");
		final Location hatchAt = offset(origin, hatch);
		final Location floorAt = offset(origin, rotatedCell(tower,
			site.rotation(), WatchtowerHatch.stranded(tower), PaletteRole.PLANKS,
			null));
		if (!chunkLoaded(hatchAt) || !chunkLoaded(floorAt)) {
			return;
		}
		hatchesSettled.add(rowId);
		if (healHatch(origin, hatch, hatchAt.getBlock(), floorAt.getBlock())) {
			plugin.getLogger().info("[VillageFortification] Reopened the "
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
		final SchematicEntry hatch, final org.bukkit.block.Block hatchBlock,
		final org.bukkit.block.Block floorBlock) {

		final BiomePalette palette =
			BiomePalette.forBiome(origin.getBlock().getBiome());
		final org.bukkit.block.data.BlockData planks =
			palette.resolve(PaletteRole.PLANKS, null);
		if (planks == null || hatchBlock.getType() != planks.getMaterial()
			|| !org.bukkit.Tag.TRAPDOORS.isTagged(floorBlock.getType())) {
			return false;
		}
		hatchBlock.setBlockData(palette.resolve(hatch.role(), hatch.state()),
			false);
		floorBlock.setBlockData(planks, false);
		return true;
	}

	private static boolean chunkLoaded(final Location location) {
		return location.getWorld().isChunkLoaded(location.getBlockX() >> 4,
			location.getBlockZ() >> 4);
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

	@Override
	public void onDisable() {
		if (task != null) {
			task.cancel();
			task = null;
		}
		mendCursors.clear();
		mendRings.clear();
	}

	/** True while the fortify feature is switched on in config. */
	public boolean isEnabled() {
		return enabled;
	}

	/** True inside a village whose ladder has raised its bell tower. */
	public boolean bellBoostApplies(final Location location) {
		final String rowId = enabled ? registry.rowIdAt(location) : null;
		final WorkState state = rowId == null ? null : worksStore.get(rowId);
		return state != null && state.getBuiltSites()
			.containsKey(VillageWork.BELL_TOWER.ordinal());
	}

	/**
	 * Takes everything the player carries toward the active project, up to what
	 * is still outstanding, and starts the build once it is fully funded.
	 */
	public void donate(final Player player, final String rowId) {
		if (cannotDonate(rowId)) {
			return;
		}
		final WorkState state = worksStore.get(rowId);
		final VillageWork work = VillageWork.byTier(worksStore.tierOf(rowId));
		if (work != null && !canBuild(work)) {
			player.sendMessage("§7The plans for " + work.getDisplayName()
				+ " cannot be built, so nothing is taken toward it.");
			return;
		}
		if (!acceptingDonations(work, state)) {
			return;
		}

		final int given = applyDonations(player, rowId, work, state);
		if (given == 0) {
			if (readyToRetryBuild(work, state)) {
				startBuildIfFunded(player, rowId, work);
				return;
			}
			player.sendMessage("§7They have all they need from you for now.");
			return;
		}
		player.sendMessage("§aYou hand over " + given
			+ " toward " + work.getDisplayName() + ".");
		startBuildIfFunded(player, rowId, work);
	}

	/** True when the feature is off, or the click named no real works row. */
	private boolean cannotDonate(final String rowId) {
		return !enabled || rowId == null;
	}

	/**
	 * Whether a click that handed over nothing new should still retry site
	 * selection: the tier is fully funded but no site was ever secured, so
	 * every later donation would otherwise dead-end on the same message.
	 */
	private static boolean readyToRetryBuild(final VillageWork work,
		final WorkState state) {

		return state != null && state.getSite() == null && isFunded(work, state);
	}

	/** Whether this village still wants donations toward its active tier. */
	private static boolean acceptingDonations(final VillageWork work,
		final WorkState state) {

		return work != null && (state == null || state.getSite() == null);
	}

	/** Whether the tier's drawings were found writable at the start. */
	public boolean canBuild(final VillageWork work) {
		return buildable.contains(work);
	}

	/** Takes what is still outstanding from the player, and reports it. */
	private int applyDonations(final Player player, final String rowId,
		final VillageWork work, final WorkState state) {

		int given = 0;
		for (final Map.Entry<String, Integer> need
			: work.getRequirements().entrySet()) {

			final int have = state == null ? 0
				: state.getTally().getOrDefault(need.getKey(), 0);
			final int shortfall = need.getValue() - have;
			if (shortfall <= 0) {
				continue;
			}
			final int taken = MaterialTally.consume(player.getInventory(),
				work.accepted(need.getKey()), shortfall);
			if (taken > 0) {
				worksStore.donate(rowId, need.getKey(), taken);
				given += taken;
			}
		}
		return given;
	}

	private void startBuildIfFunded(final Player player, final String rowId,
		final VillageWork work) {

		final WorkState state = worksStore.get(rowId);
		if (!isFunded(work, state)) {
			return;
		}

		final NamedVillage village = resolveVillage(player, rowId);
		if (work == VillageWork.PALISADE) {
			startPalisade(player, rowId, work, village);
			return;
		}
		if (work == VillageWork.GATE) {
			startGate(player, rowId, work, state);
			return;
		}
		if (village == null) {
			player.sendMessage("§7They have what they need, but nobody can "
				+ "say where the village ends.");
			return;
		}
		startPointStructure(player, rowId, work, village);
	}

	/**
	 * Hunts the band around the village for ground the crew can level, and
	 * when there is none, hands the donor the search's own account of why.
	 */
	private void startPointStructure(final Player player, final String rowId,
		final VillageWork work, final NamedVillage village) {

		final SiteSearch search = new SiteSearch(player.getWorld());
		final WorkSite.Candidate site =
			findSite(search, measureExtent(village), work);
		if (site == null) {
			player.sendMessage(search.getReport().describe());
			return;
		}
		beginPointStructure(player, rowId, work, site, null);
	}

	/**
	 * The village at the donor's feet, or by row id when they have stepped
	 * past the claim radius while a still-open works row names the village.
	 */
	private NamedVillage resolveVillage(final Player player, final String rowId) {
		final NamedVillage found = registry.find(player.getLocation());
		return found != null ? found : registry.byRowId(rowId);
	}

	/** Whether the village has been handed everything this tier asks for. */
	private static boolean isFunded(final VillageWork work, final WorkState state) {
		return work.getRequirements().entrySet().stream()
			.allMatch(need -> state.getTally()
				.getOrDefault(need.getKey(), 0) >= need.getValue());
	}

	/**
	 * The gate rides the palisade's ring line. When the recorded slot's
	 * ground cannot be built on, the nearest slots either side are tried
	 * before giving up, so a puddle at the exact line cannot block it.
	 */
	private void startGate(final Player player, final String rowId,
		final VillageWork work, final WorkState state) {

		final org.bukkit.World world = player.getWorld();
		final PalisadeRing.RingModule slot = gateRingSlot(world, state);
		final WorkSite.Candidate site =
			slot == null ? null : gateSite(world, slot);
		if (site == null) {
			player.sendMessage("§7They have what they need, but the wall gives "
				+ "them nowhere to hang a gate.");
			return;
		}
		beginPointStructure(player, rowId, work, site, slot);
	}

	/**
	 * Records the chosen site, opens the wall for the gate when it is one,
	 * clears and levels the pad, then breaks ground. {@code gateSlot} is the
	 * ring slot the gate cuts into, already chosen alongside the site so the
	 * two never disagree.
	 */
	private void beginPointStructure(final Player player, final String rowId,
		final VillageWork work, final WorkSite.Candidate site,
		final PalisadeRing.RingModule gateSlot) {

		final StoredLocation origin = new StoredLocation(
			player.getWorld().getUID(), site.x(), site.baseY(), site.z());
		worksStore.beginBuild(rowId, origin, site.rotation());
		player.sendMessage("§6Work begins on " + work.getDisplayName() + ".");
		if (gateSlot != null) {
			demolishRingRun(player.getWorld(), gateSlot, site.baseY());
		}
		clearAndLevel(player.getWorld(), origin, WorkSchematics.of(work),
			site.rotation());
		// The survey stakes go in while the donor is still standing there
		advance(rowId, worksStore.get(rowId), System.currentTimeMillis());
	}

	/**
	 * Trees down, hollows filled: the ground work a crew does before a
	 * single stake goes in. The footprint is taken as the plan lies on the
	 * ground, so a quarter-turned plan clears the width it truly covers.
	 */
	private static void clearAndLevel(final org.bukkit.World world,
		final StoredLocation origin, final WorkSchematic schematic,
		final int rotation) {

		if (schematic == null) {
			return;
		}
		final boolean turned = rotation % 2 != 0;
		new SiteGround(world).prepare(origin.toLocation(),
			turned ? schematic.getDepth() : schematic.getWidth(),
			turned ? schematic.getWidth() : schematic.getDepth(),
			schematic.getHeight());
	}

	/**
	 * The palisade needs no site search — its ring is a function of the
	 * village centre — so it begins straight away and plants its stakes.
	 * The ring itself stays the fixed square {@link PalisadeRing} draws;
	 * only what it is centred on comes from the villagers.
	 */
	private void startPalisade(final Player player, final String rowId,
		final VillageWork work, final NamedVillage village) {

		if (village == null) {
			player.sendMessage("§7They have what they need, but nobody can "
				+ "say where the village ends.");
			return;
		}
		final VillageExtent.Extent extent = measureExtent(village);
		final StoredLocation centre = new StoredLocation(
			player.getWorld().getUID(), extent.centreX(),
			village.centre().y(), extent.centreZ());
		worksStore.beginBuild(rowId, centre, 0);
		player.sendMessage("§6Work begins on " + work.getDisplayName() + ".");
		placeStakeRing(player.getWorld(), centre);
	}

	/**
	 * Searches the band around the village for a footprint worth levelling.
	 * Returns null rather than forcing a bad site, the same way the raid
	 * spawner skips a spawn it cannot ground.
	 */
	private static WorkSite.Candidate findSite(final SiteSearch search,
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
	private static VillageExtent.Extent measureExtent(
		final NamedVillage village) {

		return VillageExtent.measure(
			VillageCrowd.points(village.centre().toLocation(),
				VillageCrowd.CROWD_RADIUS),
			village.centre().x(), village.centre().z());
	}

	/**
	 * The gate stands on the ring line at the given slot, opening toward the
	 * road. Its rotation is the ring slot's plus a half turn, because point
	 * structures are drawn with the outside on row one where ring pieces put
	 * it on their last row.
	 */
	private WorkSite.Candidate gateSite(final org.bukkit.World world,
		final PalisadeRing.RingModule slot) {

		final Location ground = com.adeptum.questai.utility.SpawnGround
			.findSurface(world, slot.x(), slot.z());
		if (ground == null) {
			return null;
		}

		final int rotation = Math.floorMod(slot.rotation() + 2, 4);
		final WorkSchematic gate = WorkSchematics.of(VillageWork.GATE);
		// The passage centre, grid (5, 3), lands on the ring at the slot
		final SchematicEntry anchor = WorkSchematic.rotate(
			new SchematicEntry(5, 0, 3, PaletteRole.AIR, null,
				BuildStage.SHELL),
			rotation, gate.getWidth(), gate.getDepth());
		return new WorkSite.Candidate(slot.x() + 2 - anchor.x(),
			ground.getBlockY(), slot.z() - anchor.z(), rotation);
	}

	/**
	 * The ring slot the palisade recorded as the gate opening, or null when
	 * no palisade stands yet. Tries that slot first, then the slots
	 * bracketing it outward, keeping the first one whose ground resolves.
	 */
	private PalisadeRing.RingModule gateRingSlot(final org.bukkit.World world,
		final WorkState state) {

		final WorkState.BuiltSite palisade = state == null ? null
			: state.getBuiltSites().get(VillageWork.PALISADE.ordinal());
		if (palisade == null) {
			return null;
		}
		final List<PalisadeRing.RingModule> ring = PalisadeRing.ring(
			(int) palisade.origin().x(), (int) palisade.origin().z());
		for (final int offset : GATE_SLOT_OFFSETS) {
			final PalisadeRing.RingModule slot = ring.get(
				Math.floorMod(PalisadeRing.GATE_INDEX + offset, ring.size()));
			if (com.adeptum.questai.utility.SpawnGround
				.findSurface(world, slot.x(), slot.z()) != null) {
				return slot;
			}
		}
		return null;
	}

	private void tick() {
		final long now = System.currentTimeMillis();
		final Map<String, WorkState> rows = worksStore.all();
		rows.forEach((rowId, state) -> tickRow(rowId, state, now));
		// A village taken into another leaves no row to mend
		mendCursors.keySet().retainAll(rows.keySet());
		mendRings.keySet().retainAll(rows.keySet());
	}

	/** One bad row must not stop every other village's works from ticking. */
	private void tickRow(final String rowId, final WorkState state,
		final long now) {

		try {
			settleHatch(rowId, state);
			tickOne(rowId, state, now);
		} catch (final RuntimeException e) {
			plugin.getLogger().log(Level.WARNING,
				"[VillageFortification] Skipping works row " + rowId, e);
		}
	}

	/** Palisade rows pulse on their own clock; everything else stages. */
	private void tickOne(final String rowId, final WorkState state,
		final long now) {

		if (buildable.contains(VillageWork.PALISADE)) {
			mendPalisade(rowId, state);
		}
		if (state.getSite() == null
			|| !buildable.contains(VillageWork.byTier(state.getTier()))) {
			return;
		}
		if (VillageWork.byTier(state.getTier()) == VillageWork.PALISADE) {
			if (now - state.getStageAt() >= pulseIntervalMillis) {
				pulse(rowId, state, now);
			}
			return;
		}
		if (now - state.getStageAt() >= stageIntervalMillis) {
			advance(rowId, state, now);
		}
	}

	private void advance(final String rowId, final WorkState state,
		final long now) {

		final VillageWork work = VillageWork.byTier(state.getTier());
		final WorkSchematic schematic = WorkSchematics.of(work);
		final Location site = siteLocation(state);
		if (schematic == null || site == null || !witnessed(site)
			|| !schematic.reach(site.getBlockX(), site.getBlockZ(),
				state.getRotation()).loadedIn(site.getWorld())) {
			return;
		}
		if (state.getStage() >= BuildStage.values().length) {
			// A row persisted past the last stage, most likely a crash
			// between placing it and recording the tier as complete
			worksStore.completeTier(rowId);
			return;
		}
		final BuildStage stage = BuildStage.values()[state.getStage()];
		place(site, state.getRotation(), stage, schematic);
		worksStore.advanceStage(rowId, now);

		if (stage == BuildStage.DETAIL) {
			finish(rowId, state, site, work, schematic);
		}
	}

	private static Location siteLocation(final WorkState state) {
		return state.getSite() == null ? null : state.getSite().toLocation();
	}

	/** Construction only proceeds where somebody can see it happen. */
	private boolean witnessed(final Location site) {
		if (!site.getWorld().isChunkLoaded(site.getBlockX() >> 4,
			site.getBlockZ() >> 4)) {

			return false;
		}
		return !Nearby.players(site, witnessRadius).isEmpty();
	}

	private static void place(final Location site, final int rotation,
		final BuildStage stage, final WorkSchematic schematic) {

		writeEntries(site.getWorld(), site.getBlockX(), site.getBlockY(),
			site.getBlockZ(), BiomePalette.forBiome(site.getBlock().getBiome()),
			laidOut(schematic, schematic.stage(stage), rotation),
			VillageFortification::replaceable);
	}

	/** The entries turned the way the plan lies, in the order they go in. */
	private static List<SchematicEntry> laidOut(final WorkSchematic schematic,
		final List<SchematicEntry> entries, final int rotation) {

		return entries.stream()
			.map(entry -> WorkSchematic.rotate(entry, rotation,
				schematic.getWidth(), schematic.getDepth()))
			.sorted(PlacementOrder.comparator()).toList();
	}

	/** Writes the entries from the origin given, into the blocks accepted. */
	private static void writeEntries(final org.bukkit.World world,
		final int x, final int y, final int z, final BiomePalette palette,
		final List<SchematicEntry> entries,
		final Predicate<org.bukkit.block.Block> accepted) {

		for (final SchematicEntry entry : entries) {
			final org.bukkit.block.Block block = world.getBlockAt(
				x + entry.x(), y + entry.y(), z + entry.z());
			if (!accepted.test(block)) {
				continue;
			}
			final org.bukkit.block.data.BlockData data =
				palette.resolve(entry.role(), entry.state());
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
	private static boolean replaceable(final org.bukkit.block.Block block) {
		return block.getType().isAir() || !block.getType().isSolid()
			|| block.getType() == org.bukkit.Material.DIRT_PATH
			|| com.adeptum.questai.utility.NaturalTerrain
				.isSurface(block.getType());
	}

	private void finish(final String rowId, final WorkState state,
		final Location site, final VillageWork work,
		final WorkSchematic schematic) {

		clearTemporaryWorks(site, state.getRotation(), schematic);
		celebrate(site, schematic);
		if (work == VillageWork.BELL_TOWER) {
			for (int ring = 1; ring <= 3; ring++) {
				Bukkit.getScheduler().runTaskLater(plugin,
					() -> site.getWorld().playSound(site,
						org.bukkit.Sound.BLOCK_BELL_USE, 1.0f, 1.0f),
					20L * ring);
			}
		}
		if (work == VillageWork.WATCHTOWER) {
			site.getWorld().spawnEntity(site.clone().add(4, 1, 8),
				org.bukkit.entity.EntityType.IRON_GOLEM);
		}
		payOff(rowId, work, site);
	}

	/**
	 * Moves the ladder up, seeds the memory, rewards the witnesses. The
	 * ladder moves first: a finish not on record pays out again next pulse.
	 * A memory that fails to take costs the witnesses nothing.
	 */
	/* default */ void payOff(final String rowId, final VillageWork work,
		final Location focus) {

		worksStore.completeTier(rowId);
		final List<Player> nearby = Nearby.players(focus, witnessRadius);
		try {
			recordMemory(focus, nearby, work);
		} catch (final RuntimeException e) {
			plugin.getLogger().log(Level.WARNING, "[VillageFortification] "
				+ "Could not record the raising of " + work.getDisplayName(), e);
		}
		for (final Player player : nearby) {
			try {
				reward(player, work);
			} catch (final RuntimeException e) {
				plugin.getLogger().log(Level.WARNING, "[VillageFortification] "
					+ "Could not reward " + player.getName() + " for "
					+ work.getDisplayName(), e);
			}
		}
	}

	/**
	 * Advances both ring fronts by up to {@link #MODULES_PER_PULSE} slots
	 * each, then checks whether the loop has closed.
	 */
	private void pulse(final String rowId, final WorkState state,
		final long now) {

		final Location centre = state.getSite().toLocation();
		if (centre == null || !witnessed(centre)) {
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
			payOff(rowId, VillageWork.PALISADE, centre);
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
	private void mendPalisade(final String rowId, final WorkState state) {
		final WorkState.BuiltSite palisade = state.getBuiltSites()
			.get(VillageWork.PALISADE.ordinal());
		if (palisade == null || state.getRingGaps().isEmpty()) {
			mendCursors.remove(rowId);
			mendRings.remove(rowId);
			return;
		}
		final Location centre = palisade.origin().toLocation();
		if (centre != null && witnessed(centre)) {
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
		final org.bukkit.World world,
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
		final SiteGround ground, final org.bukkit.World world,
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
		final org.bukkit.World world, final WorkState state,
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

		org.bukkit.World world() {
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
	private void capGap(final SiteGround ground, final org.bukkit.World world,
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
	private void standPost(final org.bukkit.World world,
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
		centre.getWorld().spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER,
			top, 40, 2.0, 2.0, 2.0);
		centre.getWorld().playSound(top,
			org.bukkit.Sound.ENTITY_VILLAGER_CELEBRATE, 1.0f, 1.0f);
	}

	/**
	 * Builds one ring slot. Returns false only when the slot's chunk is not
	 * loaded — that front simply waits for a wanderer to load it. Ground the
	 * wall cannot stand on becomes a recorded gap the front steps past.
	 */
	private boolean buildSlot(final PulseContext context, final int index,
		final boolean lastSlot) {

		final PalisadeRing.RingModule slot = context.ring().get(index);
		final org.bukkit.World world = context.world();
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
	private static boolean slotLoaded(final org.bukkit.World world,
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
		final org.bukkit.World world, final PalisadeRing.RingModule slot) {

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
		final org.bukkit.World world, final PalisadeRing.RingModule slot,
		final int baseY) {

		final org.bukkit.block.data.BlockData footing =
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

				final org.bukkit.block.Block block =
					world.getBlockAt(cell.x(), y, cell.z());
				if (replaceable(block)) {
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
		final org.bukkit.World world, final PalisadeRing.RingCell cell) {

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
	private static int ownFooting(final org.bukkit.World world,
		final PalisadeRing.RingCell cell) {

		final int top = world.getHighestBlockYAt(cell.x(), cell.z());
		int y = top;
		while (y > world.getMinHeight()
			&& isRingWork(world.getBlockAt(cell.x(), y, cell.z()))) {

			y--;
		}
		return y < top && replaceable(world.getBlockAt(cell.x(), y, cell.z()))
			? y + 1 : world.getMinHeight();
	}

	/** Wall stock that is not also ordinary ground the wall stands on. */
	private static boolean isRingWork(final org.bukkit.block.Block block) {
		return BuiltBlocks.ringMaterial(block.getType())
			&& !com.adeptum.questai.utility.NaturalTerrain
				.isSurface(block.getType());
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
		final org.bukkit.World world,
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
	private static void placePiece(final org.bukkit.World world,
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
		writeEntries(world, slot.x() - anchor.x(), baseY, slot.z() - anchor.z(),
			BiomePalette.forBiome(
				world.getBlockAt(slot.x(), baseY, slot.z()).getBiome()),
			laidOut(piece, entries, slot.rotation()),
			block -> replaceable(block) || GroundCover.isGrowth(block.getType()));
	}

	/** Opening the wall is loud and deliberate, not a silent swap. */
	private void demolishRingRun(final org.bukkit.World world,
		final PalisadeRing.RingModule slot, final int baseY) {

		final int[] along = slot.rotation() % 2 == 0
			? new int[] {1, 0} : new int[] {0, 1};
		clearRingCells(world, slot, along, baseY);
		closeRingCut(world, slot, along, baseY);
	}

	/** Breaks every palisade block standing across the gate's 9-wide run. */
	private void clearRingCells(final org.bukkit.World world,
		final PalisadeRing.RingModule slot, final int[] along,
		final int baseY) {

		for (int offset = -4; offset <= 4; offset++) {
			final int x = slot.x() + (2 + offset) * along[0];
			final int z = slot.z() + (2 + offset) * along[1];
			clearRingColumn(world, x, z, baseY);
		}
	}

	/** Breaks the palisade blocks standing in one column of the cut. */
	private static void clearRingColumn(final org.bukkit.World world,
		final int x, final int z, final int baseY) {

		for (int y = baseY - 1; y <= baseY + 5; y++) {
			final org.bukkit.block.Block block = world.getBlockAt(x, y, z);
			if (block.getType().isAir() || com.adeptum.questai.utility
				.NaturalTerrain.isSurface(block.getType())) {
				continue;
			}
			world.spawnParticle(org.bukkit.Particle.BLOCK,
				block.getLocation().add(0.5, 0.5, 0.5), 12,
				block.getBlockData());
			block.setType(org.bukkit.Material.AIR, false);
		}
	}

	/**
	 * Closes the cut with an end post one cell beyond each side of the run,
	 * flush with the gate's own base — the ground either side is under the
	 * wall the cut was opened in, so it cannot be measured for this.
	 */
	private void closeRingCut(final org.bukkit.World world,
		final PalisadeRing.RingModule slot, final int[] along,
		final int baseY) {

		for (final int side : new int[] {-5, 5}) {
			standPost(world, new PalisadeRing.RingCell(
				slot.x() + (2 + side) * along[0],
				slot.z() + (2 + side) * along[1]), slot.rotation(), () -> baseY);
		}
	}

	/** The whole plan visible at night, the moment the tier is funded. */
	private void placeStakeRing(final org.bukkit.World world,
		final StoredLocation centre) {

		final List<PalisadeRing.RingModule> ring = PalisadeRing.ring(
			(int) centre.x(), (int) centre.z());
		for (int i = 0; i < ring.size(); i += 2) {
			final PalisadeRing.RingModule slot = ring.get(i);
			if (!world.isChunkLoaded(slot.x() >> 4, slot.z() >> 4)) {
				continue;
			}
			final Location ground = com.adeptum.questai.utility.SpawnGround
				.findSurface(world, slot.x(), slot.z());
			if (ground == null) {
				continue;
			}
			// findSurface hands back the feet position, so this is the first
			// cell above the ground: a stake driven in, not floating over it
			world.getBlockAt(slot.x(), ground.getBlockY(), slot.z())
				.setType(org.bukkit.Material.OAK_FENCE, false);
			if (i % 4 == 0) {
				world.getBlockAt(slot.x(), ground.getBlockY() + 1, slot.z())
					.setType(org.bukkit.Material.LANTERN, false);
			}
		}
	}

	/**
	 * Pulls the survey stakes out of a slot's columns. This has to happen
	 * before the ground is measured: a stake caps the column it stands in, and
	 * a fence is not natural ground, so a staked slot would measure as
	 * unbuildable and be written off as a gap the wall never returns to.
	 */
	private static void pullStakes(final org.bukkit.World world,
		final PalisadeRing.RingModule slot) {

		for (int i = 0; i < PalisadeRing.length(slot.kind()); i++) {
			final PalisadeRing.RingCell cell = PalisadeRing.cell(slot, i);
			int y = stakeTop(world, cell);
			while (y >= 0 && isStake(world.getBlockAt(cell.x(), y, cell.z()))) {
				world.getBlockAt(cell.x(), y, cell.z())
					.setType(org.bukkit.Material.AIR, false);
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
	private static int stakeTop(final org.bukkit.World world,
		final PalisadeRing.RingCell cell) {

		final int top = world.getHighestBlockYAt(cell.x(), cell.z());
		int y = top;
		while (y > world.getMinHeight()
			&& isStake(world.getBlockAt(cell.x(), y, cell.z()))) {

			y--;
		}
		return y < top
			&& replaceable(world.getBlockAt(cell.x(), y, cell.z())) ? top : -1;
	}

	/** A stake is one of the fence posts and lanterns the survey planted. */
	private static boolean isStake(final org.bukkit.block.Block block) {
		return org.bukkit.Tag.FENCES.isTagged(block.getType())
			|| block.getType() == org.bukkit.Material.LANTERN;
	}

	/** The last stakes standing — those in the slots the wall skipped. */
	private static void sweepStakes(final org.bukkit.World world,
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

	/** The payoff moment: the village audibly enjoys its new structure. */
	private static void celebrate(final Location site,
		final WorkSchematic schematic) {

		final Location top = site.clone().add(schematic.getWidth() / 2.0,
			6, schematic.getDepth() / 2.0);
		site.getWorld().spawnParticle(org.bukkit.Particle.HAPPY_VILLAGER,
			top, 80, 3.0, 3.0, 3.0);
		site.getWorld().playSound(top,
			org.bukkit.Sound.ENTITY_VILLAGER_CELEBRATE, 1.0f, 1.0f);
	}

	/**
	 * What a finished project hands a witness. The skill is drawn now
	 * rather than baked in when the project starts, matching how selling a
	 * star fragment works, from the pool quests and fragment sales share.
	 * Deliberately no relic roll: relics stay tied to quests, chains and
	 * stars.
	 */
	private void reward(final Player player, final VillageWork work) {
		SkillXp.award(player,
			SkillXp.randomRewardSkill(ThreadLocalRandom.current()),
			work.getXpReward());
		player.sendMessage("§6The village raises " + work.getDisplayName()
			+ ", and remembers who paid for it.");

		final com.adeptum.questai.mob.MobDrops.GearRoll roll =
			com.adeptum.questai.mob.MobDrops.roll(ThreadLocalRandom.current(),
				work.getGearChance());
		if (roll == null) {
			return;
		}
		Inventories.giveOrDrop(player, mobForge.buildGear(roll));
	}

	/** Everyone present is remembered by everyone who lives there. */
	private void recordMemory(final Location site, final List<Player> nearby,
		final VillageWork work) {

		profileStore.recordWitnessed(
			Nearby.villagers(site, witnessRadius).stream()
				.map(org.bukkit.entity.Villager::getUniqueId).toList(),
			nearby.stream().map(Player::getUniqueId).toList(),
			MemoryEvent.Type.RAISED_WORKS, work.getMemoryTitle());
	}

	/** The staging, stakes and materials dump come down at the finish. */
	private void clearTemporaryWorks(final Location site, final int rotation,
		final WorkSchematic schematic) {

		for (final BuildStage stage : BuildStage.values()) {
			for (final SchematicEntry raw : schematic.stage(stage)) {
				if (!raw.temporary()) {
					continue;
				}
				final SchematicEntry entry = WorkSchematic.rotate(raw, rotation,
					schematic.getWidth(), schematic.getDepth());
				site.getWorld().getBlockAt(
					site.getBlockX() + entry.x(),
					site.getBlockY() + entry.y(),
					site.getBlockZ() + entry.z())
					.setType(org.bukkit.Material.AIR, false);
			}
		}
	}
}
