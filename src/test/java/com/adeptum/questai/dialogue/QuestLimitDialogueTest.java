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
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.service.QuestGenerationService;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.TickedServerMock;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** A player holds only so many quests at once, and is told so. */
class QuestLimitDialogueTest {

	/** No feature on: the dialogue offers chat, quests and trade only. */
	private static final DialogueFeatures NO_FEATURES =
		new DialogueFeatures(null, null, null);

	private TickedServerMock server;
	private PlayerMock player;
	private QuestManager quests;
	private ConversationManager manager;
	private final AtomicInteger asked = new AtomicInteger();
	private long now = 1_000_000L;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new TickedServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		server.addSimpleWorld("village");
		player = server.addPlayer();
		quests = new QuestManager(plugin);
		final ChatClient model = prompt -> {
			asked.incrementAndGet();
			return "Aldric speaks";
		};
		final VillagerProfileStore profiles = new VillagerProfileStore(plugin);
		manager = new ConversationManager(plugin, model, profiles,
			new QuestGiving(quests, new QuestGenerationService(plugin, model,
				profiles), (who, quest) -> { }),
			mock(Standings.class), NO_FEATURES, () -> now);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private void holdQuests(final int count) {
		for (int i = 0; i < count; i++) {
			final QuestObjective objective = new QuestObjective();
			objective.setType(QuestObjective.Type.KILL);
			objective.setTarget("ZOMBIE");
			objective.setAmount(5);
			final Quest quest = new Quest();
			quest.setTitle("Quest " + i);
			quest.setObjective(objective);
			quests.assignQuest(player, quest);
		}
	}

	/** Greets a villager with work to give and goes on to the options. */
	private void greetQuestGiver() {
		manager.startConversation(player, UUID.randomUUID(), "Aldric Vale",
			"FARMER", true, false, null);
		server.getScheduler().performTicks(10);
		now += ConversationManager.REPLY_COOLDOWN_MILLIS;
		manager.handleClick(player, DialogueGui.CENTER_SLOT);
	}

	private ItemStack questButton() {
		return player.getOpenInventory().getTopInventory()
			.getItem(DialogueGui.OPTION_2_SLOT);
	}

	@Test
	void aPlayerWithRoomIsOfferedTheVillagersWork() {
		holdQuests(QuestManager.MAX_ACTIVE_QUESTS - 1);

		greetQuestGiver();

		assertEquals(Material.GREEN_DYE, questButton().getType());
	}

	@Test
	void aPlayerWithAFullLogIsToldWhyNoWorkIsOffered() {
		holdQuests(QuestManager.MAX_ACTIVE_QUESTS);

		greetQuestGiver();
		manager.handleClick(player, DialogueGui.OPTION_2_SLOT);
		server.getScheduler().performTicks(10);

		assertEquals(Material.GRAY_DYE, questButton().getType());
		assertEquals(ConversationPhase.OPTIONS, manager.getState(player).getPhase());
		assertEquals(1, asked.get(), "only the greeting was asked for");
	}

	@Test
	void aPlayerWithAFullLogIsNotHintedAtWork() {
		holdQuests(QuestManager.MAX_ACTIVE_QUESTS);
		greetQuestGiver();

		manager.handleClick(player, DialogueGui.OPTION_1_SLOT);
		server.getScheduler().performTicks(10);

		assertEquals(Material.GRAY_STAINED_GLASS_PANE, questButton().getType());
	}
}
