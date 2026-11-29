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

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.service.QuestGenerationService;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.TickedServerMock;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A villager's reply comes back from the model a while after it was asked
 * for, by when the player may have walked away or started talking to
 * someone else, and every one of them is a paid request.
 */
class ConversationManagerReplyTest {

	/** No feature on: the dialogue offers chat, quests and trade only. */
	private static final DialogueFeatures NO_FEATURES =
		new DialogueFeatures(null, null, null);

	private TickedServerMock server;
	private PluginMock plugin;
	private PlayerMock player;
	private final AtomicInteger asked = new AtomicInteger();
	/** Whether the model fails every call from now on. */
	private boolean failing;
	/** What the conversations take for the time, in milliseconds. */
	private long now = 1_000_000L;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new TickedServerMock());
		plugin = MockBukkit.createMockPlugin();
		server.addSimpleWorld("village");
		player = server.addPlayer();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private ConversationManager manager() {
		final ChatClient model = prompt -> {
			asked.incrementAndGet();
			if (failing) {
				throw new IllegalStateException("timed out");
			}
			return "Aldric speaks";
		};
		final VillagerProfileStore profiles = new VillagerProfileStore(plugin);
		final QuestManager quests = mock(QuestManager.class);
		when(quests.hasRoomForQuest(any())).thenReturn(true);
		return new ConversationManager(plugin, model, profiles,
			new QuestGiving(quests,
				new QuestGenerationService(plugin, model, profiles),
				(who, quest) -> { }),
			mock(Standings.class), NO_FEATURES, () -> now);
	}

	/** Greets a villager with a quest to give and lets the greeting land. */
	private void greetQuestGiver(final ConversationManager manager) {
		manager.startConversation(player, UUID.randomUUID(), "Aldric Vale",
			"FARMER", true, false, null);
		letRepliesLand();
	}

	private void askForQuest(final ConversationManager manager) {
		manager.handleClick(player, DialogueGui.CENTER_SLOT);
		manager.handleClick(player, DialogueGui.OPTION_2_SLOT);
	}

	private static void talk(final ConversationManager manager,
		final PlayerMock player, final String npcName) {

		manager.startConversation(player, UUID.randomUUID(), npcName, "FARMER",
			false, false, null);
	}

	/** Lets every reply asked for so far come back, and any it leads to. */
	private void letRepliesLand() {
		server.getScheduler().performTicks(10);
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

	/**
	 * A dialogue left for another window is ended only a tick later: a
	 * reply landing in between must not open it again.
	 */
	@Test
	void aReplyToADialogueLeftThisTickOpensNothing() {
		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		server.getScheduler().performOneTick();

		final Inventory chest = server.createInventory(null, 9);
		player.openInventory(chest);
		server.getScheduler().performOneTick();

		assertSame(chest, player.getOpenInventory().getTopInventory());
	}

	@Test
	void aReplyToAnOlderConversationLeavesTheNewerOneAlone() {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		talk(manager, player, "Edric Stone");
		final ConversationState edric = manager.getState(player);
		final Inventory greeting = player.getOpenInventory().getTopInventory();

		letRepliesLand();

		assertTrue(greeting == player.getOpenInventory().getTopInventory(),
			"Edric's window must stay open");
		assertSame(edric, manager.getState(player));
		assertEquals("Hello there, traveler.", edric.getLastAiResponse());
	}

	@Test
	void aDialogueWhoseWindowAnotherPluginKeptShutIsNone() {
		final ConversationManager manager = manager();
		server.getPluginManager().registerEvent(InventoryOpenEvent.class,
			new Listener() { }, EventPriority.HIGHEST,
			(listener, event) -> ((InventoryOpenEvent) event).setCancelled(true),
			plugin);

		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		assertFalse(manager.isInConversation(player));
		assertEquals(0, asked.get());
	}

	@Test
	void aGreetingRightAfterAReplyIsAnsweredWithoutTheModel() {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		assertEquals(1, asked.get());
		final ConversationState state = manager.getState(player);
		assertSame(ConversationPhase.GREETING, state.getPhase());
		assertEquals("Hello there, traveler.", state.getLastAiResponse());
		assertTrue(DialogueGui.isDialogueInventory(player.getOpenInventory()));
	}

	@Test
	void aGreetingWhileAReplyIsStillComingIsAnsweredWithoutTheModel() {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		assertEquals(1, asked.get());
		assertEquals("Hello there, traveler.",
			manager.getState(player).getLastAiResponse());
	}

	@Test
	void theModelIsAskedAgainOnceTheCooldownIsOver() {

		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand();
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;

		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		assertEquals(2, asked.get());
		assertEquals("Aldric speaks",
			manager.getState(player).getLastAiResponse());
	}

	/** Lets the cooldown run out, and the follow-up waiting on it land. */
	private void waitOutTheCooldown() {
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;
		server.getScheduler().performTicks(
			ConversationManager.REPLY_COOLDOWN_MILLIS / 50 + 10);
	}

	/** Two clicks inside a dialogue are no re-click to fend off. */
	@Test
	void chatRightAfterAReplyWaitsOutTheCooldownAndAsks() {
		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand();
		manager.handleClick(player, DialogueGui.CENTER_SLOT);

		manager.handleClick(player, DialogueGui.OPTION_1_SLOT);
		letRepliesLand();
		assertEquals(1, asked.get());
		assertSame(ConversationPhase.THINKING, manager.getState(player).getPhase());
		waitOutTheCooldown();

		assertEquals(2, asked.get());
		final ConversationState state = manager.getState(player);
		assertSame(ConversationPhase.CHAT_RESPONSE, state.getPhase());
		assertEquals("Aldric speaks", state.getLastAiResponse());
	}

	@Test
	void aQuestAskedForRightAfterAReplyIsToldOnceTheCooldownIsOver() {
		final ConversationManager manager = manager();
		greetQuestGiver(manager);

		askForQuest(manager);
		letRepliesLand();
		assertEquals(1, asked.get());
		waitOutTheCooldown();

		assertEquals(3, asked.get(), "the greeting, description and telling");
		final ConversationState state = manager.getState(player);
		assertSame(ConversationPhase.QUEST_OFFER, state.getPhase());
		assertEquals("Aldric speaks", state.getLastAiResponse());
		assertEquals("Aldric speaks", state.getPendingQuest().getTitle());
	}

	@Test
	void aFollowUpWaitingOnTheCooldownIsDroppedWithItsDialogue() {
		final ConversationManager manager = manager();
		talk(manager, player, "Aldric Vale");
		letRepliesLand();
		manager.handleClick(player, DialogueGui.CENTER_SLOT);
		manager.handleClick(player, DialogueGui.OPTION_1_SLOT);

		manager.endConversation(player);
		waitOutTheCooldown();

		assertEquals(1, asked.get());
		assertEquals(InventoryType.CRAFTING, player.getOpenInventory().getType());
	}

	@Test
	void aQuestIsDescribedAndToldOnceTheCooldownIsOver() {
		final ConversationManager manager = manager();
		greetQuestGiver(manager);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;

		askForQuest(manager);
		letRepliesLand();

		assertEquals(3, asked.get(), "the greeting, description and telling");
		assertEquals("Aldric speaks",
			manager.getState(player).getLastAiResponse());
	}

	@Test
	void aGreetingWhileAQuestIsStillComingIsAnsweredWithoutTheModel() {
		final ConversationManager manager = manager();
		greetQuestGiver(manager);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;

		askForQuest(manager);
		manager.endConversation(player);
		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		assertEquals(2, asked.get(), "the greeting and the quest's description");
		assertEquals("Hello there, traveler.",
			manager.getState(player).getLastAiResponse());
	}

	@Test
	void aQuestDescribedAfterItsDialogueClosedOnlyCoolsThePlayerDown() {
		final ConversationManager manager = manager();
		greetQuestGiver(manager);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;
		askForQuest(manager);
		manager.endConversation(player);
		letRepliesLand();
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;

		talk(manager, player, "Aldric Vale");
		letRepliesLand();

		assertEquals(3, asked.get(),
			"the greeting, the description and the next greeting");
		assertEquals("Aldric speaks",
			manager.getState(player).getLastAiResponse());
	}

	@Test
	void aQuestTheModelCouldNotDescribeIsOfferedWithoutAskingAgain() {
		final ConversationManager manager = manager();
		greetQuestGiver(manager);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;
		failing = true;
		plugin.getLogger().setUseParentHandlers(false);

		askForQuest(manager);
		letRepliesLand();

		assertEquals(2, asked.get(), "the greeting and the failed description");
		final ConversationState state = manager.getState(player);
		assertSame(ConversationPhase.QUEST_OFFER, state.getPhase());
		assertEquals("I have a task for you, traveler.",
			state.getLastAiResponse());
		final Quest quest = state.getPendingQuest();
		assertEquals(quest.getObjective().describe(), quest.getTitle(),
			"what the villager remembers it by says what it was");
	}
}
