package com.adeptum.questai.reputation;

import com.adeptum.questai.utility.YamlFile;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Every village's ledger of standing per player, persisted to
 * village-reputation.yml.
 *
 * <p>Rows are keyed by the village-names row id, the same key the works
 * store uses, so a village's opinion follows the thing that carries its
 * name. Mending is applied lazily from the stored timestamp — reading
 * computes the softened view, writing folds it in and re-stamps.
 *
 * <p>Not thread-safe: call it from the server thread only.
 */
public final class VillageReputationStore {

	private static final String ROOT = "reputation";

	private final YamlFile file;
	private final Map<String, Map<UUID, Entry>> villages = new HashMap<>();

	public VillageReputationStore(final JavaPlugin plugin) {
		this.file = new YamlFile(plugin, "village-reputation.yml", this::writeTo);
		final YamlConfiguration config = file.load();
		// Entry by entry: one bad standing must not unload its village's others
		file.readRows(config, ROOT, (rowId, row) -> file.readRows(config,
			ROOT + "." + rowId,
			(playerId, entry) -> loadEntry(rowId, playerId, entry)));
	}

	/** Writes any change still waiting for its save; for shutdown. */
	public void flush() {
		file.flush();
	}

	/** The mended standing, without writing; zero for strangers. */
	public int get(final String rowId, final UUID playerId) {
		return getAt(rowId, playerId, System.currentTimeMillis());
	}

	/**
	 * Applies a change on top of the mended standing and saves it.
	 *
	 * @return the new standing
	 */
	public int adjust(final String rowId, final UUID playerId,
		final int delta) {

		return adjustAt(rowId, playerId, delta, System.currentTimeMillis());
	}

	int getAt(final String rowId, final UUID playerId,
		final long now) {

		final Map<UUID, Entry> players = villages.get(rowId);
		final Entry entry = players == null ? null : players.get(playerId);
		if (entry == null) {
			return 0;
		}
		return Reputation.mend(entry.value(), now - entry.at());
	}

	int adjustAt(final String rowId, final UUID playerId,
		final int delta, final long now) {

		final int value =
			Reputation.clamp(getAt(rowId, playerId, now) + delta);
		villages.computeIfAbsent(rowId, key -> new HashMap<>())
			.put(playerId, new Entry(value, now));
		file.markDirty();
		return value;
	}

	/** How many players this village holds an opinion of. */
	public int playerCount(final String rowId) {
		final Map<UUID, Entry> players = villages.get(rowId);
		return players == null ? 0 : players.size();
	}

	/** Folds one village's ledger into another's. */
	public void merge(final String fromId, final String intoId) {
		mergeAt(fromId, intoId, System.currentTimeMillis());
	}

	/**
	 * Sums what each side is worth at one instant rather than adding the
	 * stored values, which are only true as of their own timestamps and
	 * would otherwise carry decay that has not yet happened.
	 */
	void mergeAt(final String fromId, final String intoId,
		final long now) {

		if (fromId == null || intoId == null || fromId.equals(intoId)) {
			return;
		}
		file.forget(ROOT + "." + fromId);
		final Map<UUID, Entry> from = villages.remove(fromId);
		if (from == null || from.isEmpty()) {
			return;
		}
		foldInto(from, intoId, now);
		file.markDirty();
	}

	/**
	 * Mends each of the departing row's entries to this instant and sums
	 * it onto the survivor's, one player at a time.
	 */
	private void foldInto(final Map<UUID, Entry> from, final String intoId,
		final long now) {

		final Map<UUID, Entry> into =
			villages.computeIfAbsent(intoId, key -> new HashMap<>());
		for (final Map.Entry<UUID, Entry> player : from.entrySet()) {
			final int carried = Reputation.mend(player.getValue().value(),
				now - player.getValue().at());
			final int value = Reputation.clamp(
				getAt(intoId, player.getKey(), now) + carried);
			into.put(player.getKey(), new Entry(value, now));
		}
	}

	private void loadEntry(final String rowId, final String playerId,
		final ConfigurationSection entry) {

		final UUID player = UUID.fromString(playerId);
		final Entry standing = new Entry(
			Reputation.clamp(YamlFile.readInt(entry, "value")),
			YamlFile.readLong(entry, "at"));
		villages.computeIfAbsent(rowId, key -> new HashMap<>())
			.put(player, standing);
	}

	private void writeTo(final YamlConfiguration cfg) {
		villages.forEach((rowId, players) -> players.forEach(
			(playerId, entry) -> {
				final String base = ROOT + "." + rowId + "." + playerId;
				cfg.set(base + ".value", entry.value());
				cfg.set(base + ".at", entry.at());
			}));
	}

	/** One player's stored standing and when it was last touched. */
	private record Entry(int value, long at) {
	}
}
