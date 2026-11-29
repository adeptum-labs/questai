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

package com.adeptum.questai.dialogue;

import com.adeptum.questai.SubPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Hands the clicks on a dialogue window to its conversation, and ends the
 * conversation once its window is shut.
 */
public final class DialogueWindowListener implements SubPlugin {

	private final JavaPlugin plugin;
	private final ConversationManager conversationManager;

	public DialogueWindowListener(final JavaPlugin plugin,
		final ConversationManager conversationManager) {

		this.plugin = plugin;
		this.conversationManager = conversationManager;
	}

	@EventHandler
	public void onInventoryClick(final InventoryClickEvent event) {
		if (!DialogueGui.isDialogueInventory(event.getView())) {
			return;
		}

		event.setCancelled(true);

		if (event.getClickedInventory() == null) {
			return;
		}

		final ItemStack clickedItem = event.getCurrentItem();
		if (clickedItem == null || clickedItem.getType() == Material.AIR) {
			return;
		}

		final Player player = (Player) event.getWhoClicked();
		conversationManager.handleClick(player, event.getRawSlot());
	}

	/**
	 * Ends the conversation a tick on, unless the window shut only for the
	 * next screen of the dialogue to open in its place.
	 */
	@EventHandler
	public void onInventoryClose(final InventoryCloseEvent event) {
		if (!DialogueGui.isDialogueInventory(event.getView())) {
			return;
		}

		final Player player = (Player) event.getPlayer();
		if (conversationManager.isInConversation(player)) {
			Bukkit.getScheduler().runTask(plugin, () -> {
				if (conversationManager.isInConversation(player)
					&& !DialogueGui.isDialogueInventory(player.getOpenInventory())) {
					conversationManager.endConversation(player);
				}
			});
		}
	}
}
