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

package com.adeptum.questai.event;

import com.adeptum.questai.SubPlugin;
import com.adeptum.questai.model.VillageInfo;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.utility.Cooldowns;
import com.adeptum.questai.utility.Nearby;
import com.adeptum.questai.utility.SpawnGround;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.StoredLocation;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Raises and resolves village events. Triggering piggybacks on the
 * periodic village scan; all event state is in-memory and raiders are
 * never persisted, so nothing can leak across restarts.
 */
public class VillageEventManager implements SubPlugin, VillageCheckListener {

	private final JavaPlugin plugin;
	private final VillagerProfileStore profileStore;
	private final Standings standings;
	private final DoubleSupplier rolls;

	private final Map<VillageKey, RaidState> raids = new HashMap<>();
	private final Map<VillageKey, FestivalState> festivals = new HashMap<>();
	private final Cooldowns<VillageKey> raidCooldowns = new Cooldowns<>();
	private final Cooldowns<VillageKey> festivalCooldowns = new Cooldowns<>();
	private BukkitTask task;

	public VillageEventManager(final JavaPlugin plugin,
		final VillagerProfileStore profileStore, final Standings standings) {

		this(plugin, profileStore, standings,
			() -> ThreadLocalRandom.current().nextDouble());
	}

	/** @param rolls the chance rolled for each event, from 0 to 1 */
	/* default */ VillageEventManager(final JavaPlugin plugin,
		final VillagerProfileStore profileStore, final Standings standings,
		final DoubleSupplier rolls) {

		this.plugin = plugin;
		this.profileStore = profileStore;
		this.standings = standings;
		this.rolls = rolls;
	}

