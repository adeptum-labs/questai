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

import com.adeptum.questai.event.VillageCheckListener;
import com.adeptum.questai.model.VillageInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.entity.Villager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** A village is topped up to a villager for every two doors, within bounds. */
class AutoVillagerPluginTest {

	private WorldMock world;
	private PlayerMock player;
	private VillageCheckListener listener;
	private AutoVillagerPlugin villages;
	private final Logger logger = Logger.getAnonymousLogger();

	@BeforeEach
	void setUp() {
		final ServerMock server = MockBukkit.mock();
		world = server.addSimpleWorld("village");
		player = server.addPlayer();
		listener = mock(VillageCheckListener.class);
		villages = new AutoVillagerPlugin(MockBukkit.createMockPlugin(),
			List.of(listener));
		logger.setUseParentHandlers(false);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private int spawnedFor(final int doors, final int villagers) {
		villages.repopulate(player, new Location(world, 0, 64, 0), world,
			new VillageInfo(true, doors, 5, villagers), logger);
		return world.getEntitiesByClass(Villager.class).size();
	}

	@Test
	void aSmallVillageGetsAFewVillagers() {
		assertEquals(3, spawnedFor(4, 0));
	}

	@Test
	void aVillageGetsAVillagerForEveryTwoDoors() {
		assertEquals(4, spawnedFor(14, 3));
	}

	@Test
	void aBigVillageIsToppedUpOnlyToItsCap() {
		assertEquals(6, spawnedFor(40, 2));
	}

	@Test
	void aVillageAlreadyOverItsCapGetsNoneAndNoWordOfIt() {
		final List<String> logged = new ArrayList<>();
		logger.addHandler(new Handler() {
			@Override
			public void publish(final LogRecord entry) {
				logged.add(entry.getMessage());
			}

			@Override
			public void flush() {
				// Nothing buffered
			}

			@Override
			public void close() {
				// Nothing held
			}
		});

		assertEquals(0, spawnedFor(40, 10));
		assertTrue(logged.isEmpty());
	}

	@Test
	void aPlayerGoneBeforeTheSurveyCameBackStartsNothing() {
		player.disconnect();

		assertEquals(0, spawnedFor(4, 0));
		verifyNoInteractions(listener);
	}

	@Test
	void theVillageIsReportedToItsListeners() {
		spawnedFor(4, 0);

		verify(listener).onVillageCheck(eq(player), any(), any());
	}
}
