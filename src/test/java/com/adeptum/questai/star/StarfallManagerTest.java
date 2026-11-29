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

package com.adeptum.questai.star;

import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.utility.AsyncChunkWorldMock;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.ItemEntityMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A star lands where no player may be, and its crater and guards reach
 * into the chunks round the one it hits: all of them are loaded off the
 * server thread first and held until the star is down.
 */
class StarfallManagerTest {

	private ServerMock server;
	private TicketedWorld world;
	private StarfallManager stars;
	private PlayerMock anchor;

	/**
	 * A world that keeps the chunk tickets handed to it, and drops items
	 * that may be told to last, which MockBukkit's own do not implement,
	 * or fails each drop once it has made the item, and that may have one
	 * chunk's load cancelled.
	 */
	private static final class TicketedWorld extends AsyncChunkWorldMock {
		private final Set<String> tickets = new HashSet<>();
		private boolean failDrops;
		private String cancelledLoad;

		TicketedWorld() {
			super("stars");
		}

		@Override
		public CompletableFuture<Chunk> getChunkAtAsync(final int x, final int z,
			final boolean generate, final boolean urgent) {

			return (x + "," + z).equals(cancelledLoad)
				? CompletableFuture.completedFuture(null)
				: super.getChunkAtAsync(x, z, generate, urgent);
		}

		@Override
		public Item dropItem(final Location location, final ItemStack stack) {
			final ItemEntityMock item = new ItemEntityMock(MockBukkit.getMock(),
				UUID.randomUUID(), stack) {
				@Override
				public void setUnlimitedLifetime(final boolean unlimited) {
					/* Every item here lasts */
				}

				@Override
				public void setWillAge(final boolean willAge) {
					/* Every item here lasts */
				}
			};
			item.setLocation(location);
			MockBukkit.getMock().registerEntity(item);
			if (failDrops) {
				throw new IllegalStateException("The drop went wrong");
			}
			return item;
		}

		@Override
		public boolean addPluginChunkTicket(final int x, final int z,
			final Plugin plugin) {

			return tickets.add(x + "," + z);
		}

		@Override
		public boolean removePluginChunkTicket(final int x, final int z,
			final Plugin plugin) {

			return tickets.remove(x + "," + z);
		}
	}

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		final PluginMock plugin = MockBukkit.createMockPlugin();
		world = new TicketedWorld();
		server.addWorld(world);
		anchor = server.addPlayer();
		anchor.teleport(new Location(world, 0, 64, 0));
		stars = new StarfallManager(plugin, mock(MobForge.class));
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Location impact() {
		return new Location(world, 300.5, AsyncChunkWorldMock.GROUND_Y, 300.5);
	}

	private boolean landed() {
		return !world.getEntitiesByClass(Item.class).isEmpty();
	}

	private void tickUntilLanded() {
		for (int tick = 0; tick < 2_000 && !landed(); tick++) {
			server.getScheduler().performOneTick();
		}
		assertTrue(landed());
	}

	@Test
	void aStarFallsOnlyOnceTheChunksRoundItsImpactHaveLoaded() {
		world.holdChunkLoads();
		stars.land(anchor, impact());
		server.getScheduler().performTicks(2_000);
		assertFalse(landed());

		world.finishChunkLoads();

		assertEquals(Set.of("17,17", "17,18", "17,19", "18,17", "18,18",
			"18,19", "19,17", "19,18", "19,19"), world.tickets);
		tickUntilLanded();
	}

	/** Else a poll meanwhile would start a second fall over the first. */
	@Test
	void aFallStaysUnderWayUntilItsGroundHasLoaded() {
		world.holdChunkLoads();
		stars.land(anchor, impact());
		assertTrue(stars.fallUnderWay());

		world.finishChunkLoads();

		assertFalse(stars.fallUnderWay());
	}

	@Test
	void aFallWhoseGroundWouldNotLoadIsNoLongerUnderWay() {
		world.cancelledLoad = "19,19";

		stars.land(anchor, impact());
		server.getScheduler().performTicks(10);

		assertFalse(stars.fallUnderWay());
		assertFalse(landed());
	}

	@Test
	void onlyTheImpactsOwnChunkIsHeldOnceTheStarIsDown() {
		stars.land(anchor, impact());

		tickUntilLanded();

		assertEquals(Set.of("18,18"), world.tickets);
	}

	@Test
	void nothingIsHeldOnceTheSmokeHasCleared() {
		stars.land(anchor, impact());
		tickUntilLanded();

		server.getScheduler().performTicks(Starfall.SMOKE_TICKS + 40L);

		assertTrue(world.tickets.isEmpty());
	}

	@Test
	void noStarFallsAndNothingIsHeldWhenAChunkRoundItsImpactIsNotLoaded() {
		world.cancelledLoad = "19,19";
		stars.land(anchor, impact());

		server.getScheduler().performTicks(2_000);

		assertFalse(landed());
		assertTrue(world.tickets.isEmpty());
	}

	@Test
	void nothingIsHeldOnceAStarFailsToComeDown() {
		world.failDrops = true;
		stars.land(anchor, impact());

		assertThrows(IllegalStateException.class, this::tickUntilLanded);

		assertTrue(world.tickets.isEmpty());
	}

	@Test
	void nothingIsHeldOnceStopped() {
		stars.land(anchor, impact());

		stars.onDisable();

		assertTrue(world.tickets.isEmpty());
	}
}
