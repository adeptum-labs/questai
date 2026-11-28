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
import com.adeptum.questai.utility.ItemTags;
import com.adeptum.questai.utility.Keys;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataHolder;
import org.bukkit.persistence.PersistentDataType;

/**
 * Tags what a quest places in the world or hands out with the quest's id,
 * so it is found through its owner's quests and nothing else, renamed or
 * not, passes for it.
 */
public final class QuestTags {

	private static final NamespacedKey KEY = Keys.of("quest");

	private QuestTags() {
	}

	/** Tags an entity or a block's state; a block state wants its update. */
	public static void tag(final PersistentDataHolder holder, final Quest quest) {
		holder.getPersistentDataContainer().set(KEY, PersistentDataType.STRING,
			quest.getId().toString());
	}

	public static void tag(final ItemStack item, final Quest quest) {
		ItemTags.set(item, KEY, quest.getId().toString());
	}

	/** The id of the quest that placed this, or null for anything else. */
	public static UUID questIdOf(final PersistentDataHolder holder) {
		return parse(holder.getPersistentDataContainer()
			.get(KEY, PersistentDataType.STRING));
	}

	/** The id of the quest that handed this out, or null for anything else. */
	public static UUID questIdOf(final ItemStack item) {
		return parse(ItemTags.get(item, KEY));
	}

	public static boolean isFrom(final ItemStack item, final Quest quest) {
		return quest.getId().equals(questIdOf(item));
	}

	/** Takes every item the quest handed out from the inventory. */
	public static void removeFrom(final Inventory inventory, final Quest quest) {
		for (int slot = 0; slot < inventory.getSize(); slot++) {
			if (isFrom(inventory.getItem(slot), quest)) {
				inventory.setItem(slot, null);
			}
		}
	}

	private static UUID parse(final String id) {
		return id == null ? null : UUID.fromString(id);
	}
}
