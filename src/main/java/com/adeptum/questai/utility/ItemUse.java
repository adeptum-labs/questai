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

package com.adeptum.questai.utility;

import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Telling a right click that uses the item held from any other click. */
public final class ItemUse {

	private ItemUse() {
	}

	/**
	 * Whether the click uses what the main hand holds, no other plugin, one
	 * guarding land say, having refused it. A click on air comes cancelled
	 * whatever happens, as it touches no block: the use of the item is what
	 * tells, not the event's cancel.
	 */
	public static boolean ofMainHand(final PlayerInteractEvent event) {
		return (event.getAction() == Action.RIGHT_CLICK_AIR
			|| event.getAction() == Action.RIGHT_CLICK_BLOCK)
			&& event.getHand() == EquipmentSlot.HAND
			&& event.useItemInHand() != Event.Result.DENY;
	}
}
