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

package com.adeptum.questai.service;

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.QuestDestinations;
import com.adeptum.questai.utility.AiChat;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.EnumUtil;
import com.adeptum.questai.utility.SkillXp;
import com.adeptum.questai.villager.VillagerProfileStore;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.adeptum.questai.model.world.quest.QuestObjective.Type.COLLECT;
import static com.adeptum.questai.model.world.quest.QuestObjective.Type.DELIVERY;
import static com.adeptum.questai.model.world.quest.QuestObjective.Type.KILL;

/**
 * Stateless service that generates random quests and their AI descriptions.
 */
public class QuestGenerationService {

	private static final String[] MOBS = {"ZOMBIE", "SKELETON", "SPIDER", "CREEPER"};
	private static final String[] ITEMS = {"IRON_INGOT", "WHEAT", "CARROT", "BONE"};

	/** Types that can be generated without knowing a delivery recipient. */
	private static final QuestObjective.Type[] CONTEXT_FREE_TYPES = {
		QuestObjective.Type.TREASURE, QuestObjective.Type.FIND_NPC,
		QuestObjective.Type.KILL, QuestObjective.Type.COLLECT
	};
	private static final String MYSTERIOUS_DESCRIPTION =
		"A mysterious quest awaits...";

	private final JavaPlugin plugin;
	private final ChatClient chatClient;
	private final VillagerProfileStore profileStore;

	public QuestGenerationService(final JavaPlugin plugin, final ChatClient chatClient) {
		this(plugin, chatClient, null);
	}

	public QuestGenerationService(final JavaPlugin plugin,
		final ChatClient chatClient, final VillagerProfileStore profileStore) {

		this.plugin = plugin;
		this.chatClient = chatClient;
		this.profileStore = profileStore;
	}

	/**
	 * Generates a quest for the given villager. Delivery quests are only
	 * rolled when another known villager qualifies as recipient; otherwise
	 * this falls back to a context-free objective.
	 */
	public Quest generateQuest(final UUID giverUuid, final World world,
		final Location origin) {

		if (profileStore != null
			&& EnumUtil.random(QuestObjective.Type.class) == DELIVERY) {
			final Quest delivery = tryDeliveryQuest(giverUuid, world, origin);
			if (delivery != null) {
				return delivery;
			}
		}
		return buildQuest(generateRandomObjective(), giverUuid, world);
	}

	private Quest tryDeliveryQuest(final UUID giverUuid, final World world,
		final Location origin) {

		final DeliveryRecipientPicker.Candidate recipient =
			DeliveryRecipientPicker.pick(
				profileStore.deliveryCandidates(giverUuid, world.getUID()),
				profileStore.tieTargets(giverUuid),
				origin.getX(), origin.getZ());
		if (recipient == null) {
			return null;
		}
		final Location destination = recipient.location().toLocation();
		if (destination == null) {
			return null;
		}

		final QuestObjective objective = new QuestObjective();
		objective.setType(DELIVERY);
		objective.setTarget(recipient.name());
		objective.setAmount(1);

		final Quest quest = buildQuest(objective, giverUuid, world);
		quest.setDestination(destination);
		quest.setRecipientUuid(recipient.uuid());
		return quest;
	}

	public QuestObjective generateRandomObjective() {
		final QuestObjective objective = new QuestObjective();
		final QuestObjective.Type type = EnumUtil.random(CONTEXT_FREE_TYPES);
		objective.setType(type);

		if (type == KILL) {
			objective.setTarget(EnumUtil.random(MOBS));
			objective.setAmount(ThreadLocalRandom.current().nextInt(3, 51));
		} else if (type == COLLECT) {
			objective.setTarget(EnumUtil.random(ITEMS));
			objective.setAmount(ThreadLocalRandom.current().nextInt(3, 51));
		} else {
			objective.setTarget("NONE");
			objective.setAmount(1);
		}

		return objective;
	}

	public Quest buildQuest(final QuestObjective objective, final UUID npcUuid,
		final World world) {

		final String rewardSkill =
			SkillXp.randomRewardSkill(ThreadLocalRandom.current());
		final int rewardXP = ThreadLocalRandom.current().nextInt(50, 201);

		final Quest quest = new Quest();
		quest.setObjective(objective);
		quest.setRewardTarget(rewardSkill);
		quest.setRewardAmount(rewardXP);
		quest.setVillagerUuid(npcUuid);

		// Delivery destinations are the recipient's location, set by the caller
		if (objective.getType().needsDestination()
			&& objective.getType() != QuestObjective.Type.DELIVERY) {
			quest.setDestination(QuestDestinations.choose(world));
		}

		return quest;
	}

	/**
	 * Titles the quest from the model and runs {@code onDescribed}, or, when
	 * the model cannot, as a mysterious quest and runs {@code onFallback},
	 * either on the server thread.
	 */
	public void generateQuestDescription(final Quest quest,
		final Runnable onDescribed, final Runnable onFallback) {

		AiChat.askAsync(plugin, chatClient, "a quest description",
			quest.prompt(), response -> {
				final String[] parts = response.split("\n", 2);
				quest.setTitle(parts[0].trim());
				quest.setDescription(parts.length > 1
					? parts[1].trim() : MYSTERIOUS_DESCRIPTION);
				onDescribed.run();
			}, () -> {
				describeAsMysterious(quest);
				onFallback.run();
			});
	}

	/** Titles the quest as a mysterious one, without asking the model. */
	public static void describeAsMysterious(final Quest quest) {
		quest.setTitle("Mysterious Quest");
		quest.setDescription(MYSTERIOUS_DESCRIPTION);
	}
}
