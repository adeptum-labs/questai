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

import com.adeptum.questai.model.world.quest.Quest;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.boss.BossBar;

/**
 * A player's progress on a quest; mutable, and equal only to itself.
 */
@Getter
@Setter
public class QuestProgress {

	/** Total lifetime of a quest before it expires. */
	public static final long DURATION_MILLIS = 6L * 60 * 60 * 1000;

	private Quest quest;
	private int current;
	/**
	 * How many of a collect quest's items the player gathered while on it,
	 * less what other quests for the item took on being handed in.
	 */
	private int gathered;
	private long startTime;
	private BossBar objectiveBossBar;
	private BossBar timerBossBar;
	private double maxDistance;

	public QuestProgress(Quest quest) {
		this.quest = quest;
		this.current = 0;
		this.startTime = System.currentTimeMillis();
	}

	/** A span as hours and minutes, and its seconds when they count: 01h 05m 09s. */
	public static String formatDuration(final long millis, final boolean withSeconds) {
		final long seconds = millis / 1000;
		final String hoursMinutes =
			"%02dh %02dm".formatted(seconds / 3600, seconds % 3600 / 60);
		return withSeconds ? hoursMinutes + " %02ds".formatted(seconds % 60)
			: hoursMinutes;
	}

	/** Milliseconds until this quest expires, never negative. */
	public long getRemainingMillis() {
		return Math.max(DURATION_MILLIS - (System.currentTimeMillis() - startTime), 0);
	}
}
