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

import com.adeptum.questai.utility.AiChat;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.Cooldowns;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Villager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Names a village's villagers through the model, a few at a time, and
 * notes where each named one is sighted.
 */
public final class VillagerNamer {

	/** What a villager the model has not named yet is called meanwhile. */
	public static final String STAND_IN = "Villager";
	/**
	 * How long, in server ticks, a villager the model could not name waits
	 * before it is asked again: an outage or a missing key fails every call,
	 * and each chunk load would otherwise ask for every villager in it.
	 */
	public static final int RETRY_TICKS = 20 * 60 * 10;
	/**
	 * How many naming calls may be out to the model at once. The first start
	 * on a world full of unnamed villagers names every loaded one, and a
	 * model met with that many requests at once throttles or drops them.
	 */
	private static final int MAX_REQUESTS = 2;

	private final JavaPlugin plugin;
	private final ChatClient chatClient;
	private final VillagerProfileStore profileStore;
	/**
	 * Villagers asked or waiting to be named. Like the queue and the count,
	 * server thread only, as every trigger (the enable sweep, spawns, entity
	 * loads, the gossip round and a click) and every model reply runs there.
	 * Both hold ids: a chunk loaded again brings each villager back as a new
	 * entity, which is looked up when its turn or its name comes.
	 */
	private final Set<UUID> naming = new HashSet<>();
	private final Queue<UUID> waitingForName = new ArrayDeque<>();
	private int requests;
	/** Villagers the model could not name, by server tick. */
	private final Cooldowns<UUID> retry = new Cooldowns<>();

	public VillagerNamer(final JavaPlugin plugin, final ChatClient chatClient,
		final VillagerProfileStore profileStore) {

		this.plugin = plugin;
		this.chatClient = chatClient;
		this.profileStore = profileStore;
	}

	/** The villager's name, or the stand-in while its own is asked for. */
	public String nameOrStandIn(final Villager villager) {
		final String name = profileStore.getName(villager.getUniqueId());
		if (name != null) {
			return name;
		}
		request(villager);
		return STAND_IN;
	}

	/**
	 * Applies the stored unique name to a villager, or asks for one if the
	 * villager has not been named yet.
	 */
	public void applyName(final Villager villager) {
		final String name = profileStore.getName(villager.getUniqueId());
		if (name == null) {
			request(villager);
		} else {
			villager.setCustomName("§a" + name);
			villager.setCustomNameVisible(true);
			sight(villager);
		}
	}

	/**
	 * Asks the model to name the villager, once however often it is seen
	 * meanwhile, and only a few at a time: the rest wait their turn.
	 */
	public void request(final Villager villager) {
		if (!retry.isReady(villager.getUniqueId(), Bukkit.getCurrentTick())
			|| !naming.add(villager.getUniqueId())) {
			return;
		}
		if (requests < MAX_REQUESTS) {
			ask(villager);
		} else {
			waitingForName.add(villager.getUniqueId());
		}
	}

	/**
	 * Sights every loaded villager: one whose chunk stayed loaded since it
	 * was last sighted would look long vanished to the next start.
	 */
	public void sightLoaded() {
		for (final World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class).forEach(this::sight);
		}
	}

	/** Notes where a profiled villager stands and what it works as. */
	public void sight(final Villager villager) {
		profileStore.updateLocation(villager.getUniqueId(),
			villager.getLocation());
		profileStore.updateProfession(villager.getUniqueId(),
			villager.getProfession().name());
	}

	/**
	 * A villager gone by the time its name comes is left to be named when it
	 * next loads, and one the model could not name, once it has waited.
	 */
	private void ask(final Villager villager) {
		final UUID villagerId = villager.getUniqueId();
		final String prompt = VillagerPersona.prompt(villagerId,
			villager.getProfession().name());
		requests++;
		AiChat.askAsync(plugin, chatClient, "a villager's name", prompt,
			reply -> afterNaming(villagerId, () -> name(villagerId, reply)),
			() -> afterNaming(villagerId, () -> retry.start(villagerId,
				Bukkit.getCurrentTick(), RETRY_TICKS)));
	}

	/** A reply without a name in it is no better than none: asked again later. */
	private void name(final UUID villagerId, final String reply) {
		final VillagerPersona persona = VillagerPersona.parse(reply);
		if (persona == null) {
			retry.start(villagerId, Bukkit.getCurrentTick(), RETRY_TICKS);
		} else if (Bukkit.getEntity(villagerId) instanceof Villager named) {
			final String uniqueName = profileStore.register(villagerId, persona,
				named.getProfession().name());
			named.setCustomName("§a" + uniqueName);
			named.setCustomNameVisible(true);
			sight(named);
		}
	}

	private void afterNaming(final UUID villagerId, final Runnable outcome) {
		try {
			outcome.run();
		} finally {
			requests--;
			naming.remove(villagerId);
			askForNext();
		}
	}

	/** One gone meanwhile is left to be named when it next loads. */
	private void askForNext() {
		while (requests < MAX_REQUESTS && !waitingForName.isEmpty()) {
			final UUID next = waitingForName.poll();
			if (Bukkit.getEntity(next) instanceof Villager villager) {
				ask(villager);
			} else {
				naming.remove(next);
			}
		}
	}
}
