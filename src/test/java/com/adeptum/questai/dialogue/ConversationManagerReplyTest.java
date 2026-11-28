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

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A villager's reply comes back from the model a while after it was asked
 * for, by when the player may have walked away or started talking to
 * someone else.
 */
class ConversationManagerReplyTest {

	private ServerMock server;
	private PluginMock plugin;
	private PlayerMock player;
	/** Holds Edric's replies back until counted down. */
	private final CountDownLatch edricMayAnswer = new CountDownLatch(1);

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		player = server.addPlayer();
	}

	@AfterEach
	void tearDown() {
		edricMayAnswer.countDown();
		MockBukkit.unmock();
	}

	private ConversationManager manager() {
		return new ConversationManager(plugin, prompt -> {
			if (prompt.contains("Edric")) {
				awaitQuietly(edricMayAnswer);
				return "Edric speaks";
			}
			return "Aldric speaks";
		}, null);
	}

	private static void awaitQuietly(final CountDownLatch latch) {
		try {
			latch.await();
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static void talk(final ConversationManager manager,
		final PlayerMock player, final String npcName) {

		manager.startConversation(player, UUID.randomUUID(), npcName, "FARMER",
			false, false, null);
	}

	private void letRepliesLand() {
		server.getScheduler().waitAsyncTasksFinished();
		server.getScheduler().performOneTick();
	}

	@Test
	void aReplyToAConversationClosedMeanwhileOpensNothing() {
		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		manager.endConversation(player);

		letRepliesLand();

		assertEquals(InventoryType.CRAFTING, player.getOpenInventory().getType(),
			"only the player's own inventory is open");
		assertFalse(manager.isInConversation(player));
	}

	@Test
	void aReplyToAnOlderConversationLeavesTheNewerOneAlone() {
		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		server.getScheduler().waitAsyncTasksFinished();
		talk(manager, player, "Edric Stone");
		final ConversationState edric = manager.getState(player);
		final Inventory thinking = player.getOpenInventory().getTopInventory();

		server.getScheduler().performOneTick();

		assertTrue(thinking == player.getOpenInventory().getTopInventory(),
			"Edric's window must stay open");
		assertSame(ConversationPhase.THINKING, edric.getPhase());
		edricMayAnswer.countDown();
		letRepliesLand();
		assertEquals("Edric speaks", edric.getLastAiResponse());
	}
}
