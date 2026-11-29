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

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/**
 * Looks for a spot somewhere no player may be without holding up the
 * server: each candidate's chunk is loaded, generated where need be, off
 * the server thread, and the spot is then looked for and handed over on
 * the server thread, where Paper completes the load.
 */
public final class GroundSearch {

	private GroundSearch() {
	}

	/**
	 * Tries candidates one after another until a spot is found or the
	 * tries run out. A search stops, saying nothing, once the plugin is
	 * disabled.
	 *
	 * @param candidates the next place to try, x and z being what counts
	 * @param spotAt     the spot at a loaded candidate, or null for none
	 * @param found      handed the spot found
	 * @param none       run once every try came to nothing, or looking failed
	 */
	public static void find(final Plugin plugin,
		final Supplier<Location> candidates, final int tries,
		final UnaryOperator<Location> spotAt, final Consumer<Location> found,
		final Runnable none) {

		new Search(plugin, candidates, spotAt, found, none).next(tries);
	}

	private record Search(Plugin plugin, Supplier<Location> candidates,
		UnaryOperator<Location> spotAt, Consumer<Location> found,
		Runnable none) {

		void next(final int tries) {
			if (tries <= 0) {
				runNone();
				return;
			}
			final Location candidate;
			final CompletableFuture<Chunk> load;
			try {
				candidate = candidates.get();
				load = candidate.getWorld().getChunkAtAsync(
					candidate.getBlockX() >> 4, candidate.getBlockZ() >> 4, true);
			} catch (final Throwable e) {
				plugin.getLogger().log(Level.SEVERE,
					"Could not pick a place to look for ground", e);
				runNone();
				return;
			}
			load.whenComplete((chunk, failure) -> {
				if (plugin.isEnabled()) {
					lookAt(candidate, failure == null && chunk != null, tries);
				}
			});
		}

		/**
		 * Looks at a candidate whose chunk loaded, one cancelled being a
		 * miss, and hands a spot found over. The future would swallow what
		 * is thrown: it is logged here, and a failure taking the spot is
		 * not one finding it.
		 */
		private void lookAt(final Location candidate, final boolean loaded,
			final int tries) {

			final Location spot;
			try {
				spot = loaded ? spotAt.apply(candidate) : null;
			} catch (final Throwable e) {
				plugin.getLogger().log(Level.SEVERE,
					"Could not look for ground at " + candidate, e);
				runNone();
				return;
			}
			if (spot == null) {
				next(tries - 1);
				return;
			}
			try {
				found.accept(spot);
			} catch (final Throwable e) {
				plugin.getLogger().log(Level.SEVERE,
					"Could not take the ground found at " + spot, e);
			}
		}

		private void runNone() {
			try {
				none.run();
			} catch (final Throwable e) {
				plugin.getLogger().log(Level.SEVERE,
					"Could not end a search that found no ground", e);
			}
		}
	}
}
