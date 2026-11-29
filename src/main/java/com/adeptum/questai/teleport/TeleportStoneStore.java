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

package com.adeptum.questai.teleport;

import com.adeptum.questai.utility.YamlFile;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Which villages have a teleport stone out in the world, persisted to
 * teleport-stones.yml.
 *
 * <p>Exactly one stone per village may exist at a time, and a scan of the
 * live world cannot answer that on its own: a stone in a chest, in an
 * unloaded chunk, or in the pocket of a player who has logged off is
 * invisible to it, and a village asked while the holder is away would
 * cheerfully hand out a second. Writing the issue down is what makes the
 * rule hold across all of those.
 *
 * <p>A record is only given up when the stone is seen to be genuinely
 * destroyed, so the village can issue a replacement for one lost to lava or
 * a despawn. Records the store never heard of — stones that predate it, or
 * that surface from a chest — are adopted on sight rather than treated as
 * free, because the safe failure is a village that will not re-issue, not
 * one that issues twice.
 *
 * <p>Not thread-safe: call it from the server thread only.
 */
public final class TeleportStoneStore {

	private static final String ROOT = "stones";

	private final YamlFile file;
	/** Village row id to who it was issued to, and when. */
	private final Map<String, Entry> issued = new HashMap<>();

	public TeleportStoneStore(final JavaPlugin plugin) {
		this.file = new YamlFile(plugin, "teleport-stones.yml", this::writeTo);
		file.readRows(file.load(), ROOT, this::loadRow);
	}

	/** Writes any change still waiting for its save; for shutdown. */
	public void flush() {
		file.flush();
	}

	/**
	 * Whether this village's stone is already out in the world. A record
	 * that could not be read still says it is.
	 */
	public boolean issued(final String rowId) {
		return rowId != null
			&& (issued.containsKey(rowId) || file.keeps(ROOT + "." + rowId));
	}

	/** How many villages have a stone out; the enable log reports this. */
	public int size() {
		return issued.size();
	}

	/** Writes down that this village has handed its stone to this player. */
	public void issue(final String rowId, final UUID holder) {
		issueAt(rowId, holder, System.currentTimeMillis());
	}

	void issueAt(final String rowId, final UUID holder,
		final long at) {

		if (rowId == null) {
			return;
		}
		issued.put(rowId, new Entry(holder, at));
		file.markDirty();
	}

	/**
	 * Takes a stone the store had not heard of onto the books, naming who
	 * turned out to be carrying it. Answers whether this was news, so a
	 * scan can report what it adopted without asking twice.
	 */
	public boolean adopt(final String rowId, final UUID holder) {
		if (rowId == null || issued.containsKey(rowId)) {
			return false;
		}
		issue(rowId, holder);
		return true;
	}

	/** Gives up a village's stone, freeing it to issue another. */
	public void release(final String rowId) {
		if (rowId == null) {
			return;
		}
		file.forget(ROOT + "." + rowId);
		if (issued.remove(rowId) != null) {
			file.markDirty();
		}
	}

	/**
	 * Folds one village's stone record into another's, keeping whichever
	 * was issued first. A village may only have one stone out, and the
	 * later holder's item now aliases onto the survivor.
	 */
	public void merge(final String fromId, final String intoId) {
		if (fromId == null || intoId == null || fromId.equals(intoId)) {
			return;
		}
		final boolean unreadable = file.keeps(ROOT + "." + fromId);
		file.forget(ROOT + "." + fromId);
		final Entry from = issued.remove(fromId);
		if (from == null) {
			if (unreadable && !issued(intoId)) {
				issue(intoId, null);
			}
			return;
		}
		issued.merge(intoId, from,
			(into, incoming) -> into.at() <= incoming.at() ? into : incoming);
		file.markDirty();
	}

	/**
	 * A row with an unreadable holder is still a row: the village issued a
	 * stone, and forgetting that because the name is corrupt would let it
	 * issue a second one.
	 */
	private void loadRow(final String rowId, final ConfigurationSection row) {
		issued.put(rowId, new Entry(readHolder(row.getString("holder")),
			row.getLong("at")));
	}

	private static UUID readHolder(final String raw) {
		if (raw == null) {
			return null;
		}
		try {
			return UUID.fromString(raw);
		} catch (final IllegalArgumentException e) {
			return null;
		}
	}

	private void writeTo(final YamlConfiguration cfg) {
		for (final Map.Entry<String, Entry> row : issued.entrySet()) {
			final String path = ROOT + "." + row.getKey();
			final UUID holder = row.getValue().holder();
			cfg.set(path + ".holder", holder == null ? null : holder.toString());
			cfg.set(path + ".at", row.getValue().at());
		}
	}

	/** One issued stone: who took it, and when they did. */
	private record Entry(UUID holder, long at) {
	}
}
