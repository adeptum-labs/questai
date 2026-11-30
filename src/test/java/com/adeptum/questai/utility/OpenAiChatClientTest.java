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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OpenAiChatClientTest {

	private final ChatModel model = mock(ChatModel.class);
	private final OpenAiChatClient client = new OpenAiChatClient(model);

	private void reply(final AiMessage message) {
		when(model.chat(any(ChatRequest.class)))
			.thenReturn(ChatResponse.builder().aiMessage(message).build());
	}

	@Test
	void sendsThePromptAsTheOnlyUserMessageAndReturnsTheReplyText() {
		reply(AiMessage.from("Well met"));

		assertEquals("Well met", client.ask("Greet the player"));

		final ArgumentCaptor<ChatRequest> request =
			ArgumentCaptor.forClass(ChatRequest.class);
		verify(model).chat(request.capture());
		assertEquals(List.of(UserMessage.from("Greet the player")),
			request.getValue().messages());
	}

	@Test
	void modelIsBuiltWithTheNameAndReasoningEffort() {
		final OpenAiChatRequestParameters parameters =
			(OpenAiChatRequestParameters) OpenAiChatClient.buildModel("key",
				"gpt-test", "none", Duration.ofSeconds(1), 0)
				.defaultRequestParameters();

		assertEquals("gpt-test", parameters.modelName());
		assertEquals("none", parameters.reasoningEffort());
	}

	@Test
	void replyWithoutTextComesBackEmpty() {
		reply(AiMessage.from(ToolExecutionRequest.builder().name("look").build()));

		assertEquals("", client.ask("Greet the player"));
	}
}
