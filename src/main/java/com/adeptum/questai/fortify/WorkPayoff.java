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


package com.adeptum.questai.fortify;

import com.adeptum.questai.mob.MobDrops;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.utility.Nearby;
import com.adeptum.questai.utility.SkillXp;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * What a finished work brings: its scaffolding down, the village's
 * celebration, the ladder moved up, and the memory and rewards of
 * everyone who watched it go up.
 */
@RequiredArgsConstructor
class WorkPayoff {

	private final JavaPlugin plugin;
	private final VillageWorksStore worksStore;
	private final VillagerProfileStore profileStore;
	private final MobForge mobForge;
	private final double witnessRadius;

	/** Clears a finished work's scaffolding, celebrates it and pays it off. */
	/* default */ void finish(final String rowId, final WorkState state,
		final Location site, final VillageWork work,
		final WorkSchematic schematic) {

		clearTemporaryWorks(site, state.getRotation(), schematic);
		celebrate(site, schematic);
		if (work == VillageWork.BELL_TOWER) {
			for (int ring = 1; ring <= 3; ring++) {
				Bukkit.getScheduler().runTaskLater(plugin,
					() -> site.getWorld().playSound(site,
						Sound.BLOCK_BELL_USE, 1.0f, 1.0f),
					20L * ring);
			}
		}
		if (work == VillageWork.WATCHTOWER) {
			site.getWorld().spawnEntity(site.clone().add(4, 1, 8),
				EntityType.IRON_GOLEM);
		}
		payOff(rowId, work, site);
	}

	/**
	 * Moves the ladder up, seeds the memory, rewards the witnesses. The
	 * ladder moves first: a finish not on record pays out again next pulse.
	 * A memory that fails to take costs the witnesses nothing.
	 */
	/* default */ void payOff(final String rowId, final VillageWork work,
		final Location focus) {

		worksStore.completeTier(rowId);
		final List<Player> nearby = Nearby.players(focus, witnessRadius);
		try {
			recordMemory(focus, nearby, work);
		} catch (final RuntimeException e) {
			plugin.getLogger().log(Level.WARNING, "[VillageFortification] "
				+ "Could not record the raising of " + work.getDisplayName(), e);
		}
		for (final Player player : nearby) {
			try {
				reward(player, work);
			} catch (final RuntimeException e) {
				plugin.getLogger().log(Level.WARNING, "[VillageFortification] "
					+ "Could not reward " + player.getName() + " for "
					+ work.getDisplayName(), e);
			}
		}
	}

	/**
	 * What a finished project hands a witness. The skill is drawn now
	 * rather than baked in when the project starts, matching how selling a
	 * star fragment works, from the pool quests and fragment sales share.
	 * Deliberately no relic roll: relics stay tied to quests, chains and
	 * stars.
	 */
	private void reward(final Player player, final VillageWork work) {
		SkillXp.award(player,
			SkillXp.randomRewardSkill(ThreadLocalRandom.current()),
			work.getXpReward());
		player.sendMessage("§6The village raises " + work.getDisplayName()
			+ ", and remembers who paid for it.");

		final MobDrops.GearRoll roll =
			MobDrops.roll(ThreadLocalRandom.current(), work.getGearChance());
		if (roll == null) {
			return;
		}
		Inventories.giveOrDrop(player, mobForge.buildGear(roll));
	}

	/** Everyone present is remembered by everyone who lives there. */
	private void recordMemory(final Location site, final List<Player> nearby,
		final VillageWork work) {

		profileStore.recordWitnessed(
			Nearby.villagers(site, witnessRadius).stream()
				.map(Villager::getUniqueId).toList(),
			nearby.stream().map(Player::getUniqueId).toList(),
			MemoryEvent.Type.RAISED_WORKS, work.getMemoryTitle());
	}

	/** The payoff moment: the village audibly enjoys its new structure. */
	private static void celebrate(final Location site,
		final WorkSchematic schematic) {

		final Location top = site.clone().add(schematic.getWidth() / 2.0,
			6, schematic.getDepth() / 2.0);
		site.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
			top, 80, 3.0, 3.0, 3.0);
		site.getWorld().playSound(top,
			Sound.ENTITY_VILLAGER_CELEBRATE, 1.0f, 1.0f);
	}

	/** The staging, stakes and materials dump come down at the finish. */
	private void clearTemporaryWorks(final Location site, final int rotation,
		final WorkSchematic schematic) {

		for (final BuildStage stage : BuildStage.values()) {
			for (final SchematicEntry raw : schematic.stage(stage)) {
				if (!raw.temporary()) {
					continue;
				}
				final SchematicEntry entry = WorkSchematic.rotate(raw, rotation,
					schematic.getWidth(), schematic.getDepth());
				site.getWorld().getBlockAt(
					site.getBlockX() + entry.x(),
					site.getBlockY() + entry.y(),
					site.getBlockZ() + entry.z())
					.setType(Material.AIR, false);
			}
		}
	}
}
