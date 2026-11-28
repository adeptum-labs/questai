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

package com.adeptum.questai.relic;

import com.adeptum.questai.WanderingPeasantPlugin;
import com.adeptum.questai.villager.VillagerProfileStore;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RelicListenerTest {

	private PlayerMock player;
	private WanderingPeasantPlugin peasants;
	private RelicListener relics;

	@BeforeEach
	void setUp() {
		final ServerMock server = MockBukkit.mock();
		server.addSimpleWorld("relics");
		player = server.addPlayer();
		peasants = mock(WanderingPeasantPlugin.class);
		relics = new RelicListener(mock(VillagerProfileStore.class), peasants);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private PlayerInteractEvent ringOnAir() {
		player.getInventory().setItemInMainHand(
			RelicItems.create(QuestRelic.PEDDLERS_BELL));
		return new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR,
			player.getInventory().getItemInMainHand(), null, BlockFace.SELF,
			EquipmentSlot.HAND);
	}

	@Test
	void aBellRungInTheAirSummonsAPeasant() {
		relics.onPlayerInteract(ringOnAir());

		verify(peasants).summonPeasant(player);
	}

	/** A plugin guarding the land the player stands on said no. */
	@Test
	void aBellAnotherPluginRefusedSummonsNoOne() {
		final PlayerInteractEvent refused = ringOnAir();
		refused.setCancelled(true);

		relics.onPlayerInteract(refused);

		verify(peasants, never()).summonPeasant(any());
	}
}
