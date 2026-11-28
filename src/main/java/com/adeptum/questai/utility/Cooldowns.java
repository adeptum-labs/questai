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

import java.util.HashMap;
import java.util.Map;

/**
 * When each key may next act. An entry whose cooldown has run out is let
 * go once enough have gathered, so the map holds about as many keys as are
 * cooling down at once, however many have ever been seen. Not thread-safe.
 *
 * @param <K> what a cooldown is kept per, such as a player
 */
public final class Cooldowns<K> {

	private static final int PRUNE_THRESHOLD = 256;

	private final Map<K, Long> readyAt = new HashMap<>();

	public boolean isReady(final K key, final long now) {
		return remaining(key, now) == 0;
	}

	/** How long until the key is ready again; zero once it is. */
	public long remaining(final K key, final long now) {
		final Long at = readyAt.get(key);
		return at == null ? 0 : Math.max(0, at - now);
	}

	/**
	 * Starts the key's cooldown, whether or not one was running.
	 *
	 * @param duration how long it lasts, in the same unit as {@code now}
	 */
	public void start(final K key, final long now, final long duration) {
		if (readyAt.size() >= PRUNE_THRESHOLD) {
			readyAt.values().removeIf(at -> at <= now);
		}
		readyAt.put(key, now + duration);
	}

	/**
	 * Starts the key's cooldown if it is ready.
	 *
	 * @param duration how long it lasts, in the same unit as {@code now}
	 * @return true when it was ready, and is now cooling down
	 */
	public boolean tryAcquire(final K key, final long now, final long duration) {
		if (!isReady(key, now)) {
			return false;
		}
		start(key, now, duration);
		return true;
	}

	/** How many keys are held, cooling down or not yet let go. */
	/* default */ int size() {
		return readyAt.size();
	}
}
