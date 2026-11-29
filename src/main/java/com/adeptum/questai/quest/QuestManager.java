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
import com.adeptum.questai.model.world.quest.QuestObjective;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Manages active quests, when each giver last gave one, boss bars, quest
 * log book, and scheduled progress tasks. Supports multiple concurrent
 * quests per player.
 */
public class QuestManager {
	/** The most quests a player has on at once. */
	public static final int MAX_ACTIVE_QUESTS = 3;
	private static final long QUEST_GIVEN_MILLIS = 2L * 60 * 60 * 1000;

	private final Map<UUID, List<QuestProgress>> playerQuests = new ConcurrentHashMap<>();
	private final Map<UUID, Long> questsGivenAt = new ConcurrentHashMap<>();
	private final Map<UUID, BukkitTask> questTasks = new ConcurrentHashMap<>();

	private final JavaPlugin plugin;
	private final Logger logger;
	private final QuestLogBook questLogBook;

	private QuestCleanup questCleanup;

	public QuestManager(final JavaPlugin plugin) {
		this(plugin, new QuestLogBook());
	}

	QuestManager(final JavaPlugin plugin, final QuestLogBook questLogBook) {
		this.plugin = plugin;
		this.logger = plugin.getLogger();
		this.questLogBook = questLogBook;
	}

	public void setQuestCleanup(final QuestCleanup questCleanup) {
		this.questCleanup = questCleanup;
	}

	public QuestLogBook getQuestLogBook() {
		return questLogBook;
	}
	/**
	 * Assigns a quest to a player, initialises BossBars, and ensures the
	 * player has a quest log book.
	 */
	public void assignQuest(final Player player, final Quest quest) {
		logger.info("[QuestManager] assignQuest() -> Assigning quest '"
			+ quest.getTitle() + "' to player: " + player.getName());

		final QuestProgress progress = new QuestProgress(quest);

		if (quest.getObjective().getType().needsDestination()) {
			final Location playerLocation = player.getLocation();
			final Location destination = quest.getDestination();
			progress.setMaxDistance(playerLocation.distance(destination));
		}

		final BossBar objectiveBar = Bukkit.createBossBar(
			"Objective Progress", BarColor.BLUE, BarStyle.SOLID);
		progress.setObjectiveBossBar(objectiveBar);
		objectiveBar.addPlayer(player);

		final BossBar timerBar = Bukkit.createBossBar(
			"Time Remaining", BarColor.RED, BarStyle.SOLID);
		progress.setTimerBossBar(timerBar);
		timerBar.addPlayer(player);

		playerQuests.computeIfAbsent(player.getUniqueId(),
			k -> new CopyOnWriteArrayList<>()).add(progress);

		questLogBook.ensure(player);
		startTaskIfNeeded(player);
	}

