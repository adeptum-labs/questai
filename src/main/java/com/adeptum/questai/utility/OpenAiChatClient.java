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

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.openai.OpenAiChatModel;
import java.time.Duration;
import java.util.Objects;

/**
 * {@link ChatClient} backed by the OpenAI chat completions API, or by another
 * server that speaks it.
 */
public final class OpenAiChatClient implements ChatClient {

	private final ChatModel model;

	/**
	 * A null key sends no authorization, and a null base URL means OpenAI's
	 * own endpoint.
	 */
	public OpenAiChatClient(final String apiKey, final String baseUrl,
		final String modelName, final String reasoningEffort,
		final Duration timeout, final int maxRetries) {

		this(buildModel(apiKey, baseUrl, modelName, reasoningEffort, timeout,
			maxRetries));
	}

	OpenAiChatClient(final ChatModel model) {
		this.model = model;
	}

	static OpenAiChatModel buildModel(final String apiKey, final String baseUrl,
		final String modelName, final String reasoningEffort,
		final Duration timeout, final int maxRetries) {

		return OpenAiChatModel.builder()
			.apiKey(apiKey)
			.baseUrl(baseUrl)
			.modelName(modelName)
			.reasoningEffort(reasoningEffort)
			.timeout(timeout)
			.maxRetries(maxRetries)
			.build();
	}

	@Override
	public String ask(final String prompt) {
		final ChatRequest request = ChatRequest.builder()
			.messages(UserMessage.from(prompt))
			.build();
		return Objects.requireNonNullElse(
			model.chat(request).aiMessage().text(), "");
	}
}
