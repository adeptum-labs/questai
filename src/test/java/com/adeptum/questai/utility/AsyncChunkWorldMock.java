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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.mockbukkit.mockbukkit.block.BlockMock;
import org.mockbukkit.mockbukkit.world.Coordinate;
import org.mockbukkit.mockbukkit.world.WorldMock;

/**
 * A flat mock world, grass or other ground up to y 63, whose blocks tell whether they can
 * be walked through, and that loads chunks asynchronously as Paper does:
 * at once, or, once a test holds them back, only when it lets them
 * finish, so it can step in while a load is under way.
 */
public class AsyncChunkWorldMock extends WorldMock {

	/** The top of the ground: whatever stands on it stands at y 64. */
	public static final int GROUND_Y = 63;

	private final Map<Coordinate, BlockMock> blocks = new HashMap<>();
	private final List<Runnable> held = new ArrayList<>();
	private boolean holding;

	public AsyncChunkWorldMock(final String name) {
		this(name, Material.GRASS_BLOCK);
	}

	/** A world of other ground, up to the same height: water for a sea. */
	public AsyncChunkWorldMock(final String name, final Material ground) {
		super(ground, GROUND_Y);
		setName(name);
	}

	/** Holds every chunk load from now on until {@link #finishChunkLoads}. */
	public void holdChunkLoads() {
		holding = true;
	}

	/** Finishes the loads held back so far, and every later one at once. */
	public void finishChunkLoads() {
		holding = false;
		final List<Runnable> loads = List.copyOf(held);
		held.clear();
		loads.forEach(Runnable::run);
	}

	/** Blocks that tell whether they can be walked through: when not solid. */
	@Override
	public BlockMock getBlockAt(final Coordinate coordinate) {
		return blocks.computeIfAbsent(coordinate, at -> {
			final BlockMock made = super.createBlock(at);
			return new BlockMock(made.getType(), made.getLocation()) {
				@Override
				public boolean isPassable() {
					return !getType().isSolid();
				}
			};
		});
	}

	@Override
	public CompletableFuture<Chunk> getChunkAtAsync(final int x, final int z,
		final boolean generate, final boolean urgent) {

		final CompletableFuture<Chunk> future = new CompletableFuture<>();
		final Runnable load = () -> future.complete(getChunkAt(x, z));
		if (holding) {
			held.add(load);
		} else {
			load.run();
		}
		return future;
	}
}
