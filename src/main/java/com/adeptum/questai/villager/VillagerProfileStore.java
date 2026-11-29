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

import com.adeptum.questai.service.DeliveryRecipientPicker;
import com.adeptum.questai.utility.YamlFile;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Persists villager profiles (unique name, personality, per-player memory)
 * to villager-profiles.yml.
 *
 * <p>Server thread only, except {@link #register}, which is safe from any
 * thread; the lock is there for it, not for the live state handed out.
 */
public final class VillagerProfileStore {

	private static final String VILLAGERS = "villagers";
	private static final String SAVED_AT = "saved-at";
	private static final int MAX_EVENTS = 8;
	private static final int MAX_HEARSAY = 4;
	private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;
	private static final long PLAYER_MEMORY_TTL_MILLIS = 30 * DAY_MILLIS;
	/** How old a saved sighting may grow before a new one is saved. */
	private static final long SIGHTING_SAVE_INTERVAL_MILLIS = DAY_MILLIS;

	private final VillagerProfileYaml yaml;
	private final YamlFile file;
	private final Map<UUID, VillagerProfile> profiles = new HashMap<>();
	/**
	 * How far this store's clock runs behind the wall clock: the time the
	 * server stood switched off, during which no one could be seen, so it
	 * counts towards no retention window.
	 */
	private long offlineMillis;

	public VillagerProfileStore(final JavaPlugin plugin) {
		this.file = new YamlFile(plugin, "villager-profiles.yml", this::writeTo);
		this.yaml = new VillagerProfileYaml(plugin.getLogger(), file);
		load();
	}

	/** Writes any change still waiting for its save; for shutdown. */
	public void flush() {
		file.flush();
	}

	/**
	 * The live profile, not a copy: read and change it on the server thread
	 * only. The lock does not cover it once returned; it is safe because
	 * {@link #register} is the one method meant for other threads.
	 */
	public synchronized VillagerProfile get(final UUID villagerId) {
		return profiles.get(villagerId);
	}

	public synchronized String getName(final UUID villagerId) {
		final VillagerProfile profile = profiles.get(villagerId);
		return profile == null ? null : profile.getName();
	}

	public synchronized boolean hasProfile(final UUID villagerId) {
		return profiles.containsKey(villagerId);
	}

	/**
	 * Records a sighting of a profiled villager: where it is, and that it is
	 * still alive. The in-memory location always updates, but the file is
	 * only rewritten when the villager is new to a world, has moved more than
	 * 32 blocks or was last saved as seen over a day ago, to bound save churn
	 * from chunk loads. The seen time changes only along with such a save,
	 * so the one on disk is never more than a day behind the last sighting.
	 */
	public synchronized void updateLocation(final UUID villagerId,
		final Location location) {

		final VillagerProfile profile = profiles.get(villagerId);
		if (profile == null) {
			return;
		}
		final StoredLocation previous = profile.getLocation();
		final StoredLocation current = StoredLocation.from(location);
		profile.setLocation(current);

		final long now = now();
		final boolean movedFar = previous == null
			|| !previous.worldId().equals(current.worldId())
			|| previous.distanceSquaredXz(current.x(), current.z()) > 32 * 32;
		if (movedFar
			|| now - profile.getSeen() > SIGHTING_SAVE_INTERVAL_MILLIS) {
			profile.setSeen(now);
			file.markDirty();
		}
	}

	/**
	 * Forgets where a profiled villager stands, so nothing that looks for a
	 * villager at home, such as a delivery's recipient, picks it meanwhile.
	 */
	public synchronized void unlocate(final UUID villagerId) {
		final VillagerProfile profile = profiles.get(villagerId);
		if (profile != null && profile.getLocation() != null) {
			profile.setLocation(null);
			file.markDirty();
		}
	}

	/**
	 * Notes what a profiled villager now works as, saving only on a change:
	 * the persona prompt and delivery lines name it, yet a villager is
	 * usually named before it takes up its first job.
	 */
	public synchronized void updateProfession(final UUID villagerId,
		final String profession) {

		final VillagerProfile profile = profiles.get(villagerId);
		if (profile != null && !profession.equals(profile.getProfession())) {
			profile.setProfession(profession);
			file.markDirty();
		}
	}

	/**
	 * Forgets a villager that is gone, and every other villager's tie to
	 * it, so no one speaks of a kin or rival that is no longer there.
	 */
	public synchronized void remove(final UUID villagerId) {
		file.forget(VILLAGERS + "." + villagerId);
		if (profiles.remove(villagerId) == null) {
			return;
		}
		for (final VillagerProfile profile : profiles.values()) {
			profile.getRelationships()
				.removeIf(tie -> tie.otherId().equals(villagerId));
		}
		file.markDirty();
	}

	/**
	 * Keeps a villager's profile, and every other villager's tie to it,
	 * under the new id its entity takes on turning into another, such as
	 * a zombie villager and back. A part of it kept unreadable is let go.
	 */
	public synchronized void move(final UUID fromId, final UUID toId) {
		final VillagerProfile profile = profiles.remove(fromId);
		if (profile == null) {
			return;
		}
		file.forget(VILLAGERS + "." + fromId);
		profiles.put(toId, profile);
		for (final VillagerProfile other : profiles.values()) {
			other.getRelationships().replaceAll(tie -> tie.otherId().equals(fromId)
				? new Relationship(tie.type(), toId, tie.otherName()) : tie);
		}
		file.markDirty();
	}

	/**
	 * Ties two villagers together symmetrically, re-validating profiles,
	 * caps and existing ties under the lock. Does not save; callers batch.
	 *
	 * @return true when the tie was formed
	 */
	/* default */ synchronized boolean addTie(final UUID firstId,
		final UUID secondId, final Relationship.Type type) {

		final VillagerProfile first = profiles.get(firstId);
		final VillagerProfile second = profiles.get(secondId);
		if (!tieAllowed(first, second, firstId, secondId)) {
			return false;
		}
		first.getRelationships().add(
			new Relationship(type, secondId, second.getName()));
		second.getRelationships().add(
			new Relationship(type, firstId, first.getName()));
		return true;
	}

	private boolean tieAllowed(final VillagerProfile first,
		final VillagerProfile second, final UUID firstId, final UUID secondId) {

		return first != null && second != null
			&& first.getRelationships().size() < Relationship.MAX_TIES
			&& second.getRelationships().size() < Relationship.MAX_TIES
			&& tieBetween(firstId, secondId) == null
			&& tieBetween(secondId, firstId) == null;
	}

	/** The villagers this villager is tied to; empty when unknown. */
	public synchronized Set<UUID> tieTargets(final UUID villagerId) {
		final VillagerProfile profile = profiles.get(villagerId);
		if (profile == null) {
			return Set.of();
		}
		final Set<UUID> targets = new HashSet<>();
		for (final Relationship tie : profile.getRelationships()) {
			targets.add(tie.otherId());
		}
		return targets;
	}

	/** This villager's tie to a specific other villager, or null. */
	public synchronized Relationship tieBetween(final UUID villagerId,
		final UUID otherId) {

		final VillagerProfile profile = profiles.get(villagerId);
		if (profile == null) {
			return null;
		}
		for (final Relationship tie : profile.getRelationships()) {
			if (tie.otherId().equals(otherId)) {
				return tie;
			}
		}
		return null;
	}

	/** The player's pending quest chain with a villager, or null. */
	public synchronized ChainState chainState(final UUID villagerId,
		final UUID playerId) {

		final VillagerProfile profile = profiles.get(villagerId);
		if (profile == null) {
			return null;
		}
		final PlayerMemory memory = profile.getPlayers().get(playerId);
		return memory == null ? null : memory.getChain();
	}

	/**
	 * Opens a quest chain unless one is already pending with this
	 * villager. Silently ignored for villagers without a profile.
	 *
	 * @return true when the chain was opened
	 */
	public synchronized boolean openChain(final UUID villagerId,
		final UUID playerId, final int length, final String lastTitle) {

		final PlayerMemory memory = memoryOf(villagerId, playerId);
		if (memory == null || memory.getChain() != null) {
			return false;
		}
		memory.setChain(new ChainState(2, length, lastTitle));
		file.markDirty();
		return true;
	}

	/** Moves a pending chain to its next step after a completed quest. */
	public synchronized void advanceChain(final UUID villagerId,
		final UUID playerId, final String completedTitle) {

		final ChainState chain = chainState(villagerId, playerId);
		if (chain != null) {
			memoryOf(villagerId, playerId).setChain(
				new ChainState(chain.step() + 1, chain.length(), completedTitle));
			file.markDirty();
		}
	}

	/** Forgets a pending chain, e.g. when a step is rejected or abandoned. */
	public synchronized void clearChain(final UUID villagerId,
		final UUID playerId) {

		if (chainState(villagerId, playerId) != null) {
			memoryOf(villagerId, playerId).setChain(null);
			file.markDirty();
		}
	}

	/**
	 * Forgets stale player memory, then runs one gossip exchange over stored
	 * locations and saves once when anything changed. Cheap enough for the
	 * main thread.
	 */
	public synchronized void spreadGossip() {
		final Random random = new Random();
		boolean changed = forgetStaleMemories();
		for (final GossipSpreader.Share share
			: GossipSpreader.plan(snapshots(), random)) {
			changed |= addHearsay(share.receiverId(), share.playerId(),
				share.hearsay());
		}
		for (final RelationshipFormer.Tie tie
			: RelationshipFormer.plan(tieSnapshots(), random)) {
			changed |= addTie(tie.firstId(), tie.secondId(), tie.type());
		}
		if (changed) {
			file.markDirty();
		}
	}

	private List<RelationshipFormer.Snapshot> tieSnapshots() {
		final List<RelationshipFormer.Snapshot> snapshots = new ArrayList<>();
		for (final Map.Entry<UUID, VillagerProfile> entry : profiles.entrySet()) {
			final VillagerProfile profile = entry.getValue();
			if (profile.getLocation() != null) {
				snapshots.add(new RelationshipFormer.Snapshot(entry.getKey(),
					profile.getName(), profile.getLocation(),
					profile.getRelationships().size(),
					tieTargets(entry.getKey())));
			}
		}
		return snapshots;
	}

	private List<GossipSpreader.Snapshot> snapshots() {
		final List<GossipSpreader.Snapshot> snapshots = new ArrayList<>();
		for (final Map.Entry<UUID, VillagerProfile> entry : profiles.entrySet()) {
			final VillagerProfile profile = entry.getValue();
			if (profile.getLocation() == null) {
				continue;
			}
			final Map<UUID, List<MemoryEvent>> events = new HashMap<>();
			for (final Map.Entry<UUID, PlayerMemory> player
				: profile.getPlayers().entrySet()) {
				if (!player.getValue().getEvents().isEmpty()) {
					events.put(player.getKey(),
						List.copyOf(player.getValue().getEvents()));
				}
			}
			snapshots.add(new GossipSpreader.Snapshot(entry.getKey(),
				profile.getName(), profile.getLocation(), events));
		}
		return snapshots;
	}

	/** All villagers in the given world with a known location. */
	public synchronized List<DeliveryRecipientPicker.Candidate> locatedVillagers(
		final UUID worldId) {

		// A null exclusion id matches no villager, so nothing is excluded
		return deliveryCandidates(null, worldId);
	}

	/**
	 * Returns all villagers in the given world with a known location that
	 * could receive a delivery, excluding the quest giver.
	 */
	public synchronized List<DeliveryRecipientPicker.Candidate> deliveryCandidates(
		final UUID excludeVillagerId, final UUID worldId) {

		final List<DeliveryRecipientPicker.Candidate> candidates = new ArrayList<>();
		for (final Map.Entry<UUID, VillagerProfile> entry : profiles.entrySet()) {
			final VillagerProfile profile = entry.getValue();
			if (!entry.getKey().equals(excludeVillagerId)
				&& profile.getLocation() != null
				&& profile.getLocation().worldId().equals(worldId)) {
				candidates.add(new DeliveryRecipientPicker.Candidate(
					entry.getKey(), profile.getName(),
					profile.getProfession(), profile.getLocation()));
			}
		}
		return candidates;
	}

	/**
	 * Stores a profile for a newly generated persona. If the name is already
	 * taken by another villager a numeric suffix is appended. A villager that
	 * already has a profile keeps it, so a second naming request that races
	 * the first cannot wipe what the villager remembers.
	 *
	 * @return the final, possibly suffixed, unique name, or the existing
	 *         profile's name
	 */
	public synchronized String register(final UUID villagerId,
		final VillagerPersona persona, final String profession) {

		final VillagerProfile existing = profiles.get(villagerId);
		if (existing != null) {
			return existing.getName();
		}
		String name = persona.name();
		if (isNameTaken(villagerId, name)) {
			name = name + "_" + ThreadLocalRandom.current().nextInt(1000, 10000);
		}

		profiles.put(villagerId, VillagerProfile.builder()
			.name(name)
			.profession(profession)
			.traits(persona.traits())
			.greeting(persona.greeting())
			.seen(now())
			.build());
		file.markDirty();
		return name;
	}

	/**
	 * Bumps the conversation count for a player. Silently ignored for
	 * villagers without a profile.
	 */
	public synchronized void recordConversation(final UUID villagerId,
		final UUID playerId) {

		final PlayerMemory memory = memoryOf(villagerId, playerId);
		if (memory == null) {
			return;
		}
		memory.setConversations(memory.getConversations() + 1);
		memory.setLastSeen(now());
		file.markDirty();
	}

	/**
	 * Remembers a quest interaction, keeping only the most recent events.
	 * Silently ignored for villagers without a profile.
	 */
	public synchronized void recordEvent(final UUID villagerId, final UUID playerId,
		final MemoryEvent.Type type, final String questTitle) {

		if (remember(villagerId, playerId, type, questTitle)) {
			file.markDirty();
		}
	}

	/**
	 * Has every profiled villager present remember every player present by
	 * the same deed, e.g. a raid broken or works raised in their village.
	 */
	public synchronized void recordWitnessed(final Collection<UUID> villagerIds,
		final Collection<UUID> playerIds, final MemoryEvent.Type type,
		final String title) {

		boolean remembered = false;
		for (final UUID villagerId : villagerIds) {
			for (final UUID playerId : playerIds) {
				remembered |= remember(villagerId, playerId, type, title);
			}
		}
		if (remembered) {
			file.markDirty();
		}
	}

	private boolean remember(final UUID villagerId, final UUID playerId,
		final MemoryEvent.Type type, final String title) {

		final PlayerMemory memory = memoryOf(villagerId, playerId);
		if (memory == null) {
			return false;
		}
		memory.setLastSeen(now());
		memory.getEvents().add(
			new MemoryEvent(type, title, now()));
		while (memory.getEvents().size() > MAX_EVENTS) {
			memory.getEvents().remove(0);
		}
		return true;
	}

	/**
	 * Stores one piece of hearsay, ignoring duplicates of the same deed,
	 * gossip about the villager's own doings, and deeds older than the
	 * retention window, which would only be forgotten again next round.
	 * Does not save; callers batch.
	 *
	 * @return true when the hearsay was stored
	 */
	/* default */ synchronized boolean addHearsay(final UUID villagerId,
		final UUID playerId, final HearsayEvent hearsay) {

		final long cutoff = now() - PLAYER_MEMORY_TTL_MILLIS;
		if (hearsay.at() < cutoff
			|| hearsay.sourceName().equals(getName(villagerId))) {
			return false;
		}
		final PlayerMemory memory = memoryOf(villagerId, playerId);
		if (memory == null
			|| memory.getHearsay().stream().anyMatch(hearsay::sameDeed)) {
			return false;
		}
		memory.getHearsay().add(hearsay);
		while (memory.getHearsay().size() > MAX_HEARSAY) {
			memory.getHearsay().remove(0);
		}
		return true;
	}

	/**
	 * The villager's memory of the player, made on first use; null for a
	 * villager without a profile.
	 */
	private PlayerMemory memoryOf(final UUID villagerId, final UUID playerId) {
		final VillagerProfile profile = profiles.get(villagerId);
		return profile == null ? null : profile.getPlayers()
			.computeIfAbsent(playerId, k -> new PlayerMemory());
	}

	private boolean isNameTaken(final UUID villagerId, final String name) {
		return profiles.entrySet().stream()
			.anyMatch(e -> !e.getKey().equals(villagerId)
				&& name.equals(e.getValue().getName()));
	}

	/**
	 * The time on this store's clock, which stood still while the server
	 * was off: every age it keeps is measured on it.
	 */
	private long now() {
		return System.currentTimeMillis() - offlineMillis;
	}

	/**
	 * Resumes the clock where the last save left it. A file from before
	 * saves were stamped resumes it at the wall clock's time.
	 */
	private void load() {
		final YamlConfiguration cfg = file.load();
		final long wallClock = System.currentTimeMillis();
		offlineMillis = wallClock - cfg.getLong(SAVED_AT, wallClock);
		file.readRows(cfg, VILLAGERS, (key, row) ->
			profiles.put(UUID.fromString(key), yaml.read(row)));
		stampNeverSeen();
		forgetStaleMemories();
		forgetVanishedVillagers();
	}

	/**
	 * Starts the clock now, and saves it, for profiles kept from before
	 * sightings were recorded: nothing tells how long ago they were seen.
	 */
	private void stampNeverSeen() {
		final long now = now();
		boolean stamped = false;
		for (final VillagerProfile profile : profiles.values()) {
			if (profile.getSeen() == 0) {
				profile.setSeen(now);
				stamped = true;
			}
		}
		if (stamped) {
			file.markDirty();
		}
	}

	/**
	 * Forgets what villagers remember of players past the retention window.
	 *
	 * @return true when anything was forgotten
	 */
	private boolean forgetStaleMemories() {
		final long cutoff = now() - PLAYER_MEMORY_TTL_MILLIS;
		boolean forgot = false;
		for (final Map.Entry<UUID, VillagerProfile> profile : profiles.entrySet()) {
			final Map<UUID, PlayerMemory> players = profile.getValue().getPlayers();
			for (final Map.Entry<UUID, PlayerMemory> player : players.entrySet()) {
				final PlayerMemory memory = player.getValue();
				forgot |= memory.forgetBefore(cutoff);
				if (!memory.hasFirstHand()) {
					// Unreadable events were first-hand too: gone with the rest
					file.forget(memoryPath(profile.getKey(), player.getKey())
						+ ".events");
				}
			}
			// Unreadable hearsay may still be fresh, so its memory stays
			final List<UUID> emptied = players.entrySet().stream()
				.filter(player -> player.getValue().isEmpty() && !file.keeps(
					memoryPath(profile.getKey(), player.getKey())))
				.map(Map.Entry::getKey)
				.toList();
			for (final UUID playerId : emptied) {
				players.remove(playerId);
				file.forget(memoryPath(profile.getKey(), playerId));
			}
			forgot |= !emptied.isEmpty();
		}
		return forgot;
	}

	private static String memoryPath(final UUID villagerId, final UUID playerId) {
		return VILLAGERS + "." + villagerId + ".players." + playerId;
	}

	/**
	 * Forgets villagers neither seen nor remembering anyone inside the
	 * retention window: they died unnoticed or stand where no one goes. The
	 * window is widened by the save interval, which the seen time on disk
	 * may lag the last sighting by, so a villager seen inside it is kept. A
	 * memory kept only for its unreadable hearsay remembers no one.
	 */
	private void forgetVanishedVillagers() {
		final long cutoff = now()
			- PLAYER_MEMORY_TTL_MILLIS - SIGHTING_SAVE_INTERVAL_MILLIS;
		profiles.entrySet().stream()
			.filter(entry -> entry.getValue().getSeen() < cutoff
				&& entry.getValue().getPlayers().values().stream()
					.allMatch(PlayerMemory::isEmpty))
			.map(Map.Entry::getKey)
			.toList()
			.forEach(this::remove);
	}

	/** Locked: register may change the profiles from another thread. */
	private synchronized void writeTo(final YamlConfiguration cfg) {
		cfg.set(SAVED_AT, now());
		profiles.forEach((villagerId, profile) ->
			yaml.write(cfg.createSection(VILLAGERS + "." + villagerId), profile));
	}
}
