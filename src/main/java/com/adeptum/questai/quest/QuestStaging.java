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

import static com.adeptum.questai.model.world.quest.QuestObjective.Type.*;

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.villager.VillagerProfileStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Sets out in the world what a quest taken on needs, its find placed and
 * mapped or its parcel handed over, and clears it away once the quest is
 * over.
 */
public final class QuestStaging implements QuestCleanup {

	private final JavaPlugin plugin;
	private final QuestManager questManager;
	private final PlacedEntityStore placed;
	private final VillagerProfileStore profileStore;
	private CaravanEscort caravans = CaravanEscort.NONE;

	public QuestStaging(final JavaPlugin plugin, final QuestManager questManager,
		final PlacedEntityStore placed, final VillagerProfileStore profileStore) {

		this.plugin = plugin;
		this.questManager = questManager;
		this.placed = placed;
		this.profileStore = profileStore;
	}

	/** What sets escort quests' caravans going; built after the quests. */
	public void setCaravans(final CaravanEscort caravans) {
		this.caravans = caravans;
	}

	/** Places, maps or hands over what the quest just taken on needs. */
	public void accept(final Player player, final Quest quest) {
		final QuestObjective.Type type = quest.getObjective().getType();

		if (type == TREASURE || type == FIND_NPC) {
			QuestDestinations.settle(plugin, quest.getDestination(),
				spot -> placeFind(player, quest, spot),
				() -> loseTrail(player, quest));
		} else if (type == DELIVERY) {
			Inventories.giveOrDrop(player, createMapItem(quest, "Delivery"));
			Inventories.giveOrDrop(player, DeliveryPackage.create(quest));
		} else if (type == ESCORT) {
			Inventories.giveOrDrop(player, createMapItem(quest, "Escort"));
			caravans.start(player, quest);
		}
	}

	/**
	 * Places the treasure or the hidden villager once its ground is loaded,
	 * and maps the way to it; nothing when the quest is over by then,
	 * abandoned, expired or its player gone.
	 */
	private void placeFind(final Player player, final Quest quest,
		final Location spot) {

		if (questManager.findQuest(player, quest.getId()) == null) {
			return;
		}
		quest.setDestination(spot);
		if (quest.getObjective().getType() == TREASURE) {
			spawnTreasureChest(quest, player);
			Inventories.giveOrDrop(player, createMapItem(quest, "Treasure Hunt"));
		} else {
			spawnHiddenVillager(quest);
			Inventories.giveOrDrop(player, createMapItem(quest, "Find NPC"));
		}
	}

	/**
	 * Ends the quest when there is nowhere to place its find. No fault of
	 * the player's: nothing was placed or handed out yet, and a chain the
	 * quest is a step of waits for the step to be given again.
	 */
	private void loseTrail(final Player player, final Quest quest) {
		final QuestProgress progress =
			questManager.findQuest(player, quest.getId());
		if (progress != null && questManager.withdrawQuest(player, progress)) {
			player.sendMessage("§cThe trail of your quest '"
				+ quest.getTitle() + "' has gone cold.");
		}
	}

	/**
	 * Cleans up spawned entities and items associated with a quest ended
	 * before it was done: treasure chests, hidden NPCs, caravans, quest maps.
	 */
	@Override
	public void clear(final Player player, final Quest quest) {
		final QuestObjective.Type type = quest.getObjective().getType();
		final Location dest = quest.getDestination();

		if (type == TREASURE && dest != null) {
			placed.removeChest(dest, quest.getId());
		}

		if (type == FIND_NPC && dest != null) {
			placed.removeHiddenNpc(dest);
		}

		if (type == ESCORT) {
			caravans.end(player, quest);
		}

		QuestTags.removeFrom(player.getInventory(), quest);
		questManager.forgetQuestGiven(quest.getVillagerUuid());
	}

	@Override
	public void breakChain(final Player player, final Quest quest) {
		if (quest.getChainStep() > 0) {
			profileStore.clearChain(quest.getVillagerUuid(), player.getUniqueId());
		}
	}

	private void spawnTreasureChest(final Quest quest, final Player player) {
		final Location loc = quest.getDestination();
		loc.getBlock().setType(Material.CHEST);
		if (loc.getBlock().getState() instanceof Chest chest) {
			// Tagged first: the update writes the state back, contents too
			QuestTags.tag(chest, quest);
			chest.update();
			TreasureLoot.fill(chest.getInventory(),
				RelicItems.ownedRelics(player.getInventory().getContents()));
		}
		placed.recordChest(loc, quest.getId());
	}

	private void spawnHiddenVillager(final Quest quest) {
		final Location loc = quest.getDestination();
		final Villager hidden = loc.getWorld().spawn(loc, Villager.class, v -> {
			QuestTags.tag(v, quest);
			v.setPersistent(true);
			v.customName(Component.text("Hidden NPC", NamedTextColor.GOLD));
			v.setCustomNameVisible(true);
			v.setProfession(Villager.Profession.NITWIT);
		});
		placed.recordHiddenNpc(loc, hidden.getUniqueId());
	}

	private ItemStack createMapItem(final Quest quest, final String title) {
		final Location dest = quest.getDestination();
		final ItemStack mapItem = new ItemStack(Material.FILLED_MAP);
		final MapMeta meta = (MapMeta) mapItem.getItemMeta();
		final World world = dest.getWorld();

		final MapView mapView = Bukkit.createMap(world);
		mapView.addRenderer(new DestinationMarkerRenderer(dest));
		mapView.setScale(MapView.Scale.FAR);
		mapView.setTrackingPosition(true);
		mapView.setCenterX(dest.getBlockX());
		mapView.setCenterZ(dest.getBlockZ());

		meta.setMapView(mapView);
		meta.displayName(
			Component.text("Quest Map: " + title, NamedTextColor.GOLD));
		mapItem.setItemMeta(meta);
		QuestTags.tag(mapItem, quest);
		return mapItem;
	}
}
