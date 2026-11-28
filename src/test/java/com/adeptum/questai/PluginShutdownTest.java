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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class PluginShutdownTest {

	@Test
	void everyStoreIsFlushedThoughASubPluginOrAnotherFlushThrows() {
		final SubPlugin stuck = mock(SubPlugin.class);
		doThrow(new IllegalStateException("stuck")).when(stuck).onDisable();
		final List<String> flushed = new ArrayList<>();
		final List<Runnable> flushes = List.of(
			() -> {
				throw new IllegalStateException("disk gone");
			},
			() -> flushed.add("second"));
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);

		final IllegalStateException thrown = assertThrows(
			IllegalStateException.class,
			() -> Plugin.shutDown(List.of(stuck), flushes, quiet));

		assertEquals("stuck", thrown.getMessage());
		assertEquals(List.of("second"), flushed);
	}
}
