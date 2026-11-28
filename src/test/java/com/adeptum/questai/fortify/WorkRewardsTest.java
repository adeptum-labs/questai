package com.adeptum.questai.fortify;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorkRewardsTest {

	@Test
	void theBellTowerBoostsQuestXpByAQuarter() {
		assertEquals(125, WorkRewards.bellBoost(100));
	}
}
