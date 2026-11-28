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
import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.service.QuestGenerationService;
import com.adeptum.questai.villager.VillagerProfileStore;
import com.gmail.nossr50.api.ExperienceAPI;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.map.MapViewMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Quests found out in the world: a hidden villager to find, a treasure
 * chest to open, each only for the player who took the quest on.
 */
class QuestObjectiveCompletionTest {

	private ServerMock server;
	private WorldMock world;
	private RandomQuestPlugin quests;
	private BiConsumer<Player, Quest> accepted;
	private MockedStatic<ExperienceAPI> xp;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new MapStandInServer());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		world = server.addSimpleWorld("quest");
		xp = mockStatic(ExperienceAPI.class);
		final ConversationManager conversations = mock(ConversationManager.class);
		quests = new RandomQuestPlugin(plugin, conversations,
			mock(QuestGenerationService.class), prompt -> "Edric Stone",
			new VillagerProfileStore(plugin), mock(VillageEventManager.class),
			null);
		server.getPluginManager().registerEvents(quests, plugin);
		quests.onEnable();

		@SuppressWarnings("unchecked")
		final ArgumentCaptor<BiConsumer<Player, Quest>> handler =
			ArgumentCaptor.forClass(BiConsumer.class);
		verify(conversations).setQuestAcceptHandler(handler.capture());
		accepted = handler.getValue();
	}

	/** The mock server cannot centre a map or have it track a position. */
	private static final class MapStandInServer extends ServerMock {
		private int maps;

		@Override
		public MapViewMock createMap(final World world) {
			return new MapViewMock(world, ++maps) {
				@Override
				public void setTrackingPosition(final boolean tracking) {
					// What the map shows is of no interest here
				}

				@Override
				public void setCenterX(final int x) {
					// What the map shows is of no interest here
				}

				@Override
				public void setCenterZ(final int z) {
					// What the map shows is of no interest here
				}
			};
		}
	}

	@AfterEach
	void tearDown() {
		xp.close();
		MockBukkit.unmock();
	}

	/** Takes a quest on as the dialogue does on accept. */
	private Quest takeOn(final Player player, final QuestObjective.Type type,
		final Location destination) {

		final QuestObjective objective = new QuestObjective();
		objective.setType(type);
		final Quest quest = new Quest();
		quest.setShortTitle("Far Away");
		quest.setTitle("Far away, something waits.");
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quest.setDestination(destination);
		quest.setVillagerUuid(UUID.randomUUID());
		quests.getQuestManager().assignQuest(player, quest);
		accepted.accept(player, quest);
		return quest;
	}

	private boolean isActive(final Player player, final Quest quest) {
		return quests.getQuestManager().getActiveQuests(player).stream()
			.anyMatch(progress -> progress.getQuest() == quest);
	}

	private Villager hiddenVillagerAt(final Location destination) {
		final List<Villager> found = world.getEntitiesByClass(Villager.class)
			.stream()
			.filter(v -> v.getLocation().distanceSquared(destination) < 1)
			.toList();
		assertEquals(1, found.size());
		return found.get(0);
	}

	private void click(final Player player, final Villager villager) {
		server.getPluginManager().callEvent(
			new PlayerInteractEntityEvent(player, villager));
	}

	private Chest chestAt(final Location destination) {
		assertEquals(Material.CHEST, destination.getBlock().getType());
		return (Chest) destination.getBlock().getState();
	}

	@Test
	void findingTheHiddenVillagerCompletesTheQuest() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.FIND_NPC,
			destination);
		final Villager hidden = hiddenVillagerAt(destination);

		click(player, hidden);

		assertFalse(isActive(player, quest));
		assertFalse(hidden.isValid(), "found, the villager goes home");
	}

	@Test
	void anotherPlayerFindingTheVillagerCompletesNothing() {
		final Player seeker = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(seeker, QuestObjective.Type.FIND_NPC,
			destination);
		final Villager hidden = hiddenVillagerAt(destination);

		click(server.addPlayer(), hidden);

		assertTrue(isActive(seeker, quest));
		assertTrue(hidden.isValid());
	}

	@Test
	void aSecondSeekerFromTheSameGiverStillFindsTheirOwn() {
		final Player first = server.addPlayer();
		final Player second = server.addPlayer();
		final Location firstPlace = new Location(world, 900, 64, 900);
		final Quest firstQuest = takeOn(first, QuestObjective.Type.FIND_NPC,
			firstPlace);
		final Quest secondQuest = takeOn(second, QuestObjective.Type.FIND_NPC,
			new Location(world, -900, 64, 900));
		final UUID giver = UUID.randomUUID();
		firstQuest.setVillagerUuid(giver);
		secondQuest.setVillagerUuid(giver);

		click(first, hiddenVillagerAt(firstPlace));

		assertFalse(isActive(first, firstQuest));
		assertTrue(isActive(second, secondQuest));
	}

	@Test
	void openingTheTreasureChestCompletesTheQuestAndKeepsTheLoot() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.TREASURE,
			destination);

		player.openInventory(chestAt(destination).getInventory());

		assertFalse(isActive(player, quest));
		assertFalse(chestAt(destination).getInventory().isEmpty());
	}

	@Test
	void anotherPlayerOpeningTheChestCompletesNothing() {
		final Player hunter = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(hunter, QuestObjective.Type.TREASURE,
			destination);

		server.addPlayer().openInventory(chestAt(destination).getInventory());

		assertTrue(isActive(hunter, quest));
	}
}