	@Override
	public void onEnable() {
		task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 100L, 100L);
	}

	@Override
	public void onDisable() {
		if (task != null) {
			task.cancel();
		}
		raids.values().forEach(this::removeRaiders);
		raids.clear();
	}

	@Override
	public void onVillageCheck(final Player player, final Location location,
		final VillageInfo info) {

		tryStartRaid(player, location);
		tryStartFestival(location);
	}

	/** True when a quest completed at this location earns the festival bonus. */
	public boolean festivalBoostApplies(final Location loc) {
		final long now = System.currentTimeMillis();
		for (final FestivalState festival : festivals.values()) {
			if (festival.active(now) && festival.covers(
				loc.getWorld().getUID(), loc.getX(), loc.getZ())) {
				return true;
			}
		}
		return false;
	}

	private void tryStartRaid(final Player player, final Location loc) {
		final World world = player.getWorld();
		if (!VillageEvents.canStartRaid(world.getTime(), rolls.getAsDouble())
			|| raidActiveNear(world.getUID(), loc)
			|| onCooldown(raidCooldowns, world.getUID(), loc)) {
			return;
		}

		// Without a named villager nearby, victory could reward nothing
		final List<Villager> defenders = profiledVillagersNear(loc);
		if (!defenders.isEmpty()) {
			startRaid(loc, defenders);
		}
	}

	private void tryStartFestival(final Location loc) {
		final World world = loc.getWorld();
		final VillageKey key = VillageKey.from(world.getUID(),
			loc.getBlockX(), loc.getBlockZ());
		if (!VillageEvents.canStartFestival(world.getTime(),
			rolls.getAsDouble())
			|| festivals.containsKey(key)
			|| onCooldown(festivalCooldowns, world.getUID(), loc)
			|| profiledVillagersNear(loc).size() < 2) {
			return;
		}

		festivals.put(key, new FestivalState(key, StoredLocation.from(loc),
			System.currentTimeMillis() + VillageEvents.FESTIVAL_WINDOW_MILLIS));
		stampCooldown(festivalCooldowns, key,
			VillageEvents.FESTIVAL_COOLDOWN_MILLIS);

		for (final Player nearby : playersNear(loc)) {
			nearby.sendMessage("\u00a76The villagers gather —"
				+ " a festival breaks out in the village!");
			nearby.playSound(loc, Sound.BLOCK_BELL_USE, 1.0f, 1.0f);
			nearby.playSound(loc, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.4f);
		}
	}

	private boolean raidActiveNear(final UUID worldId, final Location loc) {
		return raids.values().stream().anyMatch(raid -> raid.getCenter()
			.withinXz(worldId, loc.getX(), loc.getZ(), 2 * VillageEvents.EVENT_RADIUS));
	}

	private static boolean onCooldown(final Cooldowns<VillageKey> cooldowns,
		final UUID worldId, final Location loc) {

		return !cooldowns.isReady(
			VillageKey.from(worldId, loc.getBlockX(), loc.getBlockZ()),
			System.currentTimeMillis());
	}

	private static void stampCooldown(final Cooldowns<VillageKey> cooldowns,
		final VillageKey key, final long cooldownMillis) {

		final long now = System.currentTimeMillis();
		for (final VillageKey neighbor : key.neighborhood()) {
			cooldowns.start(neighbor, now, cooldownMillis);
		}
	}

	private void startRaid(final Location center,
		final List<Villager> defenders) {

		final World world = center.getWorld();
		final Set<UUID> raiderIds = spawnRaiders(center, defenders);
		if (raiderIds.isEmpty()) {
			return;
		}

		final VillageKey key = VillageKey.from(world.getUID(),
			center.getBlockX(), center.getBlockZ());
		track(new RaidState(key, StoredLocation.from(center),
			System.currentTimeMillis() + VillageEvents.RAID_WINDOW_MILLIS,
			raiderIds));
		stampCooldown(raidCooldowns, key, VillageEvents.RAID_COOLDOWN_MILLIS);

		for (final Player nearby : playersNear(center)) {
			nearby.sendMessage("\u00a74The dead close in on the village!");
			nearby.playSound(center, Sound.EVENT_RAID_HORN, 1.0f, 0.8f);
		}
	}

	/* default */ void track(final RaidState raid) {
		raids.put(raid.getKey(), raid);
	}

	/* default */ boolean raidUnderWay() {
		return !raids.isEmpty();
	}

	private Set<UUID> spawnRaiders(final Location center,
		final List<Villager> defenders) {

		final World world = center.getWorld();
		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		final Set<UUID> ids = new HashSet<>();

		for (final VillageEvents.SpawnOffset offset
			: VillageEvents.spawnRing(VillageEvents.raiderCount(rng), rng)) {

			// A ring position over a roof, a canopy or open water yields no
			// raider; the wave arrives thinner rather than inside a tree
			final Location spawnLoc = SpawnGround.findSurface(world,
				(int) Math.floor(center.getX() + offset.x()),
				(int) Math.floor(center.getZ() + offset.z()));
			if (spawnLoc == null) {
				continue;
			}

			final Zombie zombie = world.spawn(spawnLoc, Zombie.class,
				raider -> {
					raider.setAdult();
					raider.customName(
						Component.text("Raider", NamedTextColor.RED));
					raider.setCustomNameVisible(true);
					raider.setPersistent(false);
					raider.setRemoveWhenFarAway(false);
					raider.setShouldBurnInDay(false);
				});
			zombie.setTarget(defenders.get(rng.nextInt(defenders.size())));
			ids.add(zombie.getUniqueId());
		}
		return ids;
	}

	@EventHandler(ignoreCancelled = true)
	public void onEntityDeath(final EntityDeathEvent event) {
		final Entity entity = event.getEntity();
		for (final RaidState raid : raids.values()) {
			if (raid.onRaiderDeath(entity.getUniqueId())) {
				resolveIfFinished(raid);
				return;
			}
		}
		if (entity instanceof Villager villager
			&& profileStore.hasProfile(villager.getUniqueId())) {
			markVillagerLoss(villager);
		}
	}

	/**
	 * A raider is never saved, so one in a chunk that unloads is gone for
	 * good; it neither fell nor fled, and leaves the raid to whoever is
	 * still near when the rest are dealt with.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntityRemove(final EntityRemoveEvent event) {
		if (event.getCause() == EntityRemoveEvent.Cause.UNLOAD) {
			raids.values().forEach(raid ->
				raid.onRaiderUnloaded(event.getEntity().getUniqueId()));
		}
	}

	/**
	 * A zombie raider that drowns comes back as a drowned under a new id;
	 * the raid follows it rather than counting it as fled.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityTransform(final EntityTransformEvent event) {
		final UUID from = event.getEntity().getUniqueId();
		final UUID into = event.getTransformedEntity().getUniqueId();
		raids.values().forEach(raid -> raid.onRaiderTransformed(from, into));
	}

	private void markVillagerLoss(final Villager villager) {
		final Location loc = villager.getLocation();
		for (final RaidState raid : raids.values()) {
			if (raid.getCenter().withinXz(loc.getWorld().getUID(), loc.getX(),
				loc.getZ(), VillageEvents.EVENT_RADIUS)) {
				raid.onVillagerLost();
			}
		}
	}

	private void resolveIfFinished(final RaidState raid) {
		final RaidState.Outcome outcome = raid.check(System.currentTimeMillis(),
			defendersNear(raid));
		if (outcome == RaidState.Outcome.ONGOING) {
			return;
		}
		raids.remove(raid.getKey());
		finish(raid, outcome);
	}

	/* default */ void tick() {
		final long now = System.currentTimeMillis();
		final Iterator<RaidState> iterator = raids.values().iterator();
		while (iterator.hasNext()) {
			final RaidState raid = iterator.next();
			sweepVanishedRaiders(raid);

			final RaidState.Outcome outcome = raid.check(now, defendersNear(raid));
			if (outcome != RaidState.Outcome.ONGOING) {
				iterator.remove();
				finish(raid, outcome);
			}
		}
		tickFestivals(now);
	}

	private void finish(final RaidState raid, final RaidState.Outcome outcome) {
		switch (outcome) {
			case DEFENDED -> finishDefended(raid);
			case FAILED -> finishFailed(raid);
			case ONGOING, CALLED_OFF -> {
				// Under way, or with no one left to have won or lost it
			}
		}
	}

	private void tickFestivals(final long now) {
		final Iterator<FestivalState> iterator = festivals.values().iterator();
		while (iterator.hasNext()) {
			final FestivalState festival = iterator.next();
			if (festival.active(now)) {
				celebrateFestival(festival);
			} else {
				iterator.remove();
				announceFestivalEnd(festival);
			}
		}
	}

	private void celebrateFestival(final FestivalState festival) {
		final World world = Bukkit.getWorld(festival.center().worldId());
		if (world == null) {
			return;
		}
		final Location center = festival.center().toLocation();
		for (final Villager villager : profiledVillagersNear(center)) {
			world.spawnParticle(Particle.HAPPY_VILLAGER,
				villager.getEyeLocation(), 10, 0.5, 0.5, 0.5);
		}
		world.spawnParticle(Particle.NOTE, center.clone().add(0, 2, 0),
			5, 2, 1, 2);
		world.playSound(center, Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f,
			0.8f + ThreadLocalRandom.current().nextFloat());
	}

	private void announceFestivalEnd(final FestivalState festival) {
		if (Bukkit.getWorld(festival.center().worldId()) != null) {
			for (final Player player
				: playersNear(festival.center().toLocation())) {
				player.sendMessage("\u00a77The festival winds down.");
			}
		}
	}

	private static boolean defendersNear(final RaidState raid) {
		return Bukkit.getWorld(raid.getCenter().worldId()) != null
			&& !playersNear(raid.getCenter().toLocation()).isEmpty();
	}

	private void sweepVanishedRaiders(final RaidState raid) {
		for (final UUID id : raid.aliveRaiders()) {
			final Entity entity = Bukkit.getEntity(id);
			if (entity == null || entity.isDead()) {
				raid.onRaiderVanished(id);
			}
		}
	}

	private void finishDefended(final RaidState raid) {
		final World world = Bukkit.getWorld(raid.getCenter().worldId());
		if (world == null) {
			return;
		}
		final Location center = raid.getCenter().toLocation();
		final String title = VillageEvents.raidTitle(raid.getRaiderCount());
		final List<Player> players = playersNear(center);
		final List<Villager> villagers = profiledVillagersNear(center);

		for (final Villager villager : villagers) {
			world.spawnParticle(Particle.HEART,
				villager.getEyeLocation(), 5, 0.3, 0.3, 0.3);
			world.playSound(villager.getLocation(),
				Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f);
		}
		profileStore.recordWitnessed(
			villagers.stream().map(Villager::getUniqueId).toList(),
			players.stream().map(Player::getUniqueId).toList(),
			MemoryEvent.Type.DEFENDED_VILLAGE, title);
		for (final Player player : players) {
			standings.change(player, center, Reputation.RAID_DEFENDED);
			player.sendMessage(
				"\u00a7aThe raid is broken! The villagers will remember this.");
			player.playSound(player.getLocation(),
				Sound.ENTITY_VILLAGER_CELEBRATE, 1.0f, 1.0f);
		}
	}

	/**
	 * A raid the village lost. Whoever stood close enough to have fought
	 * carries the blame \u2014 and more of it for every villager that fell.
	 */
	private void finishFailed(final RaidState raid) {
		removeRaiders(raid);
		final World world = Bukkit.getWorld(raid.getCenter().worldId());
		if (world == null) {
			return;
		}
		final Location center = raid.getCenter().toLocation();
		final int blame = Reputation.RAID_FAILED
			+ raid.getVillagersLost() * Reputation.VILLAGER_LOST;
		for (final Player player : playersNear(center)) {
			player.sendMessage(
				"\u00a7cThe raid has taken its toll on the village.");
			standings.change(player, center, blame);
		}
	}

	private void removeRaiders(final RaidState raid) {
		for (final UUID id : raid.aliveRaiders()) {
			final Entity entity = Bukkit.getEntity(id);
			if (entity != null) {
				entity.remove();
			}
		}
	}

	private List<Villager> profiledVillagersNear(final Location loc) {
		return Nearby.villagers(loc, VillageEvents.EVENT_RADIUS).stream()
			.filter(villager -> profileStore.hasProfile(villager.getUniqueId()))
			.toList();
	}

	private static List<Player> playersNear(final Location center) {
		return Nearby.players(center, VillageEvents.EVENT_RADIUS);
	}
}
