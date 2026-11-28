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

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.utility.GuiItems;
import java.util.Arrays;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * The sealed package item carried during delivery quests, tagged with its
 * quest, so a bundle renamed to look like it delivers nothing.
 */
public final class DeliveryPackage {

	private DeliveryPackage() {
	}

	public static ItemStack create(final Quest quest) {
		final ItemStack item = GuiItems.item(Material.BUNDLE,
			"§6Sealed Package for " + quest.getObjective().getTarget(),
			List.of("§7Handle with care.", "§7Deliver it unopened."));
		QuestTags.tag(item, quest);
		return item;
	}

	/** True only for the package handed out with this quest. */
	public static boolean isFor(final ItemStack item, final Quest quest) {
		return item != null && item.getType() == Material.BUNDLE
			&& QuestTags.isFrom(item, quest);
	}

	public static boolean carried(final Inventory inventory, final Quest quest) {
		return Arrays.stream(inventory.getContents())
			.anyMatch(item -> isFor(item, quest));
	}
}
