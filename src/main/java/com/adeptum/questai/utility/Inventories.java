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

import java.util.Arrays;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Handing items to players and counting what they carry. */
public final class Inventories {

	private Inventories() {
	}

	/**
	 * Puts the item in the player's inventory and drops at their feet
	 * whatever does not fit, so nothing given is lost to a full inventory.
	 *
	 * @return true when all of it fit
	 */
	public static boolean giveOrDrop(final Player player, final ItemStack item) {
		final var rest = player.getInventory().addItem(item).values();
		rest.forEach(left -> player.getWorld()
			.dropItemNaturally(player.getLocation(), left));
		return rest.isEmpty();
	}

	/** How many of the material the player carries. */
	public static int count(final Player player, final Material material) {
		return Arrays.stream(player.getInventory().getContents())
			.filter(item -> item != null && item.getType() == material)
			.mapToInt(ItemStack::getAmount).sum();
	}
}
