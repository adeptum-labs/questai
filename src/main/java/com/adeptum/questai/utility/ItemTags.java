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

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Tags an item in its persistent data and reads the tag back, so the
 * plugin tells its own items apart by something a rename cannot forge.
 */
public final class ItemTags {

	private ItemTags() {
	}

	public static void set(final ItemStack item, final NamespacedKey key,
		final String value) {

		set(item, key, PersistentDataType.STRING, value);
	}

	public static <P, C> void set(final ItemStack item, final NamespacedKey key,
		final PersistentDataType<P, C> type, final C value) {

		final ItemMeta meta = item.getItemMeta();
		meta.getPersistentDataContainer().set(key, type, value);
		item.setItemMeta(meta);
	}

	/** The text tagged under the key, or null for any other item. */
	public static String get(final ItemStack item, final NamespacedKey key) {
		return get(item, key, PersistentDataType.STRING);
	}

	/** The value tagged under the key, or null for any other item. */
	public static <P, C> C get(final ItemStack item, final NamespacedKey key,
		final PersistentDataType<P, C> type) {

		if (item == null) {
			return null;
		}
		final ItemMeta meta = item.getItemMeta();
		return meta == null ? null : meta.getPersistentDataContainer().get(key, type);
	}
}
