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

package com.adeptum.questai.quest;

import com.adeptum.questai.utility.YamlFile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Persists locations of quest-placed chests and hidden NPCs between sessions
 * so they can be cleaned up after a hard shutdown, crash, or /stop where the
 * in-memory quest state was lost before cleanup could run.
 *
 * <p>Not thread-safe: call it from the server thread only.
 */
public final class PlacedEntityStore {

	private static final String CHESTS = "chests";
	private static final String HIDDEN_NPCS = "hidden-npcs";

	private final YamlFile file;
	private final List<Entry> entries = new ArrayList<>();

	public enum Kind { CHEST, HIDDEN_NPC }

	public record Entry(Kind kind, UUID worldId, int x, int y, int z) {
		public Location toLocation() {
			final World world = Bukkit.getWorld(worldId);
			return world == null ? null
				: new Location(world, x + 0.5, y, z + 0.5);
		}
	}

	public PlacedEntityStore(final JavaPlugin plugin) {
		this.file = new YamlFile(plugin, "placed-entities.yml", this::writeTo);
		final YamlConfiguration cfg = file.load();
		file.readItems(cfg, CHESTS, item -> entries.add(entry(Kind.CHEST, item)));
		file.readItems(cfg, HIDDEN_NPCS,
			item -> entries.add(entry(Kind.HIDDEN_NPC, item)));
	}

	/** Writes any change still waiting for its save; for shutdown. */
	public void flush() {
		file.flush();
	}

	public void record(final Kind kind, final Location loc) {
		if (loc == null || loc.getWorld() == null) {
			return;
		}
		entries.add(new Entry(kind, loc.getWorld().getUID(),
			loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
		file.markDirty();
	}

	public void forget(final Kind kind, final Location loc) {
		if (loc == null || loc.getWorld() == null) {
			return;
		}
		final UUID worldId = loc.getWorld().getUID();
		final int bx = loc.getBlockX();
		final int by = loc.getBlockY();
		final int bz = loc.getBlockZ();
		final boolean removed = entries.removeIf(e -> e.kind() == kind
			&& e.worldId().equals(worldId) && e.x() == bx && e.y() == by
			&& e.z() == bz);
		if (removed) {
			file.markDirty();
		}
	}

	/**
	 * Removes every persisted chest/hidden NPC from the world. Typically run
	 * once at onEnable before the player can interact with orphan leftovers.
	 * An entry too damaged to read cannot be found to be removed, and is
	 * dropped rather than carried, and warned about, at every start.
	 */
	public int sweepOrphans() {
		file.forget(CHESTS);
		file.forget(HIDDEN_NPCS);
		if (entries.isEmpty()) {
			return 0;
		}
		int swept = 0;
		for (final Entry entry : new ArrayList<>(entries)) {
			final Location loc = entry.toLocation();
			if (loc == null) {
				continue;
			}
			if (entry.kind() == Kind.CHEST) {
				if (loc.getBlock().getType() == Material.CHEST) {
					loc.getBlock().setType(Material.AIR);
					swept++;
				}
			} else if (entry.kind() == Kind.HIDDEN_NPC) {
				swept += removeHiddenNpcsNear(loc);
			}
		}
		entries.clear();
		file.markDirty();
		return swept;
	}

	/**
	 * Removes all hidden quest NPC villagers within a small radius of the
	 * given location.
	 *
	 * @return the number of removed entities
	 */
	public static int removeHiddenNpcsNear(final Location loc) {
		int removed = 0;
		for (final Entity e : loc.getWorld().getNearbyEntities(loc, 5, 5, 5)) {
			if (e instanceof Villager && hasHiddenName(e)) {
				e.remove();
				removed++;
			}
		}
		return removed;
	}

	private static boolean hasHiddenName(final Entity entity) {
		final String name = entity.getCustomName();
		return name != null && name.contains("Hidden NPC");
	}

	private static Entry entry(final Kind kind, final Map<?, ?> item) {
		return new Entry(kind,
			UUID.fromString(String.valueOf(item.get("world"))),
			((Number) item.get("x")).intValue(),
			((Number) item.get("y")).intValue(),
			((Number) item.get("z")).intValue());
	}

	private void writeTo(final YamlConfiguration cfg) {
		cfg.set(CHESTS, serialize(Kind.CHEST));
		cfg.set(HIDDEN_NPCS, serialize(Kind.HIDDEN_NPC));
	}

	private List<Map<String, Object>> serialize(final Kind kind) {
		final List<Map<String, Object>> out = new ArrayList<>();
		for (final Entry e : entries) {
			if (e.kind() != kind) {
				continue;
			}
			final Map<String, Object> row = new LinkedHashMap<>();
			row.put("world", e.worldId().toString());
			row.put("x", e.x());
			row.put("y", e.y());
			row.put("z", e.z());
			out.add(row);
		}
		return out;
	}
}
