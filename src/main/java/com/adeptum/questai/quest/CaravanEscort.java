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
import org.bukkit.entity.Player;

/** What sets an escort quest's caravan on the road and takes it off. */
public interface CaravanEscort {

	/** Escorts that never set out: for a server without caravans. */
	CaravanEscort NONE = new CaravanEscort() {
		@Override
		public void start(final Player player, final Quest quest) {
			// No caravan to send
		}

		@Override
		public void end(final Player player, final Quest quest) {
			// No caravan to call back
		}
	};

	/** Sends the caravan of an escort quest just taken on to its escort. */
	void start(Player player, Quest quest);

	/** Calls the caravan of an escort quest ended unfinished off the road. */
	void end(Player player, Quest quest);
}
