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

/**
 * Utility for single-prompt chat model calls.
 */
public final class AiChat {

	private AiChat() {
	}

	/**
	 * Sends a single user prompt to the chat client and returns the trimmed
	 * response text, or the fallback when the response is empty or carries
	 * no text at all.
	 */
	public static String ask(final ChatClient chatClient, final String prompt,
		final String fallback) {

		final String text = chatClient.ask(prompt);
		return text == null || text.isBlank() ? fallback : text.trim();
	}
}
