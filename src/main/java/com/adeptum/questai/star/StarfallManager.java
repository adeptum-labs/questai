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

package com.adeptum.questai.star;

import com.adeptum.questai.SubPlugin;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.mob.MobVariant;
import com.adeptum.questai.utility.GroundSearch;
import com.adeptum.questai.utility.NaturalTerrain;
import com.adeptum.questai.utility.SpawnGround;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

/**
 * Schedules the rare starfall: a visible streak across the night sky, a
 * crater carved only into natural terrain, a glowing Star Fragment and
 * three cinderling guards. All state is in-memory; the crater and the
 * fragment are intentionally permanent.
 */
public class StarfallManager implements SubPlugin {

	private static final long POLL_TICKS = 600L;
	private static final long STREAK_STEP_TICKS = 4L;

	private final JavaPlugin plugin;
	private final MobForge mobForge;

	private long cooldownUntil;
	/**
	 * True while a fall is under way and its cooldown not yet started: its
	 * ground still being looked for or loaded.
	 */
	private boolean seeking;
	private BukkitTask pollTask;
	private BukkitTask smokeTask;
	/** Chunks held loaded round a star coming down and under its smoke. */
	private final List<Chunk> held = new ArrayList<>();

	public StarfallManager(final JavaPlugin plugin, final MobForge mobForge) {
		this.plugin = plugin;
		this.mobForge = mobForge;
	}

	@Override
	public void onEnable() {
		pollTask = Bukkit.getScheduler().runTaskTimer(plugin, this::poll,
			POLL_TICKS, POLL_TICKS);
	}

	@Override
	public void onDisable() {
		if (pollTask != null) {
			pollTask.cancel();
		}
		if (smokeTask != null) {
			smokeTask.cancel();
		}
		List.copyOf(held).forEach(this::release);
	}

	private void poll() {
		final Player anchor = pickAnchor();
		if (seeking || anchor == null
			|| !Starfall.canFall(anchor.getWorld().getTime(),
				ThreadLocalRandom.current().nextDouble(),
				System.currentTimeMillis(), cooldownUntil)) {
			return;
		}

		seeking = true;
		final Location from = anchor.getLocation();
		GroundSearch.find(plugin, () -> impactCandidate(from), Starfall.MAX_IMPACT_TRIES,
			StarfallManager::impactAt, impact -> land(anchor, impact),
			() -> seeking = false);
	}

	/**
	 * Brings the star down on the impact found, seen from the anchor. The
	 * fall stays under way while the ground round it loads, so no poll
	 * starts a second one meanwhile.
	 */
	/* default */ void land(final Player anchor, final Location impact) {
		if (plugin.isEnabled() && anchor.isOnline()
			&& anchor.getWorld() == impact.getWorld()) {
			seeking = true;
			holdGroundRound(impact, () -> beginStreak(anchor, impact));
		} else {
			seeking = false;
		}
	}

	/** Whether a fall is under way before its cooldown has started. */
	/* default */ boolean fallUnderWay() {
		return seeking;
	}

