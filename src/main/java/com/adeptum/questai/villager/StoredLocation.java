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

package com.adeptum.questai.villager;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * World-independent snapshot of an entity position, safe to persist and to
 * hold for villagers whose chunks are unloaded.
 */
public record StoredLocation(UUID worldId, double x, double y, double z) {

	/**
	 * How near two places stand to count as one village's: how far its
	 * gossip carries, its villagers befriend, and its events reach.
	 */
	public static final double NEIGHBOURHOOD_RADIUS = 48.0;

	public static StoredLocation from(final Location location) {
		return new StoredLocation(location.getWorld().getUID(),
			location.getX(), location.getY(), location.getZ());
	}

	/** Squared horizontal distance to the given point in the same world. */
	public double distanceSquaredXz(final double originX, final double originZ) {
		final double dx = x - originX;
		final double dz = z - originZ;
		return dx * dx + dz * dz;
	}

	/** True for a point in the same world within the radius across the ground. */
	public boolean withinXz(final UUID otherWorldId, final double otherX,
		final double otherZ, final double radius) {

		return worldId.equals(otherWorldId)
			&& distanceSquaredXz(otherX, otherZ) <= radius * radius;
	}

	public boolean withinXz(final StoredLocation other, final double radius) {
		return withinXz(other.worldId(), other.x(), other.z(), radius);
	}

	/** Resolves to a Bukkit location, or null when the world is not loaded. */
	public Location toLocation() {
		final World world = Bukkit.getWorld(worldId);
		return world == null ? null : new Location(world, x, y, z);
	}
}
