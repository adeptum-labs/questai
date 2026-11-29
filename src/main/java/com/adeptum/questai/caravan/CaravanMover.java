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

package com.adeptum.questai.caravan;

import org.bukkit.entity.Mob;

/**
 * How a caravan's trader gets about: walking somewhere, being spurred ahead
 * when it is stuck, and standing still. Kept apart so the walking can be
 * swapped for plain teleports where there is no pathfinder.
 */
public interface CaravanMover {

	/** Sends the mob walking to the ground at this column. */
	void moveTo(Mob mob, double x, double z);

	/**
	 * Puts the mob straight on the ground at this column, if that ground is
	 * loaded and has room for it.
	 *
	 * @return true when the mob was moved
	 */
	boolean hop(Mob mob, double x, double z);

	/** Stops the mob where it stands. */
	void halt(Mob mob);
}
