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

package com.adeptum.questai.dialogue;

import com.adeptum.questai.utility.TickedServerMock;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** A dialogue window's clicks go to its conversation, and its close ends it. */
class DialogueWindowListenerTest {

	private TickedServerMock server;
	private PlayerMock player;
	private ConversationManager conversations;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new TickedServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		server.addSimpleWorld("village");
		player = server.addPlayer();
		conversations = mock(ConversationManager.class);
		server.getPluginManager().registerEvents(
			new DialogueWindowListener(plugin, conversations), plugin);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private InventoryClickEvent click(final int slot) {
		final InventoryClickEvent event = new InventoryClickEvent(
			player.getOpenInventory(), InventoryType.SlotType.CONTAINER, slot,
			ClickType.LEFT, InventoryAction.PICKUP_ALL);
		server.getPluginManager().callEvent(event);
		return event;
	}

	private void openGreeting() {
		player.openInventory(DialogueGui.createGreeting("Edric Stone", "FARMER",
			"Hello there."));
	}

	@Test
	void aButtonClickedGoesToTheConversationAndStaysInTheWindow() {
		openGreeting();

		assertTrue(click(DialogueGui.CENTER_SLOT).isCancelled());

		verify(conversations).handleClick(player, DialogueGui.CENTER_SLOT);
	}

	@Test
	void aClickOnNothingIsCancelledAndGoesNowhere() {
		player.openInventory(DialogueGui.createOptions("Edric Stone", "Hello.",
			DialogueOptions.builder().build()));
		player.getOpenInventory().getTopInventory()
			.setItem(DialogueGui.OPTION_2_SLOT, null);

		assertTrue(click(DialogueGui.OPTION_2_SLOT).isCancelled());

		verify(conversations, never()).handleClick(any(), anyInt());
	}

	@Test
	void aClickInAnotherWindowIsLeftAlone() {
		player.openInventory(server.createInventory(null, 27));

		assertFalse(click(0).isCancelled());

		verifyNoInteractions(conversations);
	}

	@Test
	void aDialogueClosedEndsItsConversationATickOn() {
		when(conversations.isInConversation(player)).thenReturn(true);
		openGreeting();

		player.closeInventory();
		verify(conversations, never()).endConversation(player);
		server.getScheduler().performOneTick();

		verify(conversations).endConversation(player);
	}

	/** Each screen of a dialogue opens in place of the one before. */
	@Test
	void aDialogueClosedForItsNextScreenGoesOn() {
		when(conversations.isInConversation(player)).thenReturn(true);
		openGreeting();

		player.openInventory(DialogueGui.createThinking("Edric Stone", "FARMER"));
		server.getScheduler().performOneTick();

		verify(conversations, never()).endConversation(player);
	}
}
