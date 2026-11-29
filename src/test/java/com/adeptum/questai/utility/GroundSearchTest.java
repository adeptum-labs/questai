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

package com.adeptum.questai.utility;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;

/** Whatever happens to a search, its caller hears how it ended, once. */
class GroundSearchTest {

	private ServerMock server;
	private PluginMock plugin;
	private AsyncChunkWorldMock world;
	/** Whether a chunk load comes back without its chunk, as one cancelled. */
	private boolean cancellingLoads;
	private final List<String> ends = new ArrayList<>();
	private final List<Location> looked = new ArrayList<>();

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		plugin.getLogger().setUseParentHandlers(false);
		world = new AsyncChunkWorldMock("ground") {
			@Override
			public CompletableFuture<Chunk> getChunkAtAsync(final int x,
				final int z, final boolean generate, final boolean urgent) {

				return cancellingLoads ? CompletableFuture.completedFuture(null)
					: super.getChunkAtAsync(x, z, generate, urgent);
			}
		};
		server.addWorld(world);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private void find(final UnaryOperator<Location> spotAt) {
		GroundSearch.find(plugin, () -> new Location(world, 40, 64, 40), 2,
			place -> {
				looked.add(place);
				return spotAt.apply(place);
			}, spot -> ends.add("found"), () -> ends.add("none"));
	}

	@Test
	void aSpotIsHandedOver() {
		find(place -> place);

		assertEquals(List.of("found"), ends);
	}

	@Test
	void aLoadCancelledIsNoPlaceToLook() {
		cancellingLoads = true;

		find(place -> place);

		assertTrue(looked.isEmpty());
		assertEquals(List.of("none"), ends);
	}

	@Test
	void anErrorLookingEndsTheSearchWithNone() {
		find(place -> {
			throw new AssertionError("broken");
		});

		assertEquals(List.of("none"), ends);
	}

	@Test
	void aFailureTakingTheSpotIsNotTakenForNone() {
		GroundSearch.find(plugin, () -> new Location(world, 40, 64, 40), 2,
			place -> place, spot -> {
				ends.add("found");
				throw new IllegalStateException("broken");
			}, () -> ends.add("none"));

		assertEquals(List.of("found"), ends);
	}

	@Test
	void anErrorPickingTheNextPlaceEndsTheSearchWithNone() {
		final List<Location> places =
			new ArrayList<>(List.of(new Location(world, 40, 64, 40)));
		GroundSearch.find(plugin, () -> places.remove(0), 2, place -> null,
			spot -> ends.add("found"), () -> ends.add("none"));

		assertEquals(List.of("none"), ends);
	}

	@Test
	void anErrorPickingAPlaceEndsTheSearchWithNone() {
		GroundSearch.find(plugin, () -> {
			throw new AssertionError("broken");
		}, 2, place -> place, spot -> ends.add("found"), () -> ends.add("none"));

		assertEquals(List.of("none"), ends);
	}

	@Test
	void aNoneThatFailsIsRunOnceAndLogged() {
		final List<LogRecord> logged = new ArrayList<>();
		plugin.getLogger().addHandler(new Handler() {
			@Override
			public void publish(final LogRecord record) {
				logged.add(record);
			}

			@Override
			public void flush() {
			}

			@Override
			public void close() {
			}
		});
		GroundSearch.find(plugin, () -> new Location(world, 40, 64, 40), 2,
			place -> null, spot -> ends.add("found"), () -> {
				ends.add("none");
				throw new IllegalStateException("broken");
			});

		assertEquals(List.of("none"), ends);
		assertEquals(1, logged.size());
		assertInstanceOf(IllegalStateException.class, logged.get(0).getThrown());
	}

	@Test
	void aSearchStopsOnceThePluginIsDisabled() {
		world.holdChunkLoads();
		find(place -> place);
		server.getPluginManager().disablePlugin(plugin);

		world.finishChunkLoads();

		assertTrue(looked.isEmpty());
		assertTrue(ends.isEmpty());
	}
}
