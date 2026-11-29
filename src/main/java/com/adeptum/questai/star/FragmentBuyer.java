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

import com.adeptum.questai.quest.QuestRewards;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.utility.SkillXp;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;

/** A villager buying the star fragment a player offers. */
public final class FragmentBuyer {

	private final Logger logger;
	private final VillagerProfileStore profileStore;
	private final QuestRewards rewards;

	public FragmentBuyer(final Logger logger,
		final VillagerProfileStore profileStore, final QuestRewards rewards) {

		this.logger = logger;
		this.profileStore = profileStore;
		this.rewards = rewards;
	}

	/**
	 * Buys a star fragment held in the player's main hand: pays a hefty
	 * reward, consumes it, remembers the sale and rolls a boosted relic. The
	 * fragment is taken before it is paid for, so nothing a payment runs can
	 * leave it paid for and kept; a payment that fails hands it back.
	 *
	 * @return true when the click was a fragment offered
	 */
	public boolean trySell(final Player player, final Villager villager,
		final String name) {

		final ItemStack hand = player.getInventory().getItemInMainHand();
		if (!StarFragment.isFragment(hand)) {
			return false;
		}
		final ItemStack fragment = hand.asOne();
		hand.setAmount(hand.getAmount() - 1);
		final String skill =
			SkillXp.randomRewardSkill(ThreadLocalRandom.current());
		try {
			SkillXp.award(player, skill, Starfall.SELL_XP);
		} catch (final RuntimeException e) {
			logger.log(Level.WARNING, "[RandomQuestPlugin] Could not"
				+ " pay " + player.getName() + " for a star fragment", e);
			Inventories.giveOrDrop(player, fragment);
			player.sendMessage("§eThe villager cannot take the fragment just now"
				+ " and hands it back.");
			return true;
		}

		player.sendMessage("§b" + name + " turns the fragment over in wonder"
			+ " — §a" + Starfall.SELL_XP + " MCMMO XP in " + skill + "!");
		player.playSound(player.getLocation(),
			Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.2f);
		player.playSound(player.getLocation(),
			Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);

		profileStore.recordEvent(villager.getUniqueId(), player.getUniqueId(),
			MemoryEvent.Type.CLAIMED_STAR, "a fragment of a fallen star");
		rewards.offerRelic(player, Starfall.SELL_RELIC_CHANCE);
		return true;
	}
}
