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

import java.util.function.BooleanSupplier;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.scheduler.BukkitSchedulerMock;

/**
 * A mock server whose background tasks run on the test's thread at the
 * tick they come due, like any other task. A model call handed off by
 * {@link AiChat#askAsync} then runs on the next tick and its reply lands on
 * the tick after, so a test steps through it without waiting on a pool.
 * Start it with {@code MockBukkit.mock(new TickedServerMock())}.
 */
public class TickedServerMock extends ServerMock {

	private final BukkitSchedulerMock scheduler = new TickedScheduler();

	@Override
	public final BukkitSchedulerMock getScheduler() {
		return scheduler;
	}

	/** Ticks until the condition holds, at most a hundred ticks. */
	public boolean tickUntil(final BooleanSupplier condition) {
		for (int tick = 0; tick < 100 && !condition.getAsBoolean(); tick++) {
			scheduler.performOneTick();
		}
		return condition.getAsBoolean();
	}

	private static final class TickedScheduler extends BukkitSchedulerMock {

		@Override
		public BukkitTask runTaskAsynchronously(final Plugin plugin,
			final Runnable task) {

			return runTask(plugin, task);
		}

		@Override
		public BukkitTask runTaskTimerAsynchronously(final Plugin plugin,
			final Runnable task, final long delay, final long period) {

			return runTaskTimer(plugin, task, delay, period);
		}

		@Override
		public BukkitTask runTaskLaterAsynchronously(final Plugin plugin,
			final Runnable task, final long delay) {

			return runTaskLater(plugin, task, delay);
		}
	}
}
