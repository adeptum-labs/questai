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

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

class ItemTagsTest {

	private static final NamespacedKey KEY = Keys.of("test");

	@BeforeEach
	void setUp() {
		MockBukkit.mock();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	/** Items tagged before the keys were made in one place still match. */
	@Test
	void keysKeepTheNamespaceSavedItemsCarry() {
		assertEquals(new NamespacedKey("questai", "relic"), Keys.of("relic"));
	}

	@Test
	void aTagReadsBackInItsOwnType() {
		final ItemStack item = new ItemStack(Material.BRICK);

		ItemTags.set(item, KEY, "marked");
		ItemTags.set(item, Keys.of("count"), PersistentDataType.BYTE, (byte) 1);

		assertEquals("marked", ItemTags.get(item, KEY));
		assertEquals((byte) 1,
			ItemTags.get(item, Keys.of("count"), PersistentDataType.BYTE));
	}

	@Test
	void anythingUntaggedReadsAsNothing() {
		assertNull(ItemTags.get(null, KEY));
		assertNull(ItemTags.get(new ItemStack(Material.AIR), KEY));
		assertNull(ItemTags.get(new ItemStack(Material.BRICK), KEY));
	}
}
