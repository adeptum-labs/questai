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
import com.adeptum.questai.villager.ChainState;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A conversation walked through as a player clicks it: the thinking
 * screen holds every click until the villager's line is in, and a quest
 * offered is taken on or turned down.
 */
class ConversationManagerTest {

	/** No feature on: the dialogue offers chat, quests and trade only. */
	private static final DialogueFeatures NO_FEATURES =
		new DialogueFeatures(null, null, null);

	private static final UUID VILLAGER = UUID.randomUUID();

	private TickedServerMock server;
	private PluginMock plugin;
	private PlayerMock player;
	private VillagerProfileStore profiles;
	private QuestManager quests;
	/** What the conversations take for the time, in milliseconds. */
	private long now = 1_000_000L;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new TickedServerMock());
		plugin = MockBukkit.createMockPlugin();
		server.addSimpleWorld("village");
		player = server.addPlayer();
		profiles = mock(VillagerProfileStore.class);
		quests = mock(QuestManager.class);
		when(quests.hasRoomForQuest(any())).thenReturn(true);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private ConversationManager managerWith(
		final BiConsumer<Player, Quest> onAccepted) {

		final ChatClient model = prompt -> "Turnip Trouble\nThe turnips are gone.";
		return new ConversationManager(plugin, model, profiles,
			new QuestGiving(quests, new QuestGenerationService(plugin, model,
				profiles), onAccepted),
			mock(Standings.class), NO_FEATURES, () -> now);
	}

	private ConversationManager manager() {
		return managerWith((who, quest) -> { });
	}

	private void greet(final ConversationManager manager) {
		manager.startConversation(player, VILLAGER, "Edric Stone", "FARMER",
			true, false, null);
	}

	/** Lets the line asked for come back, and the cooldown after it pass. */
	private void letTheLineLand() {
		server.getScheduler().performTicks(10);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;
	}

	/** Walks the dialogue up to the quest's accept and reject buttons. */
	private void offeredAQuest(final ConversationManager manager) {
		greet(manager);
		letTheLineLand();
		manager.handleClick(player, DialogueGui.CENTER_SLOT);
		manager.handleClick(player, DialogueGui.OPTION_2_SLOT);
		letTheLineLand();
		manager.handleClick(player, DialogueGui.CENTER_SLOT);
		assertSame(ConversationPhase.QUEST_ACCEPT_REJECT,
			manager.getState(player).getPhase());
	}

	private void inAChain() {
		when(profiles.chainState(VILLAGER, player.getUniqueId()))
			.thenReturn(new ChainState(2, 3, "First Step"));
	}

	@Test
	void clicksWhileTheVillagerThinksAreIgnored() {
		final ConversationManager manager = manager();
		greet(manager);

		for (final int slot : new int[]{
			DialogueGui.OPTION_1_SLOT, DialogueGui.OPTION_2_SLOT,
			DialogueGui.OPTION_3_SLOT, DialogueGui.OPTION_4_SLOT,
			DialogueGui.CENTER_SLOT}) {

			assertDoesNotThrow(() -> manager.handleClick(player, slot));
		}

		assertSame(ConversationPhase.THINKING, manager.getState(player).getPhase());
	}

	@Test
	void continuingFromTheGreetingShowsTheOptions() {
		final ConversationManager manager = manager();
		greet(manager);
		letTheLineLand();

		manager.handleClick(player, DialogueGui.CENTER_SLOT);

		assertSame(ConversationPhase.OPTIONS, manager.getState(player).getPhase());
	}

	@Test
	void rejectingAChainStepClearsTheChain() {
		inAChain();
		final ConversationManager manager = manager();
		offeredAQuest(manager);

		manager.handleClick(player, DialogueGui.OPTION_4_SLOT);

		verify(profiles).clearChain(VILLAGER, player.getUniqueId());
	}

	@Test
	void rejectingAPlainQuestLeavesChainsAlone() {
		final ConversationManager manager = manager();
		offeredAQuest(manager);

		manager.handleClick(player, DialogueGui.OPTION_4_SLOT);

		verify(profiles, never()).clearChain(any(), any());
		assertFalse(manager.isInConversation(player));
	}

	@Test
	void acceptingAQuestTakesItOnAndNamesItByItsTitle() {
		final ConversationManager manager = manager();
		offeredAQuest(manager);

		manager.handleClick(player, DialogueGui.OPTION_1_SLOT);

		verify(quests).assignQuest(eq(player), any());
		assertTrue(messages().contains(
			"\u00a7aYou have accepted the quest: Turnip Trouble"));
	}

	/** A quest's find whose ground is loaded may be lost at once. */
	@Test
	void aQuestIsToldAcceptedBeforeAnythingItsAcceptingSays() {
		final ConversationManager manager = managerWith(
			(who, quest) -> who.sendMessage("The trail has gone cold."));
		offeredAQuest(manager);
		messages();

		manager.handleClick(player, DialogueGui.OPTION_1_SLOT);

		assertEquals(List.of("\u00a7aYou have accepted the quest: Turnip Trouble",
			"The trail has gone cold."), messages());
	}

	private List<String> messages() {
		final List<String> said = new ArrayList<>();
		for (String message = player.nextMessage(); message != null;
			message = player.nextMessage()) {
			said.add(message);
		}
		return said;
	}
}
