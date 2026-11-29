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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class InventoriesTest {

	private ServerMock server;
	private PlayerMock player;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		server.addSimpleWorld("world");
		player = server.addPlayer();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	@Test
	void whatFitsIsGivenAndNothingDropped() {
		assertTrue(Inventories.giveOrDrop(player, new ItemStack(Material.DIAMOND, 3)));

		assertTrue(player.getInventory().containsAtLeast(
			new ItemStack(Material.DIAMOND), 3));
		assertTrue(player.getWorld().getEntitiesByClass(Item.class).isEmpty());
	}

	@Test
	void whatDoesNotFitIsDroppedAtThePlayersFeet() {
		for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
			player.getInventory().setItem(slot, new ItemStack(Material.DIRT, 64));
		}

		assertFalse(Inventories.giveOrDrop(player, new ItemStack(Material.DIAMOND, 3)));

		final var dropped = player.getWorld().getEntitiesByClass(Item.class);
		assertEquals(1, dropped.size());
		assertEquals(3, dropped.iterator().next().getItemStack().getAmount());
	}

	@Test
	void takeTakesAcrossStacksAndTheOffHand() {
		player.getInventory().addItem(new ItemStack(Material.WHEAT, 64),
			new ItemStack(Material.WHEAT, 3));
		player.getInventory().setItemInOffHand(new ItemStack(Material.WHEAT, 5));

		assertEquals(70, Inventories.take(player, Material.WHEAT, 70));

		assertEquals(2, Inventories.count(player, Material.WHEAT));
	}

	@Test
	void takeTakesNoMoreThanIsThere() {
		player.getInventory().addItem(new ItemStack(Material.WHEAT, 3));

		assertEquals(3, Inventories.take(player, Material.WHEAT, 5));

		assertEquals(0, Inventories.count(player, Material.WHEAT));
	}
}
