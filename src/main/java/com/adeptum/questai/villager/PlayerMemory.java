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

package com.adeptum.questai.villager;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * What a villager remembers about one specific player, both first-hand
 * events and hearsay heard from other villagers.
 */
@Getter
@Setter
public class PlayerMemory {
	private int conversations;
	private long lastSeen;
	private ChainState chain;
	private final List<MemoryEvent> events = new ArrayList<>();
	private final List<HearsayEvent> hearsay = new ArrayList<>();

	/**
	 * Forgets what is older than the cutoff: everything first-hand once the
	 * player has not been seen since, and each piece of hearsay whose deed
	 * was done before it.
	 *
	 * @return true when anything was forgotten
	 */
	public boolean forgetBefore(final long cutoff) {
		final boolean forgotHearsay =
			hearsay.removeIf(heard -> heard.at() < cutoff);
		if (lastSeen >= cutoff || !hasFirstHand()) {
			return forgotHearsay;
		}
		conversations = 0;
		lastSeen = 0;
		chain = null;
		events.clear();
		return true;
	}

	/** True when there is nothing left to remember about the player. */
	public boolean isEmpty() {
		return !hasFirstHand() && hearsay.isEmpty();
	}

	/** True while the villager remembers the player from meeting them. */
	public boolean hasFirstHand() {
		return lastSeen != 0 || conversations != 0 || chain != null
			|| !events.isEmpty();
	}
}
