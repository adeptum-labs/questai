package com.adeptum.questai.fortify;

import com.adeptum.questai.utility.YamlFile;
import com.adeptum.questai.villager.StoredLocation;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Construction progress per village, persisted to village-works.yml.
 *
 * <p>Rows are keyed by the village-names row id rather than by a cell, so a
 * village's buildings follow the thing that carries its name. Two villages can
 * share a 64-block cell, which is why cell keying is wrong here.
 *
 * <p>Not thread-safe: call it from the server thread only.
 */
public final class VillageWorksStore {

	private static final String ROOT = "works";

	private final YamlFile file;
	private final Map<String, WorkState> states = new HashMap<>();

	public VillageWorksStore(final JavaPlugin plugin) {
		this.file = new YamlFile(plugin, "village-works.yml", this::writeTo);
		file.readRows(file.load(), ROOT,
			(rowId, row) -> states.put(rowId, loadState(row)));
	}

	/** Writes any change still waiting for its save; for shutdown. */
	public void flush() {
		file.flush();
	}

	/** The state for this village, or null when it has never been touched. */
	public WorkState get(final String rowId) {
		return states.get(rowId);
	}

	/** How far up its ladder the village has built; nothing for one untouched. */
	public int tierOf(final String rowId) {
		final WorkState state = states.get(rowId);
		return state == null ? 0 : state.getTier();
	}

	/** Every known village's state, for the build scheduler to walk. */
	public Map<String, WorkState> all() {
		return Map.copyOf(states);
	}

	/**
	 * Which village's works stand at this block, or null when none do.
	 * Asked of the works themselves rather than of a claim radius around a
	 * village centre: the ring's far corners lie further out than any such
	 * radius reaches, and a wall nobody owns is a wall nobody may be blamed
	 * for pulling down.
	 */
	public WorksHit worksAt(final UUID worldId, final int x,
		final int y, final int z) {

		for (final Map.Entry<String, WorkState> row : states.entrySet()) {
			final BuiltBlocks.Hit hit =
				BuiltBlocks.hit(row.getValue(), worldId, x, y, z);
			if (hit != BuiltBlocks.Hit.NONE) {
				return new WorksHit(row.getKey(), hit);
			}
		}
		return null;
	}

	/** Whose works were struck, and which part of them. */
	public record WorksHit(String rowId, BuiltBlocks.Hit hit) {
	}

	/**
	 * Whether the file holds this village's works but they could not be
	 * read, and so cannot be told from works never begun.
	 */
	public boolean unreadable(final String rowId) {
		return file.keeps(ROOT + "." + rowId);
	}

	/** Adds material toward the active project. */
	public void donate(final String rowId, final String role,
		final int amount) {

		if (amount <= 0) {
			return;
		}
		final WorkState state =
			states.computeIfAbsent(rowId, key -> new WorkState());
		state.getTally().merge(role, amount, Integer::sum);
		file.markDirty();
	}

	/** Records where the funded project will stand and how it is turned. */
	public void beginBuild(final String rowId,
		final StoredLocation site, final int rotation) {

		final WorkState state =
			states.computeIfAbsent(rowId, key -> new WorkState());
		state.setSite(site);
		state.setRotation(rotation);
		state.setStage(0);
		state.setStageAt(System.currentTimeMillis());
		file.markDirty();
	}

	/** Marks one more construction stage as standing. */
	public void advanceStage(final String rowId, final long now) {
		final WorkState state = states.get(rowId);
		if (state == null) {
			return;
		}
		state.setStage(state.getStage() + 1);
		state.setStageAt(now);
		file.markDirty();
	}

	/** Records how far each palisade front has got; stamps the pulse clock. */
	public void advanceFronts(final String rowId,
		final int forward, final int backward, final long now) {

		final WorkState state = states.get(rowId);
		if (state == null) {
			return;
		}
		state.setFrontForward(forward);
		state.setFrontBackward(backward);
		state.setStageAt(now);
		file.markDirty();
	}

	/** Remembers a ring slot the wall must forever skip. */
	public void recordGap(final String rowId, final int index) {
		final WorkState state = states.get(rowId);
		if (state == null || state.getRingGaps().contains(index)) {
			return;
		}
		state.getRingGaps().add(index);
		file.markDirty();
	}

	/** Forgets a skipped ring slot, once the wall has caught up with it. */
	public void clearGap(final String rowId, final int index) {
		final WorkState state = states.get(rowId);
		// Removes the slot number, not the list position at that number
		if (state == null || !state.getRingGaps().remove(Integer.valueOf(index))) {
			return;
		}
		file.markDirty();
	}

	/** Moves the village up a rung and clears the finished project. */
	public void completeTier(final String rowId) {
		final WorkState state = states.get(rowId);
		if (state == null) {
			return;
		}
		if (state.getSite() != null) {
			state.getBuiltSites().put(state.getTier(),
				new WorkState.BuiltSite(state.getSite(), state.getRotation()));
		}
		state.setTier(state.getTier() + 1);
		state.setStage(0);
		state.setStageAt(0L);
		state.setSite(null);
		state.setRotation(0);
		state.getTally().clear();
		file.markDirty();
	}

