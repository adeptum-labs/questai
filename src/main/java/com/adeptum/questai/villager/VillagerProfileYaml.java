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

package com.adeptum.questai.villager;

import com.adeptum.questai.quest.QuestChains;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;

/**
 * One villager profile as a row of villager-profiles.yml. A profile without
 * a name is refused; a bad tie, memory or chain inside an otherwise sound
 * profile is logged and left out.
 */
final class VillagerProfileYaml {

	private final Logger logger;

	VillagerProfileYaml(final Logger logger) {
		this.logger = logger;
	}

	/**
	 * Reads a profile. First-hand memory of a player last seen before the
	 * cutoff is dropped entirely, while hearsay is pruned item by item by
	 * its own timestamp.
	 */
	VillagerProfile read(final ConfigurationSection row, final long cutoff) {
		final String name = row.getString("name");
		if (name == null) {
			throw new IllegalArgumentException("profile has no name");
		}
		final VillagerProfile profile = VillagerProfile.builder()
			.name(name)
			.profession(row.getString("profession"))
			.traits(List.copyOf(row.getStringList("traits")))
			.greeting(row.getString("greeting"))
			.location(readLocation(row.getConfigurationSection("location")))
			.build();
		profile.getRelationships().addAll(readAll(row.getMapList("relationships"),
			"relationship", VillagerProfileYaml::readTie).stream()
			.limit(Relationship.MAX_TIES).toList());
		readPlayers(row.getConfigurationSection("players"), profile, cutoff);
		return profile;
	}

	private StoredLocation readLocation(final ConfigurationSection sec) {
		if (sec == null) {
			return null;
		}
		try {
			return new StoredLocation(
				UUID.fromString(String.valueOf(sec.getString("world"))),
				sec.getDouble("x"), sec.getDouble("y"), sec.getDouble("z"));
		} catch (final IllegalArgumentException e) {
			warn("location", e);
			return null;
		}
	}

	private static Relationship readTie(final Map<?, ?> row) {
		return new Relationship(
			Relationship.Type.valueOf(String.valueOf(row.get("type"))),
			UUID.fromString(String.valueOf(row.get("other"))),
			String.valueOf(row.get("name")));
	}

	private void readPlayers(final ConfigurationSection players,
		final VillagerProfile profile, final long cutoff) {

		if (players == null) {
			return;
		}
		for (final String key : players.getKeys(false)) {
			final ConfigurationSection sec = players.getConfigurationSection(key);
			if (sec == null) {
				continue;
			}
			final PlayerMemory memory = readPlayer(sec, cutoff);
			if (memory.getLastSeen() >= cutoff || !memory.getHearsay().isEmpty()) {
				profile.getPlayers().put(UUID.fromString(key), memory);
			}
		}
	}

	private PlayerMemory readPlayer(final ConfigurationSection sec,
		final long cutoff) {

		final PlayerMemory memory = new PlayerMemory();
		final long lastSeen = sec.getLong("lastSeen");
		if (lastSeen >= cutoff) {
			memory.setConversations(sec.getInt("conversations"));
			memory.setLastSeen(lastSeen);
			memory.getEvents().addAll(readAll(sec.getMapList("events"),
				"memory event", VillagerProfileYaml::readEvent));
			memory.setChain(readChain(sec.getConfigurationSection("chain")));
		}
		readAll(sec.getMapList("hearsay"), "hearsay",
			VillagerProfileYaml::readHearsay).stream()
			.filter(heard -> heard.at() >= cutoff)
			.forEach(memory.getHearsay()::add);
		return memory;
	}

	private ChainState readChain(final ConfigurationSection sec) {
		if (sec == null) {
			return null;
		}
		final int step = sec.getInt("step");
		final int length = sec.getInt("length");
		final String lastTitle = sec.getString("lastTitle");
		if (step < 2 || step > length || length > QuestChains.MAX_LENGTH
			|| lastTitle == null) {
			logger.warning("[VillagerProfileStore] Skipping malformed chain state");
			return null;
		}
		return new ChainState(step, length, lastTitle);
	}

