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

package com.adeptum.questai.service;

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.utility.ChatClient;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import static com.adeptum.questai.model.world.quest.QuestObjective.Type.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestGenerationServiceTest {

	@Mock
	private JavaPlugin plugin;

	@Mock
	private ChatClient chatClient;

	@Mock
	private World world;

	private QuestGenerationService service;
	private AutoCloseable mocks;

	@BeforeEach
	void setUp() {
		mocks = MockitoAnnotations.openMocks(this);
		final WorldBorder border = mock(WorldBorder.class);
		when(border.isInside(any())).thenReturn(true);
		when(world.getWorldBorder()).thenReturn(border);
		service = new QuestGenerationService(plugin, chatClient,
			mock(com.adeptum.questai.villager.VillagerProfileStore.class));
	}

	@Test
	void generateRandomObjectiveReturnsValidObjective() {
		for (int i = 0; i < 100; i++) {
			final QuestObjective obj = service.generateRandomObjective();

			assertNotNull(obj.getType());
			assertNotNull(obj.getTarget());
			assertTrue(obj.getAmount() >= 1);

			if (obj.getType() == KILL) {
				assertTrue(obj.getAmount() >= 3 && obj.getAmount() <= 50);
			} else if (obj.getType() == COLLECT) {
				assertTrue(obj.getAmount() >= 3 && obj.getAmount() <= 50);
			} else {
				assertEquals("NONE", obj.getTarget());
				assertEquals(1, obj.getAmount());
			}
		}
	}

	@Test
	void buildQuestSetsRewardAndObjective() {
		final QuestObjective obj = new QuestObjective();
		obj.setType(KILL);
		obj.setTarget("ZOMBIE");
		obj.setAmount(10);

		final UUID npcUuid = UUID.randomUUID();
		final Quest quest = service.buildQuest(obj, npcUuid, world);

		assertSame(obj, quest.getObjective());
		assertEquals(npcUuid, quest.getVillagerUuid());
		assertNotNull(quest.getRewardTarget());
		assertTrue(quest.getRewardAmount() >= 50 && quest.getRewardAmount() <= 200);
		assertNull(quest.getDestination()); // KILL quests have no destination
	}

	@Test
	void generateQuestNeverRollsDeliveryWithoutCandidates() {
		final com.adeptum.questai.villager.VillagerProfileStore store =
			mock(com.adeptum.questai.villager.VillagerProfileStore.class);
		when(store.deliveryCandidates(any(), any()))
			.thenReturn(java.util.List.of());
		final QuestGenerationService withStore =
			new QuestGenerationService(plugin, chatClient, store);

		final UUID worldId = UUID.randomUUID();
		when(world.getUID()).thenReturn(worldId);
		final Location spawn = mock(Location.class);
		when(world.getSpawnLocation()).thenReturn(spawn);
		when(world.getChunkAt(anyInt(), anyInt()))
			.thenReturn(mock(org.bukkit.Chunk.class));
		when(world.getHighestBlockYAt(anyInt(), anyInt())).thenReturn(64);
		final Location origin = mock(Location.class);

		for (int i = 0; i < 100; i++) {
			final Quest quest =
				withStore.generateQuest(UUID.randomUUID(), world, origin);
			assertNotEquals(DELIVERY, quest.getObjective().getType());
			assertNull(quest.getRecipientUuid());
		}
	}

	@Test
	void generateQuestBuildsDeliveryFromPickedRecipient() {
		final UUID worldId = UUID.randomUUID();
		final UUID recipientId = UUID.randomUUID();
		final var candidate = new DeliveryRecipientPicker.Candidate(
			recipientId, "Mira Bloom", "LIBRARIAN",
			new com.adeptum.questai.villager.StoredLocation(
				worldId, 1000.5, 70, -2000.5));

		final com.adeptum.questai.villager.VillagerProfileStore store =
			mock(com.adeptum.questai.villager.VillagerProfileStore.class);
		when(store.deliveryCandidates(any(), any()))
			.thenReturn(java.util.List.of(candidate));
		final QuestGenerationService withStore =
			new QuestGenerationService(plugin, chatClient, store);

		when(world.getUID()).thenReturn(worldId);
		final Location origin = mock(Location.class);
		when(origin.getX()).thenReturn(0.0);
		when(origin.getZ()).thenReturn(0.0);

		// Fallback rolls before the delivery branch hit the random
		// destination path, which needs a spawn location
		when(world.getSpawnLocation()).thenReturn(mock(Location.class));
		when(world.getChunkAt(anyInt(), anyInt()))
			.thenReturn(mock(org.bukkit.Chunk.class));
		when(world.getHighestBlockYAt(anyInt(), anyInt())).thenReturn(64);

		try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
			bukkit.when(() -> org.bukkit.Bukkit.getWorld(worldId))
				.thenReturn(world);

			// Roll until the delivery branch is taken (1 in 5 per call)
			Quest delivery = null;
			for (int i = 0; i < 500 && delivery == null; i++) {
				final Quest quest = withStore.generateQuest(
					UUID.randomUUID(), world, origin);
				if (quest.getObjective().getType() == DELIVERY) {
					delivery = quest;
				}
			}

			assertNotNull(delivery);
			assertEquals("Mira Bloom", delivery.getObjective().getTarget());
			assertEquals(1, delivery.getObjective().getAmount());
			assertEquals(recipientId, delivery.getRecipientUuid());
			assertEquals(1000.5, delivery.getDestination().getX());
			assertEquals(-2000.5, delivery.getDestination().getZ());
			verify(store, atLeastOnce()).tieTargets(any());
		}
	}

	@Test
	void aTreasureQuestIsGivenADestinationWithoutLoadingIt() {
		final QuestObjective obj = new QuestObjective();
		obj.setType(TREASURE);
		obj.setTarget("NONE");
		obj.setAmount(1);

		final Location spawn = mock(Location.class);
		when(world.getSpawnLocation()).thenReturn(spawn);
		when(spawn.getX()).thenReturn(0.0);
		when(spawn.getZ()).thenReturn(0.0);


		final Quest quest = service.buildQuest(obj, UUID.randomUUID(), world);

		assertNotNull(quest.getDestination());
		assertSame(world, quest.getDestination().getWorld());
		verify(world, never()).getChunkAt(anyInt(), anyInt());
		verify(world, never()).getHighestBlockYAt(anyInt(), anyInt());
	}
}
