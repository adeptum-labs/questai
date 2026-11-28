package com.adeptum.questai.fortify;

/** What a finished project goes on lending the village's quests. */
public final class WorkRewards {

	private WorkRewards() {
	}

	/** Quests completed under a finished bell tower ring a little richer. */
	public static int bellBoost(final int xp) {
		return xp * 5 / 4;
	}
}
