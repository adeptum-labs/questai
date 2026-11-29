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

package com.adeptum.questai.caravan;

import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageRegistry;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;

/**
 * Where a caravan from a giver's village can go: another named village in
 * the same world, far enough for a journey and near enough to finish one.
 */
public final class CaravanDestinations {

	/** The two ends of a caravan run. */
	public record Run(NamedVillage origin, NamedVillage destination) {
	}

	private final VillageRegistry registry;
	private final boolean enabled;
	private final double minDistance;
	private final double maxDistance;
	private final RandomGenerator random;

	public CaravanDestinations(final VillageRegistry registry,
		final boolean enabled, final double minDistance,
		final double maxDistance, final RandomGenerator random) {

		this.registry = registry;
		this.enabled = enabled;
		this.minDistance = minDistance;
		this.maxDistance = maxDistance;
		this.random = random;
	}

	/** The destinations the config allows, or none when caravans are off. */
	public static CaravanDestinations fromConfig(final VillageRegistry registry,
		final FileConfiguration config) {

		return new CaravanDestinations(registry,
			config.getBoolean("villages.caravan.enabled", true),
			config.getDouble("villages.caravan.min-distance", 150),
			config.getDouble("villages.caravan.max-distance", 800),
			ThreadLocalRandom.current());
	}

	/** Destinations for a server without caravans. */
	public static CaravanDestinations none() {
		return new CaravanDestinations(null, false, 0, 0,
			ThreadLocalRandom.current());
	}

	/**
	 * A run from the village the giver stands in to one picked at random
	 * among those within reach, or null when there is none.
	 */
	public Run pick(final Location giver) {
		if (!enabled) {
			return null;
		}
		final NamedVillage origin = registry.find(giver);
		if (origin == null) {
			return null;
		}
		final List<NamedVillage> reachable = registry.all().stream()
			.filter(village -> !village.id().equals(origin.id()))
			.filter(village -> village.centre().worldId()
				.equals(origin.centre().worldId()))
			.filter(village -> withinReach(origin, village))
			.toList();
		return reachable.isEmpty() ? null
			: new Run(origin, reachable.get(random.nextInt(reachable.size())));
	}

	/** The live village a row id stands for, or null when there is none. */
	public NamedVillage village(final String rowId) {
		return registry == null ? null : registry.byRowId(rowId);
	}

	private boolean withinReach(final NamedVillage origin,
		final NamedVillage village) {

		final double distance = Math.sqrt(village.centre().distanceSquaredXz(
			origin.centre().x(), origin.centre().z()));
		return distance >= minDistance && distance <= maxDistance;
	}
}