	private void startTaskIfNeeded(final Player player) {
		final UUID playerId = player.getUniqueId();
		if (questTasks.containsKey(playerId)) {
			return;
		}

		final BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin,
			() -> updateAllQuests(player), 20L, 20L);
		questTasks.put(playerId, task);
	}

	/**
	 * Returns all active quests for a player (unmodifiable view).
	 */
	public List<QuestProgress> getActiveQuests(final Player player) {
		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		return quests == null ? List.of() : Collections.unmodifiableList(quests);
	}

	/** Whether the player may take another quest on. */
	public boolean hasRoomForQuest(final Player player) {
		return getActiveQuests(player).size() < MAX_ACTIVE_QUESTS;
	}

	public boolean hasActiveQuest(final Player player) {
		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		return quests != null && !quests.isEmpty();
	}

	/**
	 * Finds the first quest matching the given objective type and target.
	 */
	public QuestProgress findQuest(final Player player,
		final QuestObjective.Type type, final String target) {

		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		if (quests == null) {
			return null;
		}

		for (final QuestProgress p : quests) {
			final QuestObjective obj = p.getQuest().getObjective();
			if (obj.getType() == type && obj.getTarget().equalsIgnoreCase(target)) {
				return p;
			}
		}
		return null;
	}

	/** The player's active quest with this id, or null; null for no id. */
	public QuestProgress findQuest(final Player player, final UUID questId) {
		return getActiveQuests(player).stream()
			.filter(p -> p.getQuest().getId().equals(questId))
			.findFirst().orElse(null);
	}

	/** True while any player still has the quest with this id on. */
	public boolean isLive(final UUID questId) {
		return playerQuests.values().stream().flatMap(List::stream)
			.anyMatch(p -> p.getQuest().getId().equals(questId));
	}

	/**
	 * Abandons a specific quest by index. Cleans up boss bars and
	 * spawned quest entities. Removes the quest log book if no quests remain.
	 *
	 * @return the abandoned quest, or null if index is invalid
	 */
	public Quest abandonQuest(final Player player, final int questIndex) {
		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		if (quests == null || questIndex < 0 || questIndex >= quests.size()) {
			return null;
		}

		final QuestProgress progress = quests.remove(questIndex);
		final Quest quest = progress.getQuest();
		removeBossBars(player, progress);
		giveUp(player, quest);

		logger.info("[QuestManager] abandonQuest() -> Player "
			+ player.getName() + " abandoned quest: " + quest.getTitle());

		removePlayerIfEmpty(player, quests);
		return quest;
	}

	/**
	 * Drops all per-player quest bookkeeping once the player's quest list
	 * is empty: the quest map entry, the update task and the log book.
	 */
	private void removePlayerIfEmpty(final Player player,
		final List<QuestProgress> quests) {

		if (quests.isEmpty()) {
			playerQuests.remove(player.getUniqueId());
			cancelQuestTask(player);
			questLogBook.remove(player);
		}
	}

	/**
	 * Ends a quest that failed through no fault of the player's, without
	 * the cleanup an abandoned one gets, so a chain it is a step of stands.
	 *
	 * @return true if the quest was still active and is now ended
	 */
	public boolean withdrawQuest(final Player player,
		final QuestProgress progress) {

		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		if (quests == null || !quests.remove(progress)) {
			return false;
		}
		removeBossBars(player, progress);
		logger.info("[QuestManager] withdrawQuest() -> Player "
			+ player.getName() + " lost quest: " + progress.getQuest().getTitle());
		removePlayerIfEmpty(player, quests);
		return true;
	}

	/**
	 * Abandons all active quests for a player: the quest log book was
	 * dropped, or its player died. Each is cleaned up, and a chain it is a
	 * step of ends.
	 *
	 * @return list of abandoned quests
	 */
	public List<Quest> abandonAllQuests(final Player player) {
		final List<Quest> abandoned = endAllQuests(player);
		if (!abandoned.isEmpty()) {
			abandoned.forEach(quest -> breakChain(player, quest));
			logger.info("[QuestManager] abandonAllQuests() -> Player "
				+ player.getName() + " abandoned " + abandoned.size() + " quest(s).");
		}
		return abandoned;
	}

	/**
	 * Ends every quest of a player leaving the server. Each is cleaned up
	 * like an abandoned one, but leaving is no fault of the player's, so a
	 * chain it is a step of stands.
	 */
	public void leaveAllQuests(final Player player) {
		endAllQuests(player);
	}

	private List<Quest> endAllQuests(final Player player) {
		final List<QuestProgress> quests = playerQuests.remove(player.getUniqueId());
		if (quests == null || quests.isEmpty()) {
			return List.of();
		}

		final List<Quest> ended = new ArrayList<>();
		for (final QuestProgress progress : quests) {
			removeBossBars(player, progress);
			clear(player, progress.getQuest());
			ended.add(progress.getQuest());
		}
		cancelQuestTask(player);
		return ended;
	}

	/** Clears up after a quest the player gave up, and ends its chain. */
	private void giveUp(final Player player, final Quest quest) {
		clear(player, quest);
		breakChain(player, quest);
	}

	private void clear(final Player player, final Quest quest) {
		if (questCleanup != null) {
			questCleanup.clear(player, quest);
		}
	}

	private void breakChain(final Player player, final Quest quest) {
		if (questCleanup != null) {
			questCleanup.breakChain(player, quest);
		}
	}

	/**
	 * Completes a specific quest, removing it from the player's active list.
	 * Removes the quest log book if no quests remain.
	 */
	public boolean completeQuest(final Player player, final Quest quest) {
		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		if (quests == null) {
			return false;
		}

		final boolean removed = quests.removeIf(
			p -> p.getQuest() == quest);
		if (!removed) {
			return false;
		}

		logger.info("[QuestManager] completeQuest() -> Player "
			+ player.getName() + " completed quest: " + quest.getTitle());

		removePlayerIfEmpty(player, quests);
		return true;
	}

	/**
	 * Increments quest progress for the first matching KILL or COLLECT quest.
	 *
	 * @return the QuestProgress if the quest is now complete, null otherwise
	 */
	public QuestProgress incrementProgress(final Player player,
		final QuestObjective.Type type, final String target, final int amount) {

		final QuestProgress progress = findQuest(player, type, target);
		if (progress == null) {
			return null;
		}

		final QuestObjective objective = progress.getQuest().getObjective();
		progress.setCurrent(progress.getCurrent() + amount);
		logger.info("[QuestManager] Player " + player.getName()
			+ " progress updated: " + progress.getCurrent()
			+ "/" + objective.getAmount());

		return progress.getCurrent() >= objective.getAmount() ? progress : null;
	}
	private void updateAllQuests(final Player player) {
		final List<QuestProgress> quests = playerQuests.get(player.getUniqueId());
		if (quests == null || quests.isEmpty()) {
			cancelQuestTask(player);
			return;
		}

		final List<QuestProgress> expired = new ArrayList<>();

		for (final QuestProgress progress : quests) {
			final long remaining = progress.getRemainingMillis();

			if (remaining <= 0) {
				expired.add(progress);
				continue;
			}

			updateBars(player, progress, remaining);
		}

		for (final QuestProgress progress : expired) {
			// Ending one quest may have ended another meanwhile
			if (!quests.remove(progress)) {
				continue;
			}
			final Quest quest = progress.getQuest();
			player.sendMessage("§cYour quest '"
				+ quest.getTitle() + "' has expired.");
			removeBossBars(player, progress);
			giveUp(player, quest);
		}
		if (!expired.isEmpty()) {
			removePlayerIfEmpty(player, quests);
		}
	}

	/** Brings both boss bars of a quest up to date. */
	private void updateBars(final Player player, final QuestProgress progress,
		final long remaining) {

		final double timerPercent =
			Math.max(remaining / (double) QuestProgress.DURATION_MILLIS, 0);
		final String timerTitle = "Time Remaining: "
			+ QuestProgress.formatDuration(remaining, true);

		final Quest quest = progress.getQuest();
		final double objectivePercent;
		final String objectiveTitle;

		final QuestObjective objective = quest.getObjective();
		final Location dest = quest.getDestination();
		final Location here = player.getLocation();
		if (!objective.getType().needsDestination()) {
			final int current = progress.getCurrent();
			objectivePercent = clamp((double) current / objective.getAmount());
			objectiveTitle = "Objective Progress: " + current + "/"
				+ objective.getAmount();
		} else if (here.getWorld() == dest.getWorld()) {
			final double distance = here.distance(dest);
			objectivePercent = clamp(1.0 - distance / progress.getMaxDistance());
			objectiveTitle = "Distance to Destination: "
				+ String.format("%.2f", distance) + " blocks";
		} else {
			objectivePercent = 0;
			objectiveTitle = "Destination is in another world";
		}

		final BossBar timerBar = progress.getTimerBossBar();
		if (timerBar != null) {
			timerBar.setProgress(timerPercent);
			timerBar.setTitle(timerTitle);
		}
		final BossBar objectiveBar = progress.getObjectiveBossBar();
		if (objectiveBar != null) {
			objectiveBar.setProgress(objectivePercent);
			objectiveBar.setTitle(objectiveTitle);
		}
	}

	private static double clamp(final double value) {
		return Math.min(Math.max(value, 0.0), 1.0);
	}

	public void removeBossBars(final Player player, final QuestProgress progress) {
		if (progress.getObjectiveBossBar() != null) {
			progress.getObjectiveBossBar().removePlayer(player);
		}
		if (progress.getTimerBossBar() != null) {
			progress.getTimerBossBar().removePlayer(player);
		}
	}

	private void cancelQuestTask(final Player player) {
		final UUID playerId = player.getUniqueId();
		final BukkitTask task = questTasks.remove(playerId);
		if (task != null) {
			task.cancel();
		}
	}
	public void noteQuestGiven(final UUID villagerId) {
		questsGivenAt.put(villagerId, System.currentTimeMillis());
	}

	public void forgetQuestGiven(final UUID villagerId) {
		questsGivenAt.remove(villagerId);
	}

	/**
	 * True while a quest the villager gave out is under two hours old; the
	 * villager has another ready meanwhile. An older one is forgotten.
	 */
	public boolean gaveQuestRecently(final UUID villagerId) {
		final Long givenAt = questsGivenAt.get(villagerId);
		if (givenAt != null
			&& System.currentTimeMillis() - givenAt <= QUEST_GIVEN_MILLIS) {
			return true;
		}
		questsGivenAt.remove(villagerId);
		return false;
	}

	/**
	 * Cleans up all active quests, BossBars, and scheduled tasks for all
	 * players as the server stops, so spawned blocks and entities are
	 * removed. A stop is no fault of the players', so their chains stand.
	 */
	public void cleanupAllQuests() {
		for (final var entry : new HashMap<>(playerQuests).entrySet()) {
			final Player player = Bukkit.getPlayer(entry.getKey());
			if (player != null) {
				for (final QuestProgress progress : entry.getValue()) {
					removeBossBars(player, progress);
					clear(player, progress.getQuest());
				}
				cancelQuestTask(player);
				questLogBook.remove(player);
			}
		}
		playerQuests.clear();
		questTasks.clear();
		questsGivenAt.clear();
	}
}
