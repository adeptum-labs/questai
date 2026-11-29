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

/**
 * A single remembered interaction between a villager and a player. The
 * questTitle field is overloaded for some types: PARCEL_RECEIVED carries
 * the sender's name and DEFENDED_VILLAGE carries the attacker phrase.
 */
public record MemoryEvent(Type type, String questTitle, long at) {

	public enum Type {
		QUEST_ACCEPTED, QUEST_REJECTED, QUEST_COMPLETED, PARCEL_RECEIVED,
		DEFENDED_VILLAGE, CLAIMED_STAR, RAISED_WORKS, COMMISSION_FILLED,
		CARAVAN_ESCORTED
	}
}
