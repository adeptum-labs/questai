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

import com.adeptum.questai.relic.QuestRelic;
import com.adeptum.questai.relic.RelicEffects;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.relic.RelicRoll;
import com.adeptum.questai.utility.Pick;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** What a treasure hunt's chest holds once it is placed. */
public final class TreasureLoot {

	private TreasureLoot() {
	}

	/**
	 * Fills the chest with 2-3 common drops, 1-2 uncommon, a chance at a
	 * rare one and a jackpot relic the hunter does not own yet.
	 */
	public static void fill(final Inventory inv, final Set<QuestRelic> owned) {
		final var rng = ThreadLocalRandom.current();
		final ItemStack[] common = {
			new ItemStack(Material.IRON_INGOT, 4 + rng.nextInt(5)),
			new ItemStack(Material.BREAD, 4 + rng.nextInt(4)),
			new ItemStack(Material.ARROW, 8 + rng.nextInt(9)),
			new ItemStack(Material.GOLDEN_CARROT, 2 + rng.nextInt(3)),
			new ItemStack(Material.EMERALD, 1 + rng.nextInt(3)),
		};
		final ItemStack[] uncommon = {
			new ItemStack(Material.DIAMOND, 1 + rng.nextInt(3)),
			new ItemStack(Material.GOLDEN_APPLE, 1),
			new ItemStack(Material.ENCHANTED_BOOK, 1),
			new ItemStack(Material.EXPERIENCE_BOTTLE, 2 + rng.nextInt(4)),
			new ItemStack(Material.NAME_TAG, 1),
		};
		final ItemStack[] rare = {
			new ItemStack(Material.NETHERITE_SCRAP, 1),
			new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 1),
			new ItemStack(Material.TOTEM_OF_UNDYING, 1),
			new ItemStack(Material.NETHER_STAR, 1),
		};

		for (int i = 0; i < 2 + rng.nextInt(2); i++) {
			inv.addItem(Pick.oneOf(common).clone());
		}
		for (int i = 0; i < 1 + rng.nextInt(2); i++) {
			inv.addItem(Pick.oneOf(uncommon).clone());
		}
		addExtras(inv, rng, rare, owned);
	}

	private static void addExtras(final Inventory inv,
		final ThreadLocalRandom rng, final ItemStack[] rare,
		final Set<QuestRelic> owned) {

		if (rng.nextDouble() < RelicEffects.treasureRareChance(
			owned.contains(QuestRelic.PROSPECTORS_CHARM))) {
			inv.addItem(Pick.oneOf(rare).clone());
		}
		final QuestRelic jackpot = RelicRoll.roll(rng,
			RelicRoll.TREASURE_JACKPOT_CHANCE, owned);
		if (jackpot != null) {
			inv.addItem(RelicItems.create(jackpot));
		}
	}
}