	private static MemoryEvent readEvent(final Map<?, ?> row) {
		return new MemoryEvent(
			MemoryEvent.Type.valueOf(String.valueOf(row.get("type"))),
			String.valueOf(row.get("title")),
			((Number) row.get("at")).longValue());
	}

	/** Hearsay is a memory event row that also names who told it. */
	private static HearsayEvent readHearsay(final Map<?, ?> row) {
		final MemoryEvent event = readEvent(row);
		return new HearsayEvent(event.type(), event.questTitle(),
			String.valueOf(row.get("source")), event.at());
	}

	private <T> List<T> readAll(final List<Map<?, ?>> rows, final String what,
		final Function<Map<?, ?>, T> reader) {

		final List<T> items = new ArrayList<>();
		for (final Map<?, ?> row : rows) {
			try {
				items.add(reader.apply(row));
			} catch (final RuntimeException e) {
				warn(what, e);
			}
		}
		return items;
	}

	private void warn(final String what, final RuntimeException e) {
		logger.log(Level.WARNING,
			"[VillagerProfileStore] Skipping malformed " + what, e);
	}

	void write(final ConfigurationSection row, final VillagerProfile profile) {
		row.set("name", profile.getName());
		row.set("profession", profile.getProfession());
		if (!profile.getTraits().isEmpty()) {
			row.set("traits", profile.getTraits());
		}
		if (profile.getGreeting() != null) {
			row.set("greeting", profile.getGreeting());
		}
		final StoredLocation location = profile.getLocation();
		if (location != null) {
			row.set("location.world", location.worldId().toString());
			row.set("location.x", location.x());
			row.set("location.y", location.y());
			row.set("location.z", location.z());
		}
		if (!profile.getRelationships().isEmpty()) {
			row.set("relationships", profile.getRelationships().stream()
				.map(VillagerProfileYaml::tieRow).toList());
		}
		profile.getPlayers().forEach((playerId, memory) ->
			writePlayer(row.createSection("players." + playerId), memory));
	}

	private static Map<String, Object> tieRow(final Relationship tie) {
		final Map<String, Object> row = new LinkedHashMap<>();
		row.put("type", tie.type().name());
		row.put("other", tie.otherId().toString());
		row.put("name", tie.otherName());
		return row;
	}

	private static void writePlayer(final ConfigurationSection sec,
		final PlayerMemory memory) {

		sec.set("conversations", memory.getConversations());
		sec.set("lastSeen", memory.getLastSeen());
		if (!memory.getEvents().isEmpty()) {
			sec.set("events", memory.getEvents().stream()
				.map(VillagerProfileYaml::eventRow).toList());
		}
		if (!memory.getHearsay().isEmpty()) {
			sec.set("hearsay", memory.getHearsay().stream()
				.map(VillagerProfileYaml::hearsayRow).toList());
		}
		final ChainState chain = memory.getChain();
		if (chain != null) {
			sec.set("chain.step", chain.step());
			sec.set("chain.length", chain.length());
			sec.set("chain.lastTitle", chain.lastTitle());
		}
	}

	private static Map<String, Object> eventRow(final MemoryEvent event) {
		return eventRow(event.type(), event.questTitle(), event.at());
	}

	private static Map<String, Object> hearsayRow(final HearsayEvent heard) {
		final Map<String, Object> row =
			eventRow(heard.type(), heard.questTitle(), heard.at());
		row.put("source", heard.sourceName());
		return row;
	}

	private static Map<String, Object> eventRow(final MemoryEvent.Type type,
		final String title, final long at) {

		final Map<String, Object> row = new LinkedHashMap<>();
		row.put("type", type.name());
		row.put("title", title);
		row.put("at", at);
		return row;
	}
}
