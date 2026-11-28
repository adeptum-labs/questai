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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Server;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;

/**
 * A scheduler a test drives by hand: a delayed task runs once the test has
 * ticked past it, and a background task only when the test says so, both
 * on the test's own thread. What a real pool would leave to chance, such as
 * whether a handed-off write has landed yet, is then the test's to decide.
 */
public final class ManualScheduler {

	private final List<Delayed> delayed = new ArrayList<>();
	private boolean refuseNext;
	private final List<Runnable> background = new ArrayList<>();
	private final Server server = mock(Server.class);
	private long now;

	public ManualScheduler() {
		final BukkitScheduler scheduler = mock(BukkitScheduler.class);
		when(server.getScheduler()).thenReturn(scheduler);
		when(scheduler.runTaskLater(any(Plugin.class), any(Runnable.class),
			anyLong())).thenAnswer(call -> {
				later(call.getArgument(1), call.getArgument(2));
				return null;
			});
		when(scheduler.runTaskAsynchronously(any(Plugin.class),
			any(Runnable.class))).thenAnswer(call -> {
				inBackground(call.getArgument(1));
				return null;
			});
	}

	/** The server whose scheduler this is. */
	public Server server() {
		return server;
	}

	private synchronized void later(final Runnable task, final long delay) {
		if (refuseNext) {
			refuseNext = false;
			throw new IllegalPluginAccessException("disabled");
		}
		delayed.add(new Delayed(task, now + delay));
	}

	/** Refuses the next delayed task, as for a plugin being disabled. */
	public synchronized void refuseNextDelayed() {
		refuseNext = true;
	}

	private synchronized void inBackground(final Runnable task) {
		background.add(task);
	}

	/** Moves time on and runs every delayed task that has come due. */
	public void tick(final long ticks) {
		final List<Runnable> due = new ArrayList<>();
		synchronized (this) {
			now += ticks;
			delayed.removeIf(task -> task.at() <= now && due.add(task.task()));
		}
		due.forEach(Runnable::run);
	}

	/** Runs every background task handed over so far. */
	public void runBackground() {
		final List<Runnable> tasks;
		synchronized (this) {
			tasks = List.copyOf(background);
			background.clear();
		}
		tasks.forEach(Runnable::run);
	}

	/** How many tasks of either kind are waiting. */
	public synchronized int pending() {
		return delayed.size() + background.size();
	}

	private record Delayed(Runnable task, long at) {
	}
}
