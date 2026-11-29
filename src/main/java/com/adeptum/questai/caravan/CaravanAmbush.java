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

import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.mob.MobVariant;
import com.adeptum.questai.utility.GroundSearch;
import com.adeptum.questai.utility.SpawnGround;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.plugin.Plugin;

/**
 * Raises the raiders that fall upon a caravan on the road: dressed and
 * driven like a village raid's, on a ring around the trader, and at night
 * led by one of the forged dead.
 */
public final class CaravanAmbush {

	private static final int MIN_RAIDERS = 3;
	private static final int MAX_RAIDERS = 5;
	private static final double RING_MIN = 12;
	private static final double RING_MAX = 20;
	private static final int TRIES = 4;
	private static final int SWARM_MATES = 2;
	private static final long NIGHT_START = 13_000L;
	private static final long NIGHT_END = 23_000L;

	private final Plugin plugin;
	private final MobForge forge;
	private final RandomGenerator random;

	public CaravanAmbush(final Plugin plugin, final MobForge forge,
		final RandomGenerator random) {

		this.plugin = plugin;
		this.forge = forge;
		this.random = random;
	}

	/**
	 * Sends raiders for the ground around the centre. Each looks for its
	 * own footing, which may take a chunk load, so each arrives later.
	 *
	 * @param targets what the raiders go for, as it stands when they come
	 * @param joined  handed every raider that arrives
	 * @param settled run once for each raider sent, arrived or not
	 * @return how many raiders were sent
	 */
	public int raise(final Location centre,
		final Supplier<List<? extends LivingEntity>> targets,
		final Consumer<LivingEntity> joined, final Runnable settled) {

		final World world = centre.getWorld();
		final boolean night = isNight(world.getTime());
		final int count = MIN_RAIDERS + random.nextInt(MAX_RAIDERS - MIN_RAIDERS + 1);
		for (int i = 0; i < count; i++) {
			final boolean leader = night && i == 0;
			GroundSearch.find(plugin, () -> onRing(centre), TRIES,
				spot -> SpawnGround.findSurface(world, spot.getBlockX(),
					spot.getBlockZ()),
				spot -> {
					try {
						spawn(spot, leader, targets.get(), joined);
					} finally {
						settled.run();
					}
				}, settled);
		}
		return count;
	}

	/** True in the stretch of the day the dead walk. */
	static boolean isNight(final long time) {
		return time >= NIGHT_START && time < NIGHT_END;
	}

	private Location onRing(final Location centre) {
		final double angle = random.nextDouble() * 2 * Math.PI;
		final double radius = RING_MIN + random.nextDouble() * (RING_MAX - RING_MIN);
		return centre.clone().add(radius * Math.cos(angle), 0,
			radius * Math.sin(angle));
	}

	private void spawn(final Location spot, final boolean leader,
		final List<? extends LivingEntity> targets,
		final Consumer<LivingEntity> joined) {

		final Zombie raider = spot.getWorld().spawn(spot, Zombie.class,
			CaravanAmbush::dress);
		if (leader && random.nextBoolean()) {
			forge.forge(raider, MobVariant.GRAVEHULK);
		} else if (leader) {
			forge.forge(raider, MobVariant.GRAVELING);
			spawnMates(raider, targets, joined);
		}
		send(raider, targets, joined);
	}

	private void spawnMates(final Zombie leader,
		final List<? extends LivingEntity> targets,
		final Consumer<LivingEntity> joined) {

		final Location origin = leader.getLocation();
		for (int i = 0; i < SWARM_MATES; i++) {
			final Location loc = SpawnGround.findNear(leader.getWorld(),
				origin.getBlockX() + random.nextInt(3) - 1, origin.getBlockY(),
				origin.getBlockZ() + random.nextInt(3) - 1);
			if (loc != null) {
				final Zombie mate = leader.getWorld().spawn(loc, Zombie.class,
					CaravanAmbush::dress);
				forge.forge(mate, MobVariant.GRAVELING);
				send(mate, targets, joined);
			}
		}
	}

	private void send(final Zombie raider,
		final List<? extends LivingEntity> targets,
		final Consumer<LivingEntity> joined) {

		if (!targets.isEmpty()) {
			raider.setTarget(targets.get(random.nextInt(targets.size())));
		}
		joined.accept(raider);
	}

	private static void dress(final Zombie raider) {
		raider.setAdult();
		raider.customName(Component.text("Raider", NamedTextColor.RED));
		raider.setCustomNameVisible(true);
		raider.setPersistent(false);
		raider.setRemoveWhenFarAway(false);
		raider.setShouldBurnInDay(false);
	}
}
