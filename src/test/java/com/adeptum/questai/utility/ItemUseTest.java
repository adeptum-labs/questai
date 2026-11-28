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
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

class ItemUseTest {

	private Player player;

	@BeforeEach
	void setUp() {
		player = MockBukkit.mock().addPlayer();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private PlayerInteractEvent click(final Action action,
		final EquipmentSlot hand) {

		return new PlayerInteractEvent(player, action,
			new ItemStack(Material.BRICK), null, BlockFace.SELF, hand);
	}

	@Test
	void aRightClickOnAirUsesTheItemThoughItComesCancelled() {
		final PlayerInteractEvent air =
			click(Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND);

		assertTrue(air.isCancelled());
		assertTrue(ItemUse.ofMainHand(air));
	}

	/** As a plugin guarding land does: the item is used for nothing. */
	@Test
	void aClickAnotherPluginRefusedUsesNothing() {
		final PlayerInteractEvent refused =
			click(Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND);
		refused.setCancelled(true);
		final PlayerInteractEvent itemDenied =
			click(Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND);
		itemDenied.setUseItemInHand(Event.Result.DENY);

		assertFalse(ItemUse.ofMainHand(refused));
		assertFalse(ItemUse.ofMainHand(itemDenied));
	}

	@Test
	void onlyARightClickOfTheMainHandUsesTheItem() {
		assertFalse(ItemUse.ofMainHand(
			click(Action.RIGHT_CLICK_AIR, EquipmentSlot.OFF_HAND)));
		assertFalse(ItemUse.ofMainHand(
			click(Action.LEFT_CLICK_AIR, EquipmentSlot.HAND)));
	}
}
