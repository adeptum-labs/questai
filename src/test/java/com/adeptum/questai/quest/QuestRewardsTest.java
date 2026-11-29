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

package com.adeptum.questai.quest;

import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.relic.QuestRelic;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.VillagerPersona;
import com.adeptum.questai.villager.VillagerProfileStore;
import com.gmail.nossr50.api.ExperienceAPI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** What a quest done pays: experience, standing, the chain's next step. */
class QuestRewardsTest {

	private ServerMock server;
	private PluginMock plugin;
	private PlayerMock player;
	private MockedStatic<ExperienceAPI> xp;
	private QuestManager quests;
	private VillagerProfileStore profiles;
	private Standings standings;
	private VillageEventManager events;
	private VillageFortification fortification;
	private QuestRewards rewards;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		server.addSimpleWorld("village");
		player = server.addPlayer();
		xp = mockStatic(ExperienceAPI.class);
		quests = new QuestManager(plugin);
		profiles = new VillagerProfileStore(plugin);
		standings = mock(Standings.class);
		events = mock(VillageEventManager.class);
		fortification = mock(VillageFortification.class);
		rewards = new QuestRewards(plugin.getLogger(), quests, profiles,
			standings, events, fortification);
	}

	@AfterEach
	void tearDown() {
		xp.close();
		MockBukkit.unmock();
	}

	private UUID giver() {
		final UUID giver = UUID.randomUUID();
		profiles.register(giver,
			new VillagerPersona("Edric Stone", List.of("kind"), "Hello."), "FARMER");
		return giver;
	}

	private QuestProgress takeOn(final UUID giver) {
		final QuestObjective objective = new QuestObjective();
		objective.setType(QuestObjective.Type.KILL);
		objective.setTarget("ZOMBIE");
		objective.setAmount(3);
		final Quest quest = new Quest();
		quest.setTitle("Turnip Trouble");
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quest.setVillagerUuid(giver);
		quests.assignQuest(player, quest);
		return quests.findQuest(player, quest.getId());
	}

	private boolean complete(final QuestProgress progress) {
		return rewards.complete(player, progress, "Done.");
	}

	private void assertPaid(final int amount) {
		xp.verify(() -> ExperienceAPI.addXP(eq(player), eq("MINING"), eq(amount),
			anyString()));
	}

	@Test
	void aQuestDonePaysItsExperienceAndThanksItsGiver() {
		final UUID giver = giver();
		final QuestProgress progress = takeOn(giver);

		assertTrue(complete(progress));

		assertPaid(100);
		assertFalse(quests.hasActiveQuest(player));
		assertEquals(MemoryEvent.Type.QUEST_COMPLETED, profiles.get(giver)
			.getPlayers().get(player.getUniqueId()).getEvents().get(0).type());
		assertTrue(collectMessages().contains("Done. §7— §aEdric Stone§7 is grateful."));
		verify(standings).change(eq(player), any(Location.class), anyInt());
	}

	@Test
	void aQuestDoneTwiceIsPaidOnce() {
		final QuestProgress progress = takeOn(giver());
		complete(progress);

		assertFalse(complete(progress));

		xp.verify(() -> ExperienceAPI.addXP(any(Player.class), anyString(),
			anyInt(), anyString()), times(1));
	}

	@Test
	void theQuillTheFestivalAndTheBellEachRaiseThePay() {
		player.getInventory().addItem(RelicItems.create(QuestRelic.ELDERS_QUILL));
		when(events.festivalBoostApplies(any())).thenReturn(true);
		when(fortification.bellBoostApplies(any())).thenReturn(true);

		complete(takeOn(giver()));

		// 100, a quarter more for the quill, half again for the festival,
		// and a quarter more under the bell
		assertPaid(235);
	}

	@Test
	void aSouredStandingCutsThePay() {
		when(standings.at(any(), eq(player.getUniqueId()))).thenReturn(-10);

		complete(takeOn(giver()));

		assertPaid(80);
	}

	@Test
	void aHighStandingRaisesThePay() {
		when(standings.at(any(), eq(player.getUniqueId()))).thenReturn(60);

		complete(takeOn(giver()));

		assertPaid(110);
	}

	@Test
	void aChainStepDoneMovesTheChainOn() {
		final UUID giver = giver();
		profiles.openChain(giver, player.getUniqueId(), 3, "First Step");
		final QuestProgress step = takeOn(giver);
		step.getQuest().setChainStep(2);
		step.getQuest().setChainLength(3);

		complete(step);

		assertEquals(3, profiles.chainState(giver, player.getUniqueId()).step());
		assertEquals("Turnip Trouble",
			profiles.chainState(giver, player.getUniqueId()).lastTitle());
	}

	@Test
	void theLastStepOfAChainDoneEndsIt() {
		final UUID giver = giver();
		profiles.openChain(giver, player.getUniqueId(), 2, "First Step");
		final QuestProgress finale = takeOn(giver);
		finale.getQuest().setChainStep(2);
		finale.getQuest().setChainLength(2);

		complete(finale);

		assertNull(profiles.chainState(giver, player.getUniqueId()));
		assertTrue(collectMessages()
			.contains("§6You have seen this matter through to its end!"));
	}

	@Test
	void aQuestWhosePayFailsIsStillDone() {
		xp.when(() -> ExperienceAPI.addXP(any(Player.class), anyString(),
			anyInt(), anyString())).thenThrow(new IllegalStateException("no profile"));
		plugin.getLogger().setUseParentHandlers(false);
		final QuestProgress progress = takeOn(giver());

		assertTrue(complete(progress));

		assertFalse(quests.hasActiveQuest(player));
	}

	private List<String> collectMessages() {
		final List<String> said = new ArrayList<>();
		for (String message = player.nextMessage(); message != null;
			message = player.nextMessage()) {
			said.add(message);
		}
		return said;
	}
}
