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

import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.villager.VillagerProfileStore;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The quest side's parts, built and wired together once: shared by the
 * dialogue that hands quests out and the listeners that see them through.
 */
public record QuestSystem(QuestManager manager, PlacedEntityStore placed,
	QuestStaging staging, QuestRewards rewards) {

	public static QuestSystem create(final JavaPlugin plugin,
		final VillagerProfileStore profileStore, final Standings standings,
		final VillageEventManager eventManager,
		final VillageFortification fortification) {

		final QuestManager manager = new QuestManager(plugin);
		final PlacedEntityStore placed = new PlacedEntityStore(plugin);
		final QuestStaging staging =
			new QuestStaging(plugin, manager, placed, profileStore);
		manager.setQuestCleanup(staging::clear);
		return new QuestSystem(manager, placed, staging, new QuestRewards(
			plugin.getLogger(), manager, profileStore, standings, eventManager,
			fortification));
	}
}
