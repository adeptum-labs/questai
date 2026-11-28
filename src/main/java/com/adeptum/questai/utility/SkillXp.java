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

import com.gmail.nossr50.api.ExperienceAPI;
import java.util.List;
import java.util.Random;
import org.bukkit.entity.Player;

/** Every reward in the plugin is mcMMO experience; this is the one door to it. */
public final class SkillXp {

	/** The skills quests, star fragments and village works pay out in. */
	public static final List<String> REWARD_SKILLS =
		List.of("MINING", "WOODCUTTING", "EXCAVATION", "FISHING");

	// mcMMO rejects any reason it cannot resolve to an XPGainReason
	private static final String REASON = "COMMAND";

	private SkillXp() {
	}

	public static String randomRewardSkill(final Random rng) {
		return REWARD_SKILLS.get(rng.nextInt(REWARD_SKILLS.size()));
	}

	public static void award(final Player player, final String skill,
		final int xp) {

		ExperienceAPI.addXP(player, skill, xp, REASON);
	}
}
