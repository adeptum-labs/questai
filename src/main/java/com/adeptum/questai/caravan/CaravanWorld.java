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

/**
 * What a caravan run can see of the world: who is alive, where the trader
 * and its escort are, and how to move, stop or raise an ambush. Kept as an
 * interface so a run can be driven in tests without a server.
 */
public interface CaravanWorld {

	boolean traderAlive();

	/** How many of the pack llamas are still with the trader. */
	int llamasAlive();

	/** Distance to the escort, infinite when it is offline or elsewhere. */
	double escortDistance();

	double traderX();

	double traderZ();

	/** How many of the ambush's fighters are still standing. */
	int ambushersAlive();

	/** Sends the trader walking to the given point. */
	void moveTo(double x, double z);

	/** Spurs the trader ahead to the given point. */
	void hop(double x, double z);

	/** Stops the trader where it is. */
	void halt();

	/** Raises the ambush the run has reached. */
	void spawnAmbush();
}
