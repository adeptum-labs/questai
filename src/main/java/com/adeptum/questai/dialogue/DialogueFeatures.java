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

package com.adeptum.questai.dialogue;

import com.adeptum.questai.craft.CommissionDesk;
import com.adeptum.questai.craft.CommissionOrders;
import com.adeptum.questai.fortify.VillageWork;
import com.adeptum.questai.fortify.VillageWorksStore;
import com.adeptum.questai.village.VillageRegistry;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import org.bukkit.entity.Player;

/**
 * The village features a villager may bring up in the dialogue, each null
 * while its feature is turned off, which keeps its entry off the screen.
 * The player and the village row id are what every handler is called with.
 */
public record DialogueFeatures(Works works, Stones stones,
	Commissions commissions) {

	/** No feature on: the dialogue offers chat, quests and trade only. */
	public static final DialogueFeatures NONE =
		new DialogueFeatures(null, null, null);

	/**
	 * The village works asking for materials.
	 *
	 * @param buildable which tiers can be built, and so may be asked for
	 */
	public record Works(VillageWorksStore store,
		Predicate<VillageWork> buildable, BiConsumer<Player, String> donate) {
	}

	/**
	 * The teleport stone a fully fortified village hands over.
	 *
	 * @param issued whether a village's stone is already out in the world
	 */
	public record Stones(VillageRegistry registry, Predicate<String> issued,
		BiConsumer<Player, String> claim) {
	}

	/** The craftsman's commissions: ordering a piece and collecting it. */
	public record Commissions(CommissionDesk desk, CommissionOrders order,
		BiConsumer<Player, String> collect) {
	}
}
