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

package com.adeptum.questai.quest;

import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.event.VillageEvents;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.fortify.WorkRewards;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.relic.QuestRelic;
import com.adeptum.questai.relic.RelicEffects;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.relic.RelicRoll;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.utility.SkillXp;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.VillagerProfile;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/**
 * What a finished quest brings: the giver's gratitude and standing, the
 * next step of a chain, experience and a chance at a relic.
 */
public final class QuestRewards {

	private final Logger logger;
	private final QuestManager questManager;
	private final VillagerProfileStore profileStore;
	private final Standings standings;
	private final VillageEventManager eventManager;
	private final VillageFortification fortification;

	public QuestRewards(final Logger logger, final QuestManager questManager,
		final VillagerProfileStore profileStore, final Standings standings,
		final VillageEventManager eventManager,
		final VillageFortification fortification) {

		this.logger = logger;
		this.questManager = questManager;
		this.profileStore = profileStore;
		this.standings = standings;
		this.eventManager = eventManager;
		this.fortification = fortification;
	}

	/**
	 * Runs the shared quest-completion sequence: boss bars, quest removal,
	 * villager data, completion message and reward.
	 *
	 * @return true if the quest was still active and is now completed
	 */
	public boolean complete(final Player player, final QuestProgress progress,
		final String message) {

		final Quest quest = progress.getQuest();
		questManager.removeBossBars(player, progress);
		if (!questManager.completeQuest(player, quest)) {
			return false;
		}
		QuestTags.removeFrom(player.getInventory(), quest);
		questManager.forgetQuestGiven(quest.getVillagerUuid());

		String completionMessage = message;
		final int standingBefore = readStandingBefore(player, quest);
		if (quest.getVillagerUuid() != null) {
			profileStore.recordEvent(quest.getVillagerUuid(), player.getUniqueId(),
				MemoryEvent.Type.QUEST_COMPLETED, quest.getTitle());
			awardQuestStanding(player, quest.getVillagerUuid());
			final String giverName = profileStore.getName(quest.getVillagerUuid());
			if (giverName != null) {
				completionMessage = message + " §7— §a" + giverName
					+ "§7 is grateful.";
			}
		}
		final double relicChance = progressChain(player, quest);
		player.sendMessage(completionMessage);
		try {
			rewardPlayer(player, quest, standingBefore);
		} catch (final RuntimeException e) {
			logger.log(Level.WARNING, "[RandomQuestPlugin] Could not"
				+ " reward " + player.getName() + " for " + quest.getTitle(), e);
		}
		offerRelic(player, relicChance);
		return true;
	}

	/**
	 * Standing with the quest's anchor village before this completion's
	 * award lands; zero when standing is unwired or the quest names no
	 * giver, so an unwired reward path stays unscaled.
	 */
	private int readStandingBefore(final Player player, final Quest quest) {
		if (standings == null || quest.getVillagerUuid() == null) {
			return 0;
		}
		return standings.at(questAnchor(player, quest.getVillagerUuid()),
			player.getUniqueId());
	}

	/**
	 * Standing is earned with the giver's village — falling back to
	 * wherever the player stands when the giver has no known home.
	 */
	private void awardQuestStanding(final Player player, final UUID giver) {
		if (standings == null) {
			return;
		}
		standings.change(player, questAnchor(player, giver),
			Reputation.QUEST_COMPLETED);
	}

	/**
	 * The village a quest is anchored to: the giver's stored home, or
	 * wherever the player stands when the giver has none known.
	 */
	private Location questAnchor(final Player player, final UUID giver) {
		Location where = player.getLocation();
		final VillagerProfile profile = profileStore.get(giver);
		if (profile != null && profile.getLocation() != null) {
			final Location home = profile.getLocation().toLocation();
			where = home != null ? home : where;
		}
		return where;
	}

	/**
	 * Advances, finishes or possibly opens a quest chain for the giver.
	 *
	 * @return the relic chance to use for this completion
	 */
	private double progressChain(final Player player, final Quest quest) {
		final UUID giver = quest.getVillagerUuid();
		if (giver == null) {
			return RelicRoll.QUEST_AWARD_CHANCE;
		}
		if (quest.getChainStep() > 0) {
			return advanceChain(player, quest, giver);
		}
		maybeOpenChain(player, quest, giver);
		return RelicRoll.QUEST_AWARD_CHANCE;
	}

	private double advanceChain(final Player player, final Quest quest,
		final UUID giver) {

		if (QuestChains.isFinale(quest.getChainStep(), quest.getChainLength())) {
			profileStore.clearChain(giver, player.getUniqueId());
			player.sendMessage(
				"§6You have seen this matter through to its end!");
			return QuestChains.finaleRelicChance();
		}
		profileStore.advanceChain(giver, player.getUniqueId(),
			quest.getTitle());
		player.sendMessage("§eIt seems the matter is not yet finished...");
		return RelicRoll.QUEST_AWARD_CHANCE;
	}

	private void maybeOpenChain(final Player player, final Quest quest,
		final UUID giver) {

		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		if (QuestChains.opens(rng) && profileStore.openChain(giver,
			player.getUniqueId(), QuestChains.rollLength(rng),
			quest.getTitle())) {
			final String name = profileStore.getName(giver);
			player.sendMessage("§e" + (name == null ? "The villager" : name)
				+ " has more work for you. Come back soon.");
		}
	}

	/** Rolls for a relic the player does not own yet and hands it over. */
	public void offerRelic(final Player player, final double chance) {
		final QuestRelic relic = RelicRoll.roll(ThreadLocalRandom.current(),
			chance,
			RelicItems.ownedRelics(player.getInventory().getContents()));
		if (relic == null) {
			return;
		}

		Inventories.giveOrDrop(player, RelicItems.create(relic));
		player.sendMessage("§6§lA relic finds its way to you: §r"
			+ relic.getDisplayName() + "§6§l!");
		player.playSound(player.getLocation(),
			Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.2f);
	}

	private void rewardPlayer(final Player player, final Quest quest,
		final int standingBefore) {
		final boolean quill = RelicItems.holds(
			player.getInventory().getContents(), QuestRelic.ELDERS_QUILL);
		final boolean festival =
			eventManager.festivalBoostApplies(player.getLocation());
		final String skill = quest.getRewardTarget();

		int xp = RelicEffects.questXp(quest.getRewardAmount(), quill);
		if (festival) {
			xp = VillageEvents.festivalXp(xp);
		}
		if (fortification != null
			&& fortification.bellBoostApplies(player.getLocation())) {
			xp = WorkRewards.bellBoost(xp);
		}
		xp = Reputation.rewardScale(xp, standingBefore);
		SkillXp.award(player, skill, xp);
		player.sendMessage("§aYou earned " + xp + " MCMMO XP in " + skill + "!"
			+ (quill ? " §6(Elder's Quill +25%)" : "")
			+ (festival ? " §6(Festival +50%)" : ""));
	}
}