	/**
	 * Loads the chunks round the impact's off the server thread, the
	 * crater and its guards reaching into them, and holds them loaded until
	 * the star is down.
	 */
	private void holdGroundRound(final Location impact, final Runnable then) {
		final World world = impact.getWorld();
		final int chunkX = impact.getBlockX() >> 4;
		final int chunkZ = impact.getBlockZ() >> 4;
		final List<CompletableFuture<Chunk>> loads = new ArrayList<>();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				loads.add(world.getChunkAtAsync(chunkX + dx, chunkZ + dz, true));
			}
		}
		CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new))
			.whenComplete((loaded, failure) -> {
				try {
					if (failure != null) {
						plugin.getLogger().log(Level.WARNING,
							"Could not load the ground round a falling star", failure);
					} else if (plugin.isEnabled()) {
						holdAll(loads, impact, then);
					}
				} finally {
					// Down with its cooldown started, or given up
					seeking = false;
				}
			});
	}

	private void holdAll(final List<CompletableFuture<Chunk>> loads,
		final Location impact, final Runnable then) {

		try {
			for (final CompletableFuture<Chunk> load : loads) {
				// A load cancelled, as on a world unloading, comes back empty
				hold(Objects.requireNonNull(load.join(),
					"A chunk round a falling star was not loaded"));
			}
			then.run();
		} catch (final RuntimeException e) {
			plugin.getLogger().log(Level.WARNING,
				"Could not bring a falling star down", e);
			releaseRound(impact, false);
		}
	}

	private void hold(final Chunk chunk) {
		chunk.getWorld().addPluginChunkTicket(chunk.getX(), chunk.getZ(), plugin);
		held.add(chunk);
	}

	private void release(final Chunk chunk) {
		if (held.remove(chunk)) {
			chunk.getWorld().removePluginChunkTicket(chunk.getX(), chunk.getZ(),
				plugin);
		}
	}

	private static boolean isUnder(final Location where, final Chunk chunk) {
		return chunk.getWorld() == where.getWorld()
			&& chunk.getX() == where.getBlockX() >> 4
			&& chunk.getZ() == where.getBlockZ() >> 4;
	}

	private Player pickAnchor() {
		final List<? extends Player> players = Bukkit.getOnlinePlayers().stream()
			.filter(p -> p.getWorld().getEnvironment() == World.Environment.NORMAL)
			.toList();
		return players.isEmpty() ? null
			: players.get(ThreadLocalRandom.current().nextInt(players.size()));
	}

	/**
	 * Somewhere 200 to 500 blocks from the anchor, often past what any
	 * player keeps loaded: up to eight are tried, each loaded off the
	 * server thread, and a starless night when none will take a star.
	 */
	private static Location impactCandidate(final Location from) {
		final Starfall.Offset offset =
			Starfall.impactOffset(ThreadLocalRandom.current());
		return from.clone().add(offset.x(), 0, offset.z());
	}

	/** The impact at a loaded candidate, on ordinary natural terrain only. */
	private static Location impactAt(final Location candidate) {
		final World world = candidate.getWorld();
		final int x = candidate.getBlockX();
		final int z = candidate.getBlockZ();
		final int y = world.getHighestBlockYAt(x, z);
		return y > world.getMinHeight() && NaturalTerrain.isSurface(
			world.getBlockAt(x, y, z).getType())
			? new Location(world, x + 0.5, y, z + 0.5) : null;
	}

	private void beginStreak(final Player anchor, final Location impact) {
		cooldownUntil = System.currentTimeMillis() + Starfall.COOLDOWN_MILLIS;
		final Location start = anchor.getLocation();
		final List<Starfall.Vec> points = Starfall.streakPoints(
			start.getX(), start.getY() + 90, start.getZ(),
			impact.getX(), impact.getY(), impact.getZ());
		final World world = impact.getWorld();

		new BukkitRunnable() {
			private int step;

			@Override
			public void run() {
				final Starfall.Vec point = points.get(step);
				world.spawnParticle(Particle.END_ROD, point.x(), point.y(),
					point.z(), 20, 0.6, 0.6, 0.6, 0.02, null, true);
				world.spawnParticle(Particle.FIREWORK, point.x(), point.y(),
					point.z(), 10, 0.4, 0.4, 0.4, 0.05, null, true);
				step++;
				if (step >= points.size()) {
					cancel();
					impact(impact);
				}
			}
		}.runTaskTimer(plugin, 0L, STREAK_STEP_TICKS);
	}

	private void impact(final Location center) {
		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		boolean smoking = false;
		try {
			carveCrater(center, rng);
			dropFragment(center);
			spawnGuards(center, rng);
			announce(center);
			beginSmoke(center);
			smoking = true;
		} finally {
			// Only the smoke, and the fragment and guards about it, stay held
			releaseRound(center, smoking);
		}
	}

	private void releaseRound(final Location center, final boolean keepCenter) {
		List.copyOf(held).stream().filter(chunk -> isNear(center, chunk)
			&& !(keepCenter && isUnder(center, chunk))).forEach(this::release);
	}

	private static boolean isNear(final Location where, final Chunk chunk) {
		return chunk.getWorld() == where.getWorld()
			&& Math.abs(chunk.getX() - (where.getBlockX() >> 4)) <= 1
			&& Math.abs(chunk.getZ() - (where.getBlockZ() >> 4)) <= 1;
	}

	/**
	 * Carves the bowl and scorches shell and rim, replacing only blocks
	 * that pass the natural-terrain whitelist so player builds, ores,
	 * liquids and tile entities always survive.
	 */
	private void carveCrater(final Location center, final Random rng) {
		for (final Starfall.Offset offset : Starfall.craterOffsets()) {
			replaceNatural(center, offset, Material.AIR);
		}
		for (final Starfall.Offset offset : Starfall.shellOffsets()) {
			replaceNatural(center, offset, scorched(rng));
		}
		scorchRim(center, rng);

		// Guarantee the fragment a solid resting place
		final Location bottom = center.clone().add(0, -4, 0);
		if (!bottom.getBlock().getType().isSolid()) {
			bottom.getBlock().setType(Material.BLACKSTONE);
		}
	}

	private void scorchRim(final Location center, final Random rng) {
		for (final Starfall.Offset offset : Starfall.rimOffsets()) {
			final Material material = scorched(rng);
			if (replaceNatural(center, offset, material)
				&& material == Material.MAGMA_BLOCK) {
				igniteAbove(center, offset);
			}
		}
	}

	private boolean replaceNatural(final Location center,
		final Starfall.Offset offset, final Material material) {

		final Location loc =
			center.clone().add(offset.x(), offset.y(), offset.z());
		if (NaturalTerrain.isSurface(loc.getBlock().getType())) {
			loc.getBlock().setType(material);
			return true;
		}
		return false;
	}

	private Material scorched(final Random rng) {
		final double roll = rng.nextDouble();
		if (roll < 0.55) {
			return Material.COBBLED_DEEPSLATE;
		}
		return roll < 0.9 ? Material.BLACKSTONE : Material.MAGMA_BLOCK;
	}

	private void igniteAbove(final Location center, final Starfall.Offset offset) {
		final Location above =
			center.clone().add(offset.x(), offset.y() + 1, offset.z());
		if (above.getBlock().getType() == Material.AIR) {
			above.getBlock().setType(Material.FIRE);
		}
	}

	private void dropFragment(final Location center) {
		final Location rest = center.clone().add(0, 1, 0);
		final Item item = center.getWorld().dropItem(rest,
			StarFragment.create());
		item.setGlowing(true);
		item.setUnlimitedLifetime(true);
		item.setWillAge(false);
		item.setInvulnerable(true);
	}

	private void spawnGuards(final Location center, final Random rng) {
		final World world = center.getWorld();
		for (final Starfall.Offset offset : Starfall.guardOffsets(rng)) {
			// A guard whose ring position lands on a roof, a canopy or open
			// water is simply not posted; the crater keeps the rest
			final Location loc = SpawnGround.findSurface(world,
				center.getBlockX() + offset.x(),
				center.getBlockZ() + offset.z());
			if (loc != null) {
				world.spawn(loc, Spider.class,
					spider -> mobForge.forge(spider, MobVariant.CINDERLING));
			}
		}
	}

	private void announce(final Location impact) {
		final double radiusSq =
			Starfall.ANNOUNCE_RADIUS * Starfall.ANNOUNCE_RADIUS;
		for (final Player player : impact.getWorld().getPlayers()) {
			final Location loc = player.getLocation();
			final double dx = impact.getX() - loc.getX();
			final double dz = impact.getZ() - loc.getZ();
			if (dx * dx + dz * dz > radiusSq) {
				continue;
			}

			// Play the boom from the impact's direction so it carries
			final Location soundLoc =
				player.getEyeLocation().add(Starfall.boomOffset(dx, dz));
			player.playSound(soundLoc,
				Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.5f, 0.7f);
			player.playSound(soundLoc,
				Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 0.5f);
			player.sendMessage("\u00a7bSomething fell from the sky to the "
				+ Starfall.directionPhrase(dx, dz) + "!");
		}
	}

	private void beginSmoke(final Location center) {
		final Location smoke = center.clone().add(0, 1, 0);
		final World world = center.getWorld();
		smokeTask = new BukkitRunnable() {
			private int ticks;

			@Override
			public void run() {
				world.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, smoke,
					3, 1.5, 0.5, 1.5, 0.01, null, true);
				world.spawnParticle(Particle.LAVA, smoke, 2, 1.5, 0.3, 1.5);
				ticks += 20;
				if (ticks >= Starfall.SMOKE_TICKS) {
					cancel();
					List.copyOf(held).stream()
						.filter(chunk -> isUnder(center, chunk))
						.forEach(StarfallManager.this::release);
				}
			}
		}.runTaskTimer(plugin, 20L, 20L);
	}
}
