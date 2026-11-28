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

import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Utility for single-prompt chat model calls.
 */
public final class AiChat {

	private AiChat() {
	}

	/**
	 * Sends a single user prompt off the server thread, where the call
	 * blocks, and hands the reply back on the server thread.
	 *
	 * @param fallback what is handed back when the model answers with
	 *                 nothing or the call fails
	 */
	public static void askAsync(final JavaPlugin plugin,
		final ChatClient chatClient, final String prompt, final String fallback,
		final Consumer<String> onMainThread) {

		Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
			final String reply =
				ask(plugin.getLogger(), chatClient, prompt, fallback);
			Bukkit.getScheduler().runTask(plugin,
				() -> onMainThread.accept(reply));
		});
	}

	/**
	 * The trimmed reply text, or the fallback when the reply is blank or the
	 * call fails.
	 */
	/* default */ static String ask(final Logger logger, final ChatClient chatClient,
		final String prompt, final String fallback) {

		try {
			final String text = chatClient.ask(prompt);
			return text.isBlank() ? fallback : text.trim();
		} catch (final RuntimeException e) {
			logger.log(Level.WARNING,
				"The chat model did not answer; using a fallback reply", e);
			return fallback;
		}
	}
}
