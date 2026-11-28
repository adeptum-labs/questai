package com.adeptum.questai.fortify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class WorkRewardsTest {

	@Test
	void gearNeverRollsWhenTheDrawMisses() {
		final Random always = new Random() {
			@Override
			public double nextDouble() {
				return 0.99;
			}
		};
		assertNull(WorkRewards.rollGear(always, VillageWork.WATCHTOWER));
	}

	@Test
	void gearRollsWhenTheDrawHits() {
		final Random never = new Random(7) {
			@Override
			public double nextDouble() {
				return 0.0;
			}
		};
		final var roll = WorkRewards.rollGear(never, VillageWork.BELL_TOWER);
		assertNotNull(roll);
		assertNotNull(roll.item());
		assertTrue(roll.enchants().size() >= 1);
	}

	@Test
	void theBellTowerBoostsQuestXpByAQuarter() {
		assertEquals(125, WorkRewards.bellBoost(100));
	}
}
