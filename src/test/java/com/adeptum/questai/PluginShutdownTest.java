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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class PluginShutdownTest {

	@Test
	void everySubPluginStopsAndEveryStoreIsFlushedThoughOneOfEachThrows() {
		final SubPlugin stuck = mock(SubPlugin.class);
		doThrow(new IllegalStateException("stuck")).when(stuck).onDisable();
		final SubPlugin next = mock(SubPlugin.class);
		final List<String> flushed = new ArrayList<>();
		final List<Runnable> flushes = List.of(
			() -> {
				throw new IllegalStateException("disk gone");
			},
			() -> flushed.add("second"));
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);

		assertDoesNotThrow(
			() -> Plugin.shutDown(List.of(stuck, next), flushes, quiet));

		verify(next).onDisable();
		assertEquals(List.of("second"), flushed);
	}

	/**
	 * One that failed midway is stopped too, to undo what it got done; the
	 * rest never began, so hold nothing to undo.
	 */
	@Test
	void aSubPluginThatFailsToStartIsOnRecordAndLeavesTheRestUnstarted() {
		final SubPlugin first = mock(SubPlugin.class);
		final SubPlugin failing = mock(SubPlugin.class);
		doThrow(new IllegalStateException("broken")).when(failing).onEnable();
		final SubPlugin last = mock(SubPlugin.class);
		final List<SubPlugin> started = new ArrayList<>();

		assertThrows(IllegalStateException.class, () -> Plugin.startUp(
			List.of(first, failing, last), started, plugin -> { }));

		assertEquals(List.of(first, failing), started);
		verify(last, never()).onEnable();
	}
}
