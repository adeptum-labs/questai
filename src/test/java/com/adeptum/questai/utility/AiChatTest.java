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
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;

class AiChatTest {

	private static Logger quiet() {
		final Logger logger = Logger.getAnonymousLogger();
		logger.setUseParentHandlers(false);
		return logger;
	}

	@AfterEach
	void tearDown() {
		if (MockBukkit.isMocked()) {
			MockBukkit.unmock();
		}
	}

	@Test
	void askReturnsTrimmedResponse() {
		assertEquals("Edric Stone",
			AiChat.ask(quiet(), prompt -> "  Edric Stone  ", "a name", "prompt")
				.orElseThrow());
	}

	@Test
	void askAnswersNothingOnBlankResponse() {
		assertTrue(AiChat.ask(quiet(), prompt -> "   ", "a name", "prompt")
			.isEmpty());
	}

	@Test
	void askAnswersNothingWhenTheCallFails() {
		assertTrue(AiChat.ask(quiet(), prompt -> {
			throw new IllegalStateException("timed out");
		}, "a name", "prompt").isEmpty());
	}

	@Test
	void askAnswersNothingWhenTheCallFailsWithAnError() {
		assertTrue(AiChat.ask(quiet(), prompt -> {
			throw new NoClassDefFoundError("dev/langchain4j/Missing");
		}, "a name", "prompt").isEmpty());
	}

	@Test
	void askAsyncHandsTheReplyBackOnTheServerThread() {
		final TickedServerMock server = MockBukkit.mock(new TickedServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		final List<String> replies = new ArrayList<>();
		final List<Boolean> onServerThread = new ArrayList<>();

		AiChat.askAsync(plugin, prompt -> "Edric Stone", "a name", "prompt",
			"fallback",
			reply -> {
				replies.add(reply);
				onServerThread.add(server.isPrimaryThread());
			});
		server.getScheduler().performOneTick();
		assertTrue(replies.isEmpty(), "not before the server thread runs it");
		server.getScheduler().performOneTick();

		assertEquals(List.of("Edric Stone"), replies);
		assertEquals(List.of(true), onServerThread);
	}

	@Test
	void askAsyncHandsTheFallbackBackWhenTheCallFails() {
		final TickedServerMock server = MockBukkit.mock(new TickedServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		plugin.getLogger().setUseParentHandlers(false);
		final List<String> replies = new ArrayList<>();

		AiChat.askAsync(plugin, prompt -> {
			throw new OutOfMemoryError("model client");
		}, "a name", "prompt", "fallback", replies::add);
		server.getScheduler().performTicks(2);

		assertEquals(List.of("fallback"), replies);
	}

	@Test
	void askAsyncTellsWhenThereIsNoAnswer() {
		final TickedServerMock server = MockBukkit.mock(new TickedServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		final List<String> answers = new ArrayList<>();
		final List<String> unanswered = new ArrayList<>();

		AiChat.askAsync(plugin, prompt -> " ", "a name", "prompt", answers::add,
			() -> unanswered.add("none"));
		server.getScheduler().performTicks(2);

		assertTrue(answers.isEmpty());
		assertEquals(List.of("none"), unanswered);
	}

	@Test
	void askAsyncHandsNothingBackOnceThePluginIsDisabled() {
		final TickedServerMock server = MockBukkit.mock(new TickedServerMock());
		final PluginMock plugin = MockBukkit.createMockPlugin();
		final List<String> replies = new ArrayList<>();

		AiChat.askAsync(plugin, prompt -> "Edric Stone", "a name", "prompt",
			"fallback", replies::add);
		server.getPluginManager().disablePlugin(plugin);
		assertDoesNotThrow(() -> server.getScheduler().performTicks(2));

		assertTrue(replies.isEmpty());
	}
}
