package com.adeptum.questai.fortify;

import com.adeptum.questai.SubPlugin;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.utility.Nearby;
import com.adeptum.questai.utility.SpawnGround;
import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageCrowd;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Level;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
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
	// Tried in this order from the recorded gate index: the line itself,
	// then the slots bracketing it outward, so a puddle at the exact gate
	// line does not block the gate forever
	private static final int[] GATE_SLOT_OFFSETS =
		{0, 1, -1, 2, -2, 3, -3, 4, -4};

	private final JavaPlugin plugin;
	private final VillageRegistry registry;
	private final VillageWorksStore worksStore;
	private final boolean enabled;
	private final long stageIntervalMillis;
	private final long pulseIntervalMillis;
	private final double witnessRadius;
	private final WorkPayoff payoff;
	private final PalisadeBuilder palisade;
	/** The tiers whose drawings can be written, found at the start. */
	private final Set<VillageWork> buildable = EnumSet.noneOf(VillageWork.class);
	/** Rows whose watchtower hatch has been looked at since the start. */
	private final Set<String> hatchesSettled = new HashSet<>();
	private BukkitTask task;

	public VillageFortification(final JavaPlugin plugin,
		final VillageRegistry registry, final VillageWorksStore worksStore,
		final VillagerProfileStore profileStore, final MobForge mobForge) {

		this.plugin = plugin;
		this.registry = registry;
		this.worksStore = worksStore;
		this.enabled =
			plugin.getConfig().getBoolean("villages.fortify.enabled", true);
		this.stageIntervalMillis = plugin.getConfig()
			.getLong("villages.fortify.stage-interval-seconds", 300L) * 1000L;
		this.pulseIntervalMillis = plugin.getConfig()
			.getLong("villages.fortify.pulse-interval-seconds", 60L) * 1000L;
		this.witnessRadius =
			plugin.getConfig().getDouble("villages.fortify.witness-radius", 96.0);
		this.payoff = new WorkPayoff(plugin, worksStore, profileStore, mobForge,
			witnessRadius);
		this.palisade = new PalisadeBuilder(worksStore, payoff, this::witnessed);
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
				? PalisadeBuilder.PIECES : Stream.ofNullable(WorkSchematics.of(work)).toList();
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
		palisade.forgetMends();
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

		final World world = player.getWorld();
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
			palisade.demolishRingRun(player.getWorld(), gateSlot, site.baseY());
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
	private static void clearAndLevel(final World world,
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
		palisade.placeStakeRing(player.getWorld(), centre);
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
	private WorkSite.Candidate gateSite(final World world,
		final PalisadeRing.RingModule slot) {

		final Location ground =
			SpawnGround.findSurface(world, slot.x(), slot.z());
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
	private PalisadeRing.RingModule gateRingSlot(final World world,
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
			if (SpawnGround.findSurface(world, slot.x(), slot.z()) != null) {
				return slot;
			}
		}
		return null;
	}

	private void tick() {
		final long now = System.currentTimeMillis();
		final Map<String, WorkState> rows = worksStore.all();
		rows.forEach((rowId, state) -> tickRow(rowId, state, now));
		palisade.forgetMendsBut(rows.keySet());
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
			palisade.mend(rowId, state);
		}
		if (state.getSite() == null
			|| !buildable.contains(VillageWork.byTier(state.getTier()))) {
			return;
		}
		if (VillageWork.byTier(state.getTier()) == VillageWork.PALISADE) {
			if (now - state.getStageAt() >= pulseIntervalMillis) {
				palisade.pulse(rowId, state, now);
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
			payoff.finish(rowId, state, site, work, schematic);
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

		WorkBlocks.write(site.getWorld(), site.getBlockX(), site.getBlockY(),
			site.getBlockZ(), BiomePalette.forBiome(site.getBlock().getBiome()),
			WorkBlocks.laidOut(schematic, schematic.stage(stage), rotation),
			WorkBlocks::replaceable);
	}

}
