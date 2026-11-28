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

package com.adeptum.questai.craft;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.*;

class WhetstonesTest {

	private PlayerMock player;
	private final Whetstones whetstones = new Whetstones();

	@BeforeEach
	void setUp() {
		player = MockBukkit.mock().addPlayer();
		player.getInventory().setItemInMainHand(CraftsmansWhetstone.create());
		final ItemStack worn = new ItemStack(Material.IRON_SWORD);
		worn.editMeta(Damageable.class, meta -> meta.setDamage(200));
		player.getInventory().setItemInOffHand(worn);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private PlayerInteractEvent rightClickOnAir() {
		return new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
			player.getInventory().getItemInMainHand(), null, BlockFace.SELF,
			EquipmentSlot.HAND);
	}

	private int wear() {
		return ((Damageable) player.getInventory().getItemInOffHand()
			.getItemMeta()).getDamage();
	}

	@Test
	void aStoneUsedInTheAirHonesTheOffHandPiece() {
		whetstones.onPlayerInteract(rightClickOnAir());

		assertTrue(wear() < 200);
		assertTrue(player.getInventory().getItemInMainHand().isEmpty(),
			"the stone is spent");
	}

	/** A plugin guarding the land the player stands on said no. */
	@Test
	void aStoneUseAnotherPluginRefusedHonesNothing() {
		final PlayerInteractEvent refused = rightClickOnAir();
		refused.setCancelled(true);

		whetstones.onPlayerInteract(refused);

		assertEquals(200, wear());
		assertTrue(CraftsmansWhetstone.isWhetstone(
			player.getInventory().getItemInMainHand()));
	}
}
