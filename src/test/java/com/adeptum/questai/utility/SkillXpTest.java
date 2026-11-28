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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import com.gmail.nossr50.api.ExperienceAPI;
import com.gmail.nossr50.datatypes.experience.XPGainReason;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class SkillXpTest {

	@Test
	void rewardSkillsCannotBeChanged() {
		assertThrows(UnsupportedOperationException.class,
			() -> SkillXp.REWARD_SKILLS.add("ARCHERY"));
	}

	@Test
	void randomSkillsCoverTheWholePool() {
		final Set<String> seen = new HashSet<>();
		final Random rng = new Random(42);
		for (int i = 0; i < 200; i++) {
			seen.add(SkillXp.randomRewardSkill(rng));
		}
		assertEquals(Set.copyOf(SkillXp.REWARD_SKILLS), seen);
	}

	@Test
	void awardPassesAReasonMcMmoAccepts() {
		final Player player = mock(Player.class);
		try (var api = mockStatic(ExperienceAPI.class)) {
			SkillXp.award(player, "MINING", 120);

			api.verify(() -> ExperienceAPI.addXP(player, "MINING", 120,
				XPGainReason.COMMAND.name()));
		}
	}
}
