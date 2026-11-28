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
import java.util.concurrent.atomic.AtomicInteger;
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
 * someone else, and every one of them is a paid request.
 */
class ConversationManagerReplyTest {

	private ServerMock server;
	private PluginMock plugin;
	private PlayerMock player;
	private final AtomicInteger asked = new AtomicInteger();
	/** What the conversations take for the time, in milliseconds. */
	private long now = 1_000_000L;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		player = server.addPlayer();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private ConversationManager manager() {
		return new ConversationManager(plugin, prompt -> {
			asked.incrementAndGet();
			return "Aldric speaks";
		}, null, () -> now);
	}

	private static void talk(final ConversationManager manager,
		final PlayerMock player, final String npcName) {

		manager.startConversation(player, UUID.randomUUID(), npcName, "FARMER",
			false, false, null);
	}

	/**
	 * Lets the model be asked until it has been {@code asks} times in all,
	 * and its replies come back. The mock scheduler may report its pool
	 * idle before a task it was handed has started, so the count, not the
	 * scheduler, tells when a call is under way.
	 */
	private void letRepliesLand(final int asks) throws InterruptedException {
		final long giveUpAt = System.currentTimeMillis() + 5_000L;
		while (asked.get() < asks && System.currentTimeMillis() < giveUpAt) {
			server.getScheduler().performOneTick();
			Thread.sleep(1);
		}
		// Long enough for a call nobody expected to show up in the count
		server.getScheduler().performOneTick();
		Thread.sleep(20);
		server.getScheduler().waitAsyncTasksFinished();
		server.getScheduler().performOneTick();
	}

	@Test
	void aReplyToAConversationClosedMeanwhileOpensNothing()
		throws InterruptedException {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		manager.endConversation(player);

		letRepliesLand(1);

		assertEquals(InventoryType.CRAFTING, player.getOpenInventory().getType(),
			"only the player's own inventory is open");
		assertFalse(manager.isInConversation(player));
	}

	@Test
	void aReplyToAnOlderConversationLeavesTheNewerOneAlone()
		throws InterruptedException {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		talk(manager, player, "Edric Stone");
		final ConversationState edric = manager.getState(player);
		final Inventory greeting = player.getOpenInventory().getTopInventory();

		letRepliesLand(1);

		assertTrue(greeting == player.getOpenInventory().getTopInventory(),
			"Edric's window must stay open");
		assertSame(edric, manager.getState(player));
		assertEquals("Hello there, traveler.", edric.getLastAiResponse());
	}

	@Test
	void aGreetingRightAfterAReplyIsAnsweredWithoutTheModel()
		throws InterruptedException {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand(1);

		talk(manager, player, "Aldric Vale");
		letRepliesLand(1);

		assertEquals(1, asked.get());
		final ConversationState state = manager.getState(player);
		assertSame(ConversationPhase.GREETING, state.getPhase());
		assertEquals("Hello there, traveler.", state.getLastAiResponse());
		assertTrue(DialogueGui.isDialogueInventory(player.getOpenInventory()));
	}

	@Test
	void aGreetingWhileAReplyIsStillComingIsAnsweredWithoutTheModel()
		throws InterruptedException {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		talk(manager, player, "Aldric Vale");
		letRepliesLand(1);

		assertEquals(1, asked.get());
		assertEquals("Hello there, traveler.",
			manager.getState(player).getLastAiResponse());
	}

	@Test
	void theModelIsAskedAgainOnceTheCooldownIsOver()
		throws InterruptedException {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand(1);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;

		talk(manager, player, "Aldric Vale");
		letRepliesLand(2);

		assertEquals(2, asked.get());
		assertEquals("Aldric speaks",
			manager.getState(player).getLastAiResponse());
	}

	@Test
	void chatRightAfterAReplyGetsALineWithoutTheModel()
		throws InterruptedException {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand(1);
		manager.handleClick(player, DialogueGui.CENTER_SLOT);

		manager.handleClick(player, DialogueGui.OPTION_1_SLOT);
		letRepliesLand(1);

		assertEquals(1, asked.get());
		final ConversationState state = manager.getState(player);
		assertSame(ConversationPhase.CHAT_RESPONSE, state.getPhase());
		assertEquals("Nice weather today, isn't it?", state.getLastAiResponse());
	}
}