	/**
	 * Folds one village's works into another's: the tallies add up, and the
	 * further-advanced tier is the one the merged village has reached.
	 * Where both had a build under way the survivor's is kept, since its
	 * ring is already staked out on the ground.
	 */
	public void merge(final String fromId, final String intoId) {
		if (fromId == null || intoId == null || fromId.equals(intoId)) {
			return;
		}
		file.forget(ROOT + "." + fromId);
		final WorkState from = states.remove(fromId);
		if (from == null) {
			return;
		}
		final WorkState into = states.putIfAbsent(intoId, from);
		if (into != null) {
			foldInto(from, into);
		}
		file.markDirty();
	}

	/**
	 * Combines a departing row's tally, tier and finished sites onto the
	 * survivor's, leaving the survivor's in-flight build untouched. A
	 * palisade taken over brings the gaps the mend pass works down, unless
	 * the survivor is raising a ring of its own.
	 */
	private static void foldInto(final WorkState from, final WorkState into) {
		final int palisade = VillageWork.PALISADE.ordinal();
		final boolean raisingOwnRing =
			into.getTier() == palisade && into.getSite() != null;
		if (!raisingOwnRing && !into.getBuiltSites().containsKey(palisade)
			&& from.getBuiltSites().containsKey(palisade)) {

			into.getRingGaps().addAll(from.getRingGaps());
		}
		from.getTally().forEach((role, amount) ->
			into.getTally().merge(role, amount, Integer::sum));
		into.setTier(Math.max(into.getTier(), from.getTier()));
		from.getBuiltSites().forEach(into.getBuiltSites()::putIfAbsent);
	}

	private static WorkState loadState(final ConfigurationSection row) {
		final WorkState state = new WorkState();
		state.setTier(YamlFile.readInt(row, "tier"));
		state.setStage(YamlFile.readInt(row, "stage"));
		state.setStageAt(YamlFile.readLong(row, "stageAt"));
		state.setRotation(YamlFile.readInt(row, "rotation"));

		final ConfigurationSection site = row.getConfigurationSection("site");
		if (site != null) {
			state.setSite(new StoredLocation(
				UUID.fromString(site.getString("world")),
				YamlFile.readDouble(site, "x"), YamlFile.readDouble(site, "y"),
				YamlFile.readDouble(site, "z")));
		}

		final ConfigurationSection tally = row.getConfigurationSection("tally");
		if (tally != null) {
			for (final String role : tally.getKeys(false)) {
				state.getTally().put(role, YamlFile.readInt(tally, role));
			}
		}

		state.setFrontForward(YamlFile.readInt(row, "frontForward"));
		state.setFrontBackward(YamlFile.readInt(row, "frontBackward"));
		state.getRingGaps().addAll(row.getIntegerList("ringGaps"));

		final ConfigurationSection built = row.getConfigurationSection("built");
		if (built != null) {
			for (final String tier : built.getKeys(false)) {
				final ConfigurationSection entry =
					built.getConfigurationSection(tier);
				state.getBuiltSites().put(Integer.parseInt(tier),
					new WorkState.BuiltSite(new StoredLocation(
						UUID.fromString(entry.getString("world")),
						YamlFile.readDouble(entry, "x"),
						YamlFile.readDouble(entry, "y"),
						YamlFile.readDouble(entry, "z")),
						YamlFile.readInt(entry, "rotation")));
			}
		}
		return state;
	}

	private void writeTo(final YamlConfiguration cfg) {
		states.forEach((rowId, state) -> {
			final String base = ROOT + "." + rowId;
			cfg.set(base + ".tier", state.getTier());
			cfg.set(base + ".stage", state.getStage());
			cfg.set(base + ".stageAt", state.getStageAt());
			cfg.set(base + ".rotation", state.getRotation());
			if (state.getSite() != null) {
				cfg.set(base + ".site.world", state.getSite().worldId().toString());
				cfg.set(base + ".site.x", state.getSite().x());
				cfg.set(base + ".site.y", state.getSite().y());
				cfg.set(base + ".site.z", state.getSite().z());
			}
			state.getTally().forEach((role, amount) ->
				cfg.set(base + ".tally." + role, amount));
			state.getBuiltSites().forEach((tier, built) -> {
				final String key = base + ".built." + tier;
				cfg.set(key + ".world", built.origin().worldId().toString());
				cfg.set(key + ".x", built.origin().x());
				cfg.set(key + ".y", built.origin().y());
				cfg.set(key + ".z", built.origin().z());
				cfg.set(key + ".rotation", built.rotation());
			});
			cfg.set(base + ".frontForward", state.getFrontForward());
			cfg.set(base + ".frontBackward", state.getFrontBackward());
			if (!state.getRingGaps().isEmpty()) {
				cfg.set(base + ".ringGaps", state.getRingGaps());
			}
		});
	}
}
