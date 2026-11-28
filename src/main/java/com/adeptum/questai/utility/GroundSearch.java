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
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;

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
	 * tries run out.
	 *
	 * @param candidates the next place to try, x and z being what counts
	 * @param spotAt     the spot at a loaded candidate, or null for none
	 * @param found      handed the spot found
	 * @param none       run once every try came to nothing
	 */
	public static void find(final Supplier<Location> candidates,
		final int tries, final UnaryOperator<Location> spotAt,
		final Consumer<Location> found, final Runnable none) {

		if (tries <= 0) {
			none.run();
			return;
		}
		final Location candidate = candidates.get();
		candidate.getWorld().getChunkAtAsync(candidate.getBlockX() >> 4,
			candidate.getBlockZ() >> 4, true).whenComplete((chunk, failure) -> {
				try {
					final Location spot = failure == null
						? spotAt.apply(candidate) : null;
					if (spot == null) {
						find(candidates, tries - 1, spotAt, found, none);
					} else {
						found.accept(spot);
					}
				} catch (final RuntimeException e) {
					// The future would swallow it, and leave the caller waiting
					Bukkit.getLogger().log(Level.SEVERE,
						"Could not look for ground at " + candidate, e);
					none.run();
				}
			});
	}
}
