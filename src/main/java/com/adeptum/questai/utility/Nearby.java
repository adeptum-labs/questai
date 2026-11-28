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

import java.util.List;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;

/** Who stands close to a place. */
public final class Nearby {

	/** How far above or below a place a villager still counts as there. */
	private static final double VILLAGER_HEIGHT = 16;

	private Nearby() {
	}

	/** The players in the location's world within the radius of it. */
	public static List<Player> players(final Location location,
		final double radius) {

		return location.getWorld().getPlayers().stream()
			.filter(player -> player.getLocation()
				.distanceSquared(location) <= radius * radius)
			.toList();
	}

	/**
	 * The villagers in the box reaching the radius out from the location
	 * and {@link #VILLAGER_HEIGHT} blocks above and below it.
	 */
	public static List<Villager> villagers(final Location location,
		final double radius) {

		return location.getWorld()
			.getNearbyEntities(location, radius, VILLAGER_HEIGHT, radius).stream()
			.filter(Villager.class::isInstance)
			.map(Villager.class::cast)
			.toList();
	}
}
