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

import java.util.Optional;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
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
	 * @param label    what is asked for, for the log, such as "a quest"
	 * @param fallback what is handed back when the model answers with
	 *                 nothing or the call fails
	 */
	public static void askAsync(final JavaPlugin plugin,
		final ChatClient chatClient, final String label, final String prompt,
		final String fallback, final Consumer<String> onMainThread) {

		askAsync(plugin, chatClient, label, prompt, onMainThread,
			() -> onMainThread.accept(fallback));
	}

	/**
	 * Sends a single user prompt off the server thread, where the call
	 * blocks, and hands back on the server thread either the answer or word
	 * that there is none. One of the two always runs, unless the plugin is
	 * disabled meanwhile, so whatever a caller keeps for the call in flight
	 * is let go of.
	 *
	 * @param label what is asked for, for the log, such as "a quest"
	 */
	public static void askAsync(final JavaPlugin plugin,
		final ChatClient chatClient, final String label, final String prompt,
		final Consumer<String> onAnswer, final Runnable onNoAnswer) {

		Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
			final Optional<String> answer =
				ask(plugin.getLogger(), chatClient, label, prompt);
			onServerThread(plugin,
				() -> answer.ifPresentOrElse(onAnswer, onNoAnswer));
		});
	}

	private static void onServerThread(final JavaPlugin plugin,
		final Runnable task) {

		if (!plugin.isEnabled()) {
			return;
		}
		try {
			Bukkit.getScheduler().runTask(plugin, task);
		} catch (final IllegalPluginAccessException e) {
			// Disabled since the check above: there is no one left to tell
			plugin.getLogger().log(Level.FINE,
				"Dropped a chat model reply while stopping", e);
		}
	}

	/**
	 * The trimmed reply text, or nothing when the reply is blank or the
	 * call fails in any way: the caller is owed an answer either way.
	 */
	/* default */ static Optional<String> ask(final Logger logger,
		final ChatClient chatClient, final String label, final String prompt) {

		try {
			final String text = chatClient.ask(prompt);
			return text == null || text.isBlank() ? Optional.empty()
				: Optional.of(text.trim());
		} catch (final Throwable e) {
			logger.log(Level.WARNING, "The chat model gave no answer for "
				+ label + "; using a fallback", e);
			return Optional.empty();
		}
	}
}
