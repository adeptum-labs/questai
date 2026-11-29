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
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Chest;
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
	private static final String CARAVANS = "caravans";
	private static final String FILE_NAME = "placed-entities.yml";

	private final YamlFile file;
	private final Logger logger;
	private final List<Entry> entries = new ArrayList<>();

	public enum Kind { CHEST, HIDDEN_NPC, CARAVAN }

	/**
	 * A placed chest, hidden villager or caravan member. A chest keeps its
	 * quest's id, an entity its entity id; each is null for the other, and
	 * in a row written before it was kept.
	 */
	public record Entry(Kind kind, UUID worldId, int x, int y, int z,
		UUID questId, UUID entityId) {

		public Location toLocation() {
			final World world = Bukkit.getWorld(worldId);
			return world == null ? null
				: new Location(world, x + 0.5, y, z + 0.5);
		}
	}

	/**
	 * An entry too damaged to read cannot be found to be removed, so it is
	 * dropped rather than carried, and warned about, at every start.
	 */
	public PlacedEntityStore(final JavaPlugin plugin) {
		this.file = new YamlFile(plugin, FILE_NAME, this::writeTo);
		this.logger = plugin.getLogger();
		final YamlConfiguration cfg = file.load();
		read(cfg, CHESTS, Kind.CHEST);
		read(cfg, HIDDEN_NPCS, Kind.HIDDEN_NPC);
		read(cfg, CARAVANS, Kind.CARAVAN);
	}

	private void read(final YamlConfiguration cfg, final String path,
		final Kind kind) {

		for (final Object item : cfg.getList(path, List.of())) {
			try {
				entries.add(entry(kind, (Map<?, ?>) item));
			} catch (final RuntimeException e) {
				logger.log(Level.WARNING, "Dropping malformed " + path
					+ " entry " + item + " in " + FILE_NAME, e);
				file.markDirty();
			}
		}
	}

	/** Writes any change still waiting for its save; for shutdown. */
	public void flush() {
		file.flush();
	}

	public void recordChest(final Location loc, final UUID questId) {
		record(Kind.CHEST, loc, questId, null);
	}

	public void recordHiddenNpc(final Location loc, final UUID entityId) {
		record(Kind.HIDDEN_NPC, loc, null, entityId);
	}

	/**
	 * Records a caravan's trader or llama. None of them is saved with its
	 * chunk, but a crash can leave one in a chunk that stays loaded.
	 */
	public void recordCaravan(final Location loc, final UUID entityId) {
		record(Kind.CARAVAN, loc, null, entityId);
	}

	public void forgetCaravan(final UUID entityId) {
		forgetIf(e -> e.kind() == Kind.CARAVAN && entityId.equals(e.entityId()));
	}

	private void record(final Kind kind, final Location loc,
		final UUID questId, final UUID entityId) {

		if (loc == null || loc.getWorld() == null) {
			return;
		}
		entries.add(new Entry(kind, loc.getWorld().getUID(), loc.getBlockX(),
			loc.getBlockY(), loc.getBlockZ(), questId, entityId));
		file.markDirty();
	}

	public void forget(final Kind kind, final Location loc) {
		if (loc != null && loc.getWorld() != null) {
			forgetIf(e -> isAt(e, kind, loc));
		}
	}

	/**
	 * Removes the quest's chest, loot and all, if it still stands. A quest
	 * whose ground was still loading placed none, and a chest in a chunk not
	 * loaded stays on record until the chunk loads: looking at its block
	 * here would load the chunk, or generate it, on the server thread.
	 */
	public void removeChest(final Location loc, final UUID questId) {
		final boolean placed = entries.stream()
			.anyMatch(e -> isAt(e, Kind.CHEST, loc) && questId.equals(e.questId()));
		if (placed && loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4,
			loc.getBlockZ() >> 4)) {

			removeTreasureChest(loc, questId);
			forget(Kind.CHEST, loc);
		}
	}

	/**
	 * Removes the chests on record in a chunk just loaded whose quest is no
	 * longer on: the ones its quest's end left standing, unloaded then.
	 */
	public void removeChestsLeftIn(final Chunk chunk, final Predicate<UUID> live) {
		final List<Entry> left = entries.stream()
			.filter(e -> e.kind() == Kind.CHEST
				&& e.worldId().equals(chunk.getWorld().getUID())
				&& e.x() >> 4 == chunk.getX() && e.z() >> 4 == chunk.getZ()
				&& !live.test(e.questId()))
			.toList();
		for (final Entry entry : left) {
			removeTreasureChest(entry.toLocation(), entry.questId());
			forgetIf(entry::equals);
		}
	}

	/**
	 * Removes a treasure chest and its loot, but only while the block is
	 * still the chest the quest placed: tagged with the quest's id, or, if
	 * recorded before chests were tagged, any chest still there untagged.
	 * Only its own half is cleared: a chest placed beside it shares one
	 * inventory with it, which holds that chest's contents too.
	 */
	private static boolean removeTreasureChest(final Location loc,
		final UUID questId) {

		if (!(loc.getBlock().getState() instanceof Chest chest)
			|| !Objects.equals(QuestTags.questIdOf(chest), questId)) {
			return false;
		}
		chest.getBlockInventory().clear();
		loc.getBlock().setType(Material.AIR);
		return true;
	}

	public void forgetHiddenNpc(final UUID entityId) {
		forgetIf(e -> entityId.equals(e.entityId()));
	}

	/**
	 * Removes the hidden villager recorded here if its entity is loaded,
	 * and forgets it then. One not loaded stays on record: no lookup finds
	 * it, so it goes when its entities load. Removed only once forgotten:
	 * a removal is heard of at once, and forgets the villager too.
	 */
	public void removeHiddenNpc(final Location loc) {
		if (loc == null || loc.getWorld() == null) {
			return;
		}
		final List<Entry> here = entries.stream()
			.filter(e -> isAt(e, Kind.HIDDEN_NPC, loc)).toList();
		for (final Entry entry : here) {
			final Entity entity = Bukkit.getEntity(entry.entityId());
			if (entity != null) {
				forgetIf(entry::equals);
				entity.remove();
			}
		}
	}

	private static boolean isAt(final Entry e, final Kind kind,
		final Location loc) {

		return e.kind() == kind && e.worldId().equals(loc.getWorld().getUID())
			&& e.x() == loc.getBlockX() && e.y() == loc.getBlockY()
			&& e.z() == loc.getBlockZ();
	}

	private void forgetIf(final Predicate<Entry> condition) {
		if (entries.removeIf(condition)) {
			file.markDirty();
		}
	}

	/**
	 * Removes every persisted chest, hidden NPC and caravan from the world. Typically run
	 * once at onEnable before the player can interact with orphan leftovers.
	 * Every row goes: a hidden villager whose entities are not loaded is
	 * tagged with a quest no longer on, and goes by that tag when they load.
	 */
	public int sweepOrphans() {
		if (entries.isEmpty()) {
			return 0;
		}
		final List<Entry> swept = List.copyOf(entries);
		entries.clear();
		file.markDirty();
		int removed = 0;
		for (final Entry entry : swept) {
			final Location loc = entry.toLocation();
			if (loc != null) {
				removed += sweep(entry, loc);
			}
		}
		return removed;
	}

	private static int sweep(final Entry entry, final Location loc) {
		if (entry.kind() == Kind.CHEST) {
			return removeTreasureChest(loc, entry.questId()) ? 1 : 0;
		}
		if (entry.entityId() == null) {
			return removeHiddenNpcsNear(loc);
		}
		final Entity entity = Bukkit.getEntity(entry.entityId());
		if (entity == null) {
			return 0;
		}
		entity.remove();
		return 1;
	}

	/**
	 * Removes all hidden quest NPC villagers within a small radius of the
	 * given location: the one way to find those recorded before their id
	 * was kept.
	 *
	 * @return the number of removed entities
	 */
	private static int removeHiddenNpcsNear(final Location loc) {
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
			((Number) item.get("z")).intValue(),
			idOf(item.get("quest")), idOf(item.get("entity")));
	}

	private static UUID idOf(final Object id) {
		return id == null ? null : UUID.fromString(String.valueOf(id));
	}

	private void writeTo(final YamlConfiguration cfg) {
		cfg.set(CHESTS, serialize(Kind.CHEST));
		cfg.set(HIDDEN_NPCS, serialize(Kind.HIDDEN_NPC));
		cfg.set(CARAVANS, serialize(Kind.CARAVAN));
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
			if (e.questId() != null) {
				row.put("quest", e.questId().toString());
			}
			if (e.entityId() != null) {
				row.put("entity", e.entityId().toString());
			}
			out.add(row);
		}
		return out;
	}
}
