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

import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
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
			(OpenAiChatRequestParameters) OpenAiChatClient.buildModel("key", null,
				"gpt-test", "none", Duration.ofSeconds(1), 0)
				.defaultRequestParameters();

		assertEquals("gpt-test", parameters.modelName());
		assertEquals("none", parameters.reasoningEffort());
	}

	@Test
	void callsTheConfiguredEndpointWithoutAuthorizationWhenThereIsNoKey()
		throws IOException {

		assertEquals(Optional.empty(), authorizationSentWith(null));
	}

	@Test
	void sendsTheKeyToTheConfiguredEndpoint() throws IOException {
		assertEquals(Optional.of("Bearer key"), authorizationSentWith("key"));
	}

	/** Makes one call to a local stand-in for a compatible endpoint. */
	private static Optional<String> authorizationSentWith(final String apiKey)
		throws IOException {

		final AtomicReference<String> authorization = new AtomicReference<>();
		final HttpServer server = HttpServer.create(
			new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/v1/chat/completions", exchange -> {
			authorization.set(
				exchange.getRequestHeaders().getFirst("Authorization"));
			final byte[] body = """
				{"choices": [{"message":
					{"role": "assistant", "content": "Well met"}}]}
				""".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			final String baseUrl =
				"http://localhost:" + server.getAddress().getPort() + "/v1";
			assertEquals("Well met", new OpenAiChatClient(apiKey, baseUrl,
				"gpt-test", "none", Duration.ofSeconds(5), 0).ask("Greet"));
		} finally {
			server.stop(0);
		}
		return Optional.ofNullable(authorization.get());
	}

	@Test
	void replyWithoutTextComesBackEmpty() {
		reply(AiMessage.from(ToolExecutionRequest.builder().name("look").build()));

		assertEquals("", client.ask("Greet the player"));
	}
}
