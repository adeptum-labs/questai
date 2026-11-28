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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CooldownsTest {

	private static final long COOLDOWN = 30_000L;

	@Test
	void aKeyIsReadyUntilStartedThenAgainOnceItsCooldownRunsOut() {
		final Cooldowns<String> cooldowns = new Cooldowns<>();

		assertTrue(cooldowns.isReady("bell", 1000L));
		cooldowns.start("bell", 1000L, COOLDOWN);

		assertFalse(cooldowns.isReady("bell", 1000L + COOLDOWN - 1));
		assertEquals(1, cooldowns.remaining("bell", 1000L + COOLDOWN - 1));
		assertTrue(cooldowns.isReady("bell", 1000L + COOLDOWN));
		assertEquals(0, cooldowns.remaining("bell", 1000L + COOLDOWN));
	}

	@Test
	void tryAcquireTakesAReadyKeyOnlyOnce() {
		final Cooldowns<String> cooldowns = new Cooldowns<>();

		assertTrue(cooldowns.tryAcquire("bell", 1000L, COOLDOWN));
		assertFalse(cooldowns.tryAcquire("bell", 2000L, COOLDOWN));
		assertTrue(cooldowns.tryAcquire("compass", 2000L, COOLDOWN),
			"each key cools on its own");
		assertTrue(cooldowns.tryAcquire("bell", 1000L + COOLDOWN, COOLDOWN));
	}

	@Test
	void keysWhoseCooldownRanOutAreLetGo() {
		final Cooldowns<Integer> cooldowns = new Cooldowns<>();
		for (int key = 0; key < 1000; key++) {
			cooldowns.start(key, key * COOLDOWN, COOLDOWN);
		}

		assertTrue(cooldowns.size() <= 256);
		assertFalse(cooldowns.isReady(999, 999 * COOLDOWN));
	}
}
