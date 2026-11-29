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

import com.adeptum.questai.SubPlugin;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.VillagerCareerChangeEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * A village's villagers from spawn to death: named as they spawn or load,
 * sighted wherever they turn up, their profile carried over as they turn
 * into a zombie villager and back, and forgotten once gone for good. A
 * villager a quest placed is none of the village's and is left alone.
 */
public final class VillagerLifecycle implements SubPlugin {

	private static final long GOSSIP_INTERVAL_TICKS = 12_000L;
	private static final Set<EntityRemoveEvent.Cause> GONE_FOR_GOOD = EnumSet.of(
		EntityRemoveEvent.Cause.DEATH, EntityRemoveEvent.Cause.DESPAWN,
		EntityRemoveEvent.Cause.OUT_OF_WORLD,
		EntityRemoveEvent.Cause.TRANSFORMATION, EntityRemoveEvent.Cause.PLUGIN,
		EntityRemoveEvent.Cause.DISCARD);

	private final JavaPlugin plugin;
	private final VillagerProfileStore profileStore;
	private final VillagerNamer namer;
	private final Predicate<Entity> placedByQuest;

	private BukkitTask gossipTask;

	/** @param placedByQuest whether a quest placed the villager */
	public VillagerLifecycle(final JavaPlugin plugin,
		final VillagerProfileStore profileStore, final VillagerNamer namer,
		final Predicate<Entity> placedByQuest) {

		this.plugin = plugin;
		this.profileStore = profileStore;
		this.namer = namer;
		this.placedByQuest = placedByQuest;
	}

	@Override
	public void onEnable() {
		for (final World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class).forEach(this::admit);
		}
		gossipTask = Bukkit.getScheduler().runTaskTimer(plugin,
			this::gossipRound, GOSSIP_INTERVAL_TICKS, GOSSIP_INTERVAL_TICKS);
	}

	@Override
	public void onDisable() {
		if (gossipTask != null) {
			gossipTask.cancel();
		}
		namer.sightLoaded();
	}

	/**
	 * Whether the villager or zombie villager removed is gone for good:
	 * dead, struck into a witch, or removed by a plugin, but not one whose
	 * chunk unloaded, nor a copy loaded under the id of one still in the
	 * world, which the server discards when it finds the two.
	 */
	public static boolean isGoneForGood(final EntityRemoveEvent event) {
		final Entity entity = event.getEntity();
		if (!(entity instanceof Villager || entity instanceof ZombieVillager)
			|| !GONE_FOR_GOOD.contains(event.getCause())) {
			return false;
		}
		final Entity holder = Bukkit.getEntity(entity.getUniqueId());
		return holder == null || holder == entity;
	}

	/**
	 * Sights the loaded villagers as well, so a crash, which runs no stop,
	 * costs at most one round of sightings.
	 */
	private void gossipRound() {
		namer.sightLoaded();
		nameLoadedUnnamedVillagers();
		profileStore.spreadGossip();
	}

	/** Asks again for a villager the model could not name and still loaded. */
	private void nameLoadedUnnamedVillagers() {
		for (final World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class).stream()
				.filter(villager -> !placedByQuest.test(villager)
					&& !profileStore.hasProfile(villager.getUniqueId()))
				.forEach(namer::request);
		}
	}

	/** Names and sights a village's villager. */
	private void admit(final Villager villager) {
		if (!placedByQuest.test(villager)) {
			namer.applyName(villager);
		}
	}

	/** Only a spawn that goes through: a cancelled one has none to name. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onCreatureSpawn(final CreatureSpawnEvent event) {
		if (event.getEntity() instanceof Villager villager
			&& !placedByQuest.test(villager)
			&& !profileStore.hasProfile(villager.getUniqueId())) {
			namer.request(villager);
		}
	}

	/**
	 * Forgets a villager that is gone for good. A dying villager is removed
	 * only once its death has played out, after every death handler, such
	 * as a raid counting its losses, has looked its profile up. A zombie
	 * villager holding a profile is forgotten alike.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntityRemove(final EntityRemoveEvent event) {
		if (isGoneForGood(event) && !placedByQuest.test(event.getEntity())) {
			// Even without a profile read: one kept unreadable is forgotten too
			profileStore.remove(event.getEntity().getUniqueId());
		}
	}

	/**
	 * Carries a villager's profile over to the zombie villager it turns
	 * into, and back to the villager it is cured into: each takes a new id.
	 * A zombie stands nowhere a villager is looked for, and the cured one is
	 * sighted again. Runs before the old entity is removed and the new one
	 * spawns.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityTransform(final EntityTransformEvent event) {
		final EntityTransformEvent.TransformReason reason =
			event.getTransformReason();
		if (reason != EntityTransformEvent.TransformReason.INFECTION
			&& reason != EntityTransformEvent.TransformReason.CURED) {
			return;
		}
		final Entity transformed = event.getTransformedEntity();
		profileStore.move(event.getEntity().getUniqueId(),
			transformed.getUniqueId());
		if (transformed instanceof Villager cured) {
			namer.sight(cured);
		} else {
			profileStore.unlocate(transformed.getUniqueId());
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onVillagerCareerChange(final VillagerCareerChangeEvent event) {
		profileStore.updateProfession(event.getEntity().getUniqueId(),
			event.getProfession().name());
	}

	/**
	 * Admits the villagers of a chunk as its entities load: this is the
	 * event that carries them.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntitiesLoad(final EntitiesLoadEvent event) {
		for (final Entity entity : event.getEntities()) {
			if (entity instanceof Villager villager) {
				admit(villager);
			}
		}
	}

	/**
	 * Sights the villagers of a chunk as it unloads, so one that stood in a
	 * loaded chunk all along is not taken for vanished.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntitiesUnload(final EntitiesUnloadEvent event) {
		for (final Entity entity : event.getEntities()) {
			if (entity instanceof Villager villager) {
				namer.sight(villager);
			}
		}
	}
}
