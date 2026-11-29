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

package com.adeptum.questai;

import com.adeptum.questai.dialogue.ConversationManager;
import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WanderingPeasantPluginTest {

	private ServerMock server;
	private WorldMock world;
	private ConversationManager conversations;
	private WanderingPeasantPlugin peasants;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		world = server.addSimpleWorld("road");
		conversations = mock(ConversationManager.class);
		peasants = new WanderingPeasantPlugin(MockBukkit.createMockPlugin(),
			conversations, prompt -> "Tobin Reed");
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private PlayerInteractEntityEvent click(final PlayerMock player,
		final WanderingTrader peasant, final EquipmentSlot hand) {

		final PlayerInteractEntityEvent event =
			new PlayerInteractEntityEvent(player, peasant, hand);
		peasants.onTraderInteract(event);
		return event;
	}

	/** Both hands click: a second dialogue would replace the paid first. */
	@Test
	void onlyTheMainHandOfAClickTalksToAPeasant() {
		final PlayerMock player = server.addPlayer();
		assertTrue(peasants.summonPeasant(player));
		final WanderingTrader peasant =
			world.getEntitiesByClass(WanderingTrader.class).iterator().next();

		click(player, peasant, EquipmentSlot.HAND);
		final PlayerInteractEntityEvent offHand =
			click(player, peasant, EquipmentSlot.OFF_HAND);

		assertTrue(offHand.isCancelled(), "nor lets the peasant trade");
		verify(conversations, times(1)).startConversation(any(), any(), any(),
			any(), anyBoolean(), anyBoolean(), any());
	}

	@Test
	void aPeasantWhoseDeathAnotherPluginCancelledStillTalks() {
		final PlayerMock player = server.addPlayer();
		assertTrue(peasants.summonPeasant(player));
		final WanderingTrader peasant =
			world.getEntitiesByClass(WanderingTrader.class).iterator().next();
		final PluginMock plugin = MockBukkit.createMockPlugin();
		server.getPluginManager().registerEvents(peasants, plugin);
		server.getPluginManager().registerEvent(EntityDeathEvent.class,
			new Listener() { }, EventPriority.HIGHEST,
			(listener, event) -> ((EntityDeathEvent) event).setCancelled(true),
			plugin);

		peasant.damage(100);
		click(player, peasant, EquipmentSlot.HAND);

		verify(conversations).startConversation(any(), any(), any(),
			any(), anyBoolean(), anyBoolean(), any());
	}

	@Test
	void aClickAnotherPluginCancelledDoesNotTalk() {
		final PlayerMock player = server.addPlayer();
		assertTrue(peasants.summonPeasant(player));
		final WanderingTrader peasant =
			world.getEntitiesByClass(WanderingTrader.class).iterator().next();
		server.getPluginManager().registerEvents(peasants,
			MockBukkit.createMockPlugin());
		final PlayerInteractEntityEvent click =
			new PlayerInteractEntityEvent(player, peasant, EquipmentSlot.HAND);
		click.setCancelled(true);

		server.getPluginManager().callEvent(click);

		verifyNoInteractions(conversations);
	}
}
