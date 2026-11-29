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

package com.adeptum.questai.dialogue;

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.service.QuestGenerationService;
import java.util.function.BiConsumer;
import org.bukkit.entity.Player;

/**
 * What a villager hands quests out with.
 *
 * @param manager the quests each player is on
 * @param generator what writes a new quest and its description
 * @param onAccepted what a quest taken on sets going in the world
 */
public record QuestGiving(QuestManager manager, QuestGenerationService generator,
	BiConsumer<Player, Quest> onAccepted) {
}
