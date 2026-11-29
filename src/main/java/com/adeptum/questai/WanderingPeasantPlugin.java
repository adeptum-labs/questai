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

package com.adeptum.questai;

import com.adeptum.questai.dialogue.ConversationManager;
import com.adeptum.questai.utility.AiChat;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.villager.VillagerPersona;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Spawns wandering peasant NPCs that roam the world and offer quests.
 * Uses Wandering Trader entities for natural roaming AI and llamas.
 */
public class WanderingPeasantPlugin implements SubPlugin {

	/** What a peasant is called until, or unless, the model names it. */
	private static final String STAND_IN = "Wandering Peasant";
	private static final long SPAWN_INTERVAL_TICKS = 12000L;
	private static final double SPAWN_CHANCE = 0.2;
	private static final double QUEST_CHANCE = 0.5;
	private static final long DESPAWN_TICKS = 36000L; // 30 minutes
	private static final int SPAWN_MIN_DISTANCE = 30;
	private static final int SPAWN_MAX_DISTANCE = 60;

	private final JavaPlugin plugin;
	private final ConversationManager conversationManager;
	private final ChatClient chatClient;

	private final Set<UUID> peasantIds = new HashSet<>();
	private final Map<UUID, String> peasantNames = new HashMap<>();

	public WanderingPeasantPlugin(JavaPlugin plugin,
		ConversationManager conversationManager, ChatClient chatClient) {

		super();
		this.plugin = plugin;
		this.conversationManager = conversationManager;
		this.chatClient = chatClient;
	}

	@Override
	public void onEnable() {
		plugin.getLogger().info("[WanderingPeasantPlugin] Enabled.");

		Bukkit.getScheduler().runTaskTimer(plugin, () -> {
			for (Player player : Bukkit.getOnlinePlayers()) {
				trySpawnPeasant(player);
			}
		}, SPAWN_INTERVAL_TICKS, SPAWN_INTERVAL_TICKS);
	}

	@Override
	public void onDisable() {
		for (UUID id : peasantIds) {
			final Entity entity = Bukkit.getEntity(id);
			if (entity != null) {
				entity.remove();
			}
		}
		peasantIds.clear();
		peasantNames.clear();
		plugin.getLogger().info("[WanderingPeasantPlugin] Disabled.");
	}
	private void trySpawnPeasant(Player player) {
		if (ThreadLocalRandom.current().nextDouble() > SPAWN_CHANCE) {
			return;
		}
		summonPeasant(player);
	}

	/**
	 * Spawns a wandering peasant near the player, bypassing the periodic
	 * chance roll. Fails when a peasant is already nearby, the world is
	 * not the overworld, or no surface location can be found.
	 *
	 * @return true when a peasant was spawned
	 */
	public boolean summonPeasant(Player player) {
		final boolean nearbyPeasant = player.getWorld()
			.getNearbyEntities(player.getLocation(), 100, 100, 100)
			.stream()
			.anyMatch(e -> peasantIds.contains(e.getUniqueId()));
		if (nearbyPeasant) {
			return false;
		}

		final World world = player.getWorld();
		if (world.getEnvironment() != World.Environment.NORMAL) {
			return false;
		}

		final Location spawnLoc = getRandomLocationNear(player.getLocation());
		if (spawnLoc == null) {
			return false;
		}

		final WanderingTrader trader = (WanderingTrader)
			world.spawnEntity(spawnLoc, EntityType.WANDERING_TRADER);
		trader.setPersistent(false);
		trader.setCustomNameVisible(true);

		final UUID traderId = trader.getUniqueId();
		peasantIds.add(traderId);

		// Schedule despawn
		Bukkit.getScheduler().runTaskLater(plugin, () -> despawn(traderId),
			DESPAWN_TICKS);

		// Generate name async
		generatePeasantName(trader);
		return true;
	}

	private Location getRandomLocationNear(Location center) {
		final double angle = ThreadLocalRandom.current().nextDouble(0, 2 * Math.PI);
		final double distance = ThreadLocalRandom.current()
			.nextDouble(SPAWN_MIN_DISTANCE, SPAWN_MAX_DISTANCE);

		final int blockX = (int) Math.floor(center.getX() + distance * Math.cos(angle));
		final int blockZ = (int) Math.floor(center.getZ() + distance * Math.sin(angle));
		final World world = center.getWorld();
		final int y = world.getHighestBlockYAt(blockX, blockZ);

		if (y <= world.getMinHeight()) {
			return null;
		}

		return new Location(world, blockX + 0.5, y + 1, blockZ + 0.5);
	}

	private void generatePeasantName(WanderingTrader trader) {
		final UUID traderId = trader.getUniqueId();

		final String prompt = "Provide a unique name for a wandering peasant"
			+ " traveler in Minecraft."
			+ " *Output only first name and surname*";
		AiChat.askAsync(plugin, chatClient, "a peasant's name", prompt,
			STAND_IN, reply -> {
			final String cleaned = VillagerPersona.cleanName(reply);
			final String name = cleaned.isEmpty() ? STAND_IN : cleaned;
			peasantNames.put(traderId, name);
			final Entity entity = Bukkit.getEntity(traderId);
			if (entity instanceof WanderingTrader wt) {
				wt.setCustomName("§d" + name);
				wt.setCustomNameVisible(true);
			}
		});
	}

	private void despawn(UUID traderId) {
		final Entity entity = Bukkit.getEntity(traderId);
		if (entity != null) {
			entity.remove();
		}
		peasantIds.remove(traderId);
		peasantNames.remove(traderId);
	}
	/**
	 * Both hands click: only the main one talks, the other is cancelled. A
	 * click a plugin guarding land cancelled is no click at all.
	 */
	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onTraderInteract(PlayerInteractEntityEvent event) {
		final Entity clicked = event.getRightClicked();
		if (!peasantIds.contains(clicked.getUniqueId())) {
			return;
		}

		event.setCancelled(true);
		if (event.getHand() != EquipmentSlot.HAND) {
			return;
		}

		final Player player = event.getPlayer();
		final UUID traderId = clicked.getUniqueId();
		final String name = peasantNames.getOrDefault(traderId, STAND_IN);
		final boolean questAvailable =
			ThreadLocalRandom.current().nextDouble() <= QUEST_CHANCE;

		conversationManager.startConversation(player, traderId,
			name, "wandering traveler", questAvailable, false, null);
	}

	@EventHandler
	public void onTraderAcquireTrade(VillagerAcquireTradeEvent event) {
		if (peasantIds.contains(event.getEntity().getUniqueId())) {
			event.setCancelled(true);
		}
	}

	/** Only a death that happens: one another plugin cancelled is none. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityDeath(EntityDeathEvent event) {
		final UUID entityId = event.getEntity().getUniqueId();
		if (peasantIds.remove(entityId)) {
			peasantNames.remove(entityId);
		}
	}
}
