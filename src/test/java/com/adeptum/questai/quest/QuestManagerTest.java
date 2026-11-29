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
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

class QuestManagerTest {

	@Mock private JavaPlugin plugin;
	@Mock private Player player;
	@Mock private BossBar bossBar1;
	@Mock private BossBar bossBar2;
	@Mock private BossBar bossBar3;
	@Mock private BossBar bossBar4;
	@Mock private BukkitScheduler scheduler;
	@Mock private BukkitTask task;
	@Mock private QuestLogBook questLogBook;

	private MockedStatic<Bukkit> bukkitMock;
	private QuestManager questManager;
	private AutoCloseable mocks;
	/**
	 * A location holds its world only weakly: kept here, a mock world
	 * cannot be collected while a test still reads the places in it.
	 */
	private final List<World> worlds = new ArrayList<>();

	@BeforeEach
	void setUp() {
		mocks = MockitoAnnotations.openMocks(this);
		bukkitMock = mockStatic(Bukkit.class);

		final Logger logger = Logger.getLogger("test");
		when(plugin.getLogger()).thenReturn(logger);
		when(plugin.getName()).thenReturn("questai");

		// Return alternating boss bars for multiple quests
		bukkitMock.when(() -> Bukkit.createBossBar(
			anyString(), any(BarColor.class), any(BarStyle.class)
		)).thenReturn(bossBar1, bossBar2, bossBar3, bossBar4);

		bukkitMock.when(Bukkit::getScheduler).thenReturn(scheduler);
		when(scheduler.runTaskTimer(
			any(), any(Runnable.class), anyLong(), anyLong()
		)).thenReturn(task);

		final UUID playerId = UUID.randomUUID();
		when(player.getUniqueId()).thenReturn(playerId);
		when(player.getName()).thenReturn("TestPlayer");

		questManager = new QuestManager(plugin, questLogBook);
	}

	@AfterEach
	void tearDown() throws Exception {
		bukkitMock.close();
		mocks.close();
	}
	@Test
	void assignQuestCreatesProgressWithBossBars() {
		final Quest quest = createKillQuest(5, "ZOMBIE");

		questManager.assignQuest(player, quest);

		final List<QuestProgress> quests = questManager.getActiveQuests(player);
		assertEquals(1, quests.size());
		assertSame(quest, quests.get(0).getQuest());
		assertEquals(0, quests.get(0).getCurrent());
		verify(bossBar1).addPlayer(player);
		verify(bossBar2).addPlayer(player);
	}

	@Test
	void assignMultipleQuestsTracksAll() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));
		questManager.assignQuest(player, createKillQuest(3, "SKELETON"));

		final List<QuestProgress> quests = questManager.getActiveQuests(player);
		assertEquals(2, quests.size());
		assertEquals("ZOMBIE", quests.get(0).getQuest().getObjective().getTarget());
		assertEquals("SKELETON", quests.get(1).getQuest().getObjective().getTarget());
	}

	@Test
	void assignQuestFindNpcSetsMaxDistance() {
		final Quest quest = createDestinationQuest(QuestObjective.Type.FIND_NPC);
		final Location playerLoc = mock(Location.class);
		final Location destination = mock(Location.class);
		when(player.getLocation()).thenReturn(playerLoc);
		when(playerLoc.distance(destination)).thenReturn(500.0);
		quest.setDestination(destination);

		questManager.assignQuest(player, quest);

		assertEquals(500.0, questManager.getActiveQuests(player).get(0).getMaxDistance());
	}
	@Test
	void findQuestReturnsMatchingProgress() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));
		questManager.assignQuest(player, createKillQuest(3, "SKELETON"));

		final QuestProgress found = questManager.findQuest(
			player, QuestObjective.Type.KILL, "SKELETON");
		assertNotNull(found);
		assertEquals("SKELETON", found.getQuest().getObjective().getTarget());
	}

	@Test
	void findQuestReturnsNullWhenNoMatch() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));

		assertNull(questManager.findQuest(
			player, QuestObjective.Type.KILL, "CREEPER"));
	}

	@Test
	void findQuestByIdFindsOnlyThePlayersOwn() {
		final Quest skeleton = createKillQuest(3, "SKELETON");
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));
		questManager.assignQuest(player, skeleton);

		assertSame(skeleton,
			questManager.findQuest(player, skeleton.getId()).getQuest());
		assertNull(questManager.findQuest(player, UUID.randomUUID()));
		assertNull(questManager.findQuest(player, (UUID) null));
	}

	@Test
	void aQuestIsLiveOnlyWhileSomeoneHasItOn() {
		final Quest quest = createKillQuest(3, "SKELETON");
		questManager.assignQuest(player, quest);
		assertTrue(questManager.isLive(quest.getId()));

		questManager.abandonQuest(player, quest.getId());

		assertFalse(questManager.isLive(quest.getId()));
	}
	@Test
	void incrementProgressReturnsNullWhenNotComplete() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));

		final QuestProgress result = questManager.incrementProgress(
			player, QuestObjective.Type.KILL, "ZOMBIE", 1);

		assertNull(result);
		assertEquals(1, questManager.getActiveQuests(player).get(0).getCurrent());
	}

	@Test
	void incrementProgressReturnsProgressWhenComplete() {
		questManager.assignQuest(player, createKillQuest(3, "ZOMBIE"));

		questManager.incrementProgress(
			player, QuestObjective.Type.KILL, "ZOMBIE", 2);
		final QuestProgress result = questManager.incrementProgress(
			player, QuestObjective.Type.KILL, "ZOMBIE", 1);

		assertNotNull(result);
		assertEquals(3, result.getCurrent());
	}

	@Test
	void incrementProgressReturnsNullWhenNoMatchingQuest() {
		assertNull(questManager.incrementProgress(
			player, QuestObjective.Type.KILL, "ZOMBIE", 1));
	}

	@Test
	void incrementProgressOnlyAffectsMatchingQuest() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));
		questManager.assignQuest(player, createKillQuest(3, "SKELETON"));

		questManager.incrementProgress(
			player, QuestObjective.Type.KILL, "SKELETON", 2);

		final List<QuestProgress> quests = questManager.getActiveQuests(player);
		assertEquals(0, quests.get(0).getCurrent()); // ZOMBIE unchanged
		assertEquals(2, quests.get(1).getCurrent()); // SKELETON incremented
	}
	@Test
	void completeQuestRemovesSpecificQuest() {
		final Quest zombie = createKillQuest(5, "ZOMBIE");
		final Quest skeleton = createKillQuest(3, "SKELETON");
		questManager.assignQuest(player, zombie);
		questManager.assignQuest(player, skeleton);

		assertTrue(questManager.completeQuest(player, zombie));

		final List<QuestProgress> remaining = questManager.getActiveQuests(player);
		assertEquals(1, remaining.size());
		assertSame(skeleton, remaining.get(0).getQuest());
	}

	@Test
	void completeLastQuestRemovesPlayerEntry() {
		final Quest quest = createKillQuest(5, "ZOMBIE");
		questManager.assignQuest(player, quest);

		assertTrue(questManager.completeQuest(player, quest));
		assertFalse(questManager.hasActiveQuest(player));
		assertTrue(questManager.getActiveQuests(player).isEmpty());
	}

	@Test
	void completeQuestReturnsFalseWhenNoActiveQuest() {
		final Quest quest = createKillQuest(5, "ZOMBIE");
		assertFalse(questManager.completeQuest(player, quest));
	}
	@Test
	void abandonQuestRemovesThatQuest() {
		final Quest zombie = createKillQuest(5, "ZOMBIE");
		final Quest skeleton = createKillQuest(3, "SKELETON");
		questManager.assignQuest(player, zombie);
		questManager.assignQuest(player, skeleton);

		final Quest abandoned = questManager.abandonQuest(player, zombie.getId());
		assertSame(zombie, abandoned);

		final List<QuestProgress> remaining = questManager.getActiveQuests(player);
		assertEquals(1, remaining.size());
		assertSame(skeleton, remaining.get(0).getQuest());
	}

	@Test
	void abandonLastQuestCleansUpCompletely() {
		final Quest quest = createKillQuest(5, "ZOMBIE");
		questManager.assignQuest(player, quest);

		final Quest abandoned = questManager.abandonQuest(player, quest.getId());
		assertNotNull(abandoned);
		assertFalse(questManager.hasActiveQuest(player));
		verify(bossBar1).removePlayer(player);
		verify(bossBar2).removePlayer(player);
	}

	@Test
	void abandonQuestClearsItAndBreaksItsChain() {
		final QuestCleanup cleanup = mock(QuestCleanup.class);
		questManager.setQuestCleanup(cleanup);

		final Quest quest = createKillQuest(5, "ZOMBIE");
		questManager.assignQuest(player, quest);
		questManager.abandonQuest(player, quest.getId());

		verify(cleanup).clear(player, quest);
		verify(cleanup).breakChain(player, quest);
	}

	@Test
	void abandonAllQuestsClearsThemAndBreaksTheirChains() {
		final QuestCleanup cleanup = mock(QuestCleanup.class);
		questManager.setQuestCleanup(cleanup);
		final Quest quest = createKillQuest(5, "ZOMBIE");
		questManager.assignQuest(player, quest);

		questManager.abandonAllQuests(player);

		verify(cleanup).clear(player, quest);
		verify(cleanup).breakChain(player, quest);
	}

	@Test
	void leavingEndsEveryQuestButKeepsTheirChains() {
		final QuestCleanup cleanup = mock(QuestCleanup.class);
		questManager.setQuestCleanup(cleanup);
		final Quest quest = createKillQuest(5, "ZOMBIE");
		questManager.assignQuest(player, quest);

		questManager.leaveAllQuests(player);

		assertFalse(questManager.hasActiveQuest(player));
		verify(cleanup).clear(player, quest);
		verify(cleanup, never()).breakChain(any(), any());
	}

	@Test
	void abandonQuestReturnsNullForAQuestThePlayerIsNotOn() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));

		assertNull(questManager.abandonQuest(player, UUID.randomUUID()));
		assertTrue(questManager.hasActiveQuest(player));
	}
	@Test
	void abandonAllQuestsReturnsAllQuests() {
		final Quest zombie = createKillQuest(5, "ZOMBIE");
		final Quest skeleton = createKillQuest(3, "SKELETON");
		questManager.assignQuest(player, zombie);
		questManager.assignQuest(player, skeleton);

		final List<Quest> abandoned = questManager.abandonAllQuests(player);

		assertEquals(2, abandoned.size());
		assertFalse(questManager.hasActiveQuest(player));
	}

	@Test
	void abandonAllQuestsReturnsEmptyWhenNoQuests() {
		assertTrue(questManager.abandonAllQuests(player).isEmpty());
	}
	@Test
	void hasActiveQuestLifecycle() {
		assertFalse(questManager.hasActiveQuest(player));

		final Quest quest = createKillQuest(5, "ZOMBIE");
		questManager.assignQuest(player, quest);
		assertTrue(questManager.hasActiveQuest(player));

		questManager.completeQuest(player, quest);
		assertFalse(questManager.hasActiveQuest(player));
	}
	@Test
	void aGiverHasAnotherQuestReadyForTwoHoursAfterGivingOne() {
		final UUID villagerId = UUID.randomUUID();
		assertFalse(questManager.gaveQuestRecently(villagerId));

		questManager.noteQuestGiven(villagerId);
		assertTrue(questManager.gaveQuestRecently(villagerId));

		questManager.forgetQuestGiven(villagerId);
		assertFalse(questManager.gaveQuestRecently(villagerId));
	}

	@Test
	void cleanupAllQuestsClearsAllState() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));

		bukkitMock.when(() -> Bukkit.getPlayer(player.getUniqueId()))
			.thenReturn(player);

		questManager.cleanupAllQuests();

		assertFalse(questManager.hasActiveQuest(player));
		verify(bossBar1).removePlayer(player);
		verify(bossBar2).removePlayer(player);
	}

	@Test
	void cleanupAllQuestsClearsEachButKeepsTheirChains() {
		final QuestCleanup cleanup = mock(QuestCleanup.class);
		questManager.setQuestCleanup(cleanup);

		final Quest zombie = createKillQuest(5, "ZOMBIE");
		final Quest skeleton = createKillQuest(3, "SKELETON");
		questManager.assignQuest(player, zombie);
		questManager.assignQuest(player, skeleton);

		bukkitMock.when(() -> Bukkit.getPlayer(player.getUniqueId()))
			.thenReturn(player);

		questManager.cleanupAllQuests();

		verify(cleanup).clear(player, zombie);
		verify(cleanup).clear(player, skeleton);
		verify(cleanup, never()).breakChain(any(), any());
	}
	/** Assigns the quest and hands back its update task, as scheduled. */
	private Runnable assignAndCaptureUpdates(final Quest quest) {
		final ArgumentCaptor<Runnable> updates =
			ArgumentCaptor.forClass(Runnable.class);
		when(scheduler.runTaskTimer(any(), updates.capture(), anyLong(),
			anyLong())).thenReturn(task);
		questManager.assignQuest(player, quest);
		return updates.getValue();
	}

	private World world(final String name) {
		final World world = mock(World.class);
		when(world.getName()).thenReturn(name);
		worlds.add(world);
		return world;
	}

	@Test
	void aPlayerInAnotherWorldThanTheDestinationStillSeesTheTimeRunDown() {
		final World overworld = world("world");
		final Quest quest = createDestinationQuest(QuestObjective.Type.TREASURE);
		quest.setDestination(new Location(overworld, 900, 64, 900));
		when(player.getLocation()).thenReturn(new Location(overworld, 0, 64, 0));
		final Runnable updates = assignAndCaptureUpdates(quest);
		final Location nether = new Location(world("world_nether"), 0, 64, 0);
		when(player.getLocation()).thenReturn(nether);

		assertDoesNotThrow(updates::run);

		verify(bossBar2).setTitle(startsWith("Time Remaining: "));
		verify(bossBar1).setTitle("Destination is in another world");
	}

	@Test
	void aQuestRunOutExpiresWhileThePlayerIsInAnotherWorld() {
		final World overworld = world("world");
		final Quest quest = createDestinationQuest(QuestObjective.Type.TREASURE);
		quest.setDestination(new Location(overworld, 900, 64, 900));
		when(player.getLocation()).thenReturn(new Location(overworld, 0, 64, 0));
		final Runnable updates = assignAndCaptureUpdates(quest);
		questManager.getActiveQuests(player).get(0).setStartTime(
			System.currentTimeMillis() - QuestProgress.DURATION_MILLIS - 1000);
		final Location nether = new Location(world("world_nether"), 0, 64, 0);
		when(player.getLocation()).thenReturn(nether);

		updates.run();

		assertFalse(questManager.hasActiveQuest(player));
	}

	@Test
	void aWithdrawnQuestEndsWithoutTheCleanupOfAnAbandonedOne() {
		questManager.assignQuest(player, createKillQuest(5, "ZOMBIE"));
		final QuestCleanup cleanup = mock(QuestCleanup.class);
		questManager.setQuestCleanup(cleanup);
		final QuestProgress progress = questManager.getActiveQuests(player).get(0);

		assertTrue(questManager.withdrawQuest(player, progress));

		assertFalse(questManager.hasActiveQuest(player));
		verifyNoInteractions(cleanup);
		verify(bossBar1).removePlayer(player);
		assertFalse(questManager.withdrawQuest(player, progress));
	}

	/** Ending one quest can end another, such as a chain's next step. */
	@Test
	void aQuestEndedWhileAnotherExpiresIsNotExpiredToo() {
		final Quest first = createKillQuest(5, "ZOMBIE");
		final Quest second = createKillQuest(5, "SKELETON");
		final Runnable updates = assignAndCaptureUpdates(first);
		questManager.assignQuest(player, second);
		questManager.getActiveQuests(player).forEach(progress -> progress
			.setStartTime(System.currentTimeMillis()
				- QuestProgress.DURATION_MILLIS - 1000));
		final List<Quest> cleaned = new ArrayList<>();
		questManager.setQuestCleanup(new QuestCleanup() {
			@Override
			public void clear(final Player who, final Quest quest) {
				cleaned.add(quest);
				questManager.completeQuest(who, second);
			}

			@Override
			public void breakChain(final Player who, final Quest quest) {
				// No chain to break here
			}
		});

		updates.run();

		assertEquals(List.of(first), cleaned);
		verify(player, never()).sendMessage(contains("Kill SKELETON"));
	}

	private Quest createKillQuest(final int amount, final String target) {
		final QuestObjective objective = new QuestObjective();
		objective.setType(QuestObjective.Type.KILL);
		objective.setTarget(target);
		objective.setAmount(amount);

		final Quest quest = new Quest();
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quest.setTitle("Kill " + target);
		return quest;
	}

	private Quest createDestinationQuest(final QuestObjective.Type type) {
		final QuestObjective objective = new QuestObjective();
		objective.setType(type);
		objective.setTarget("NONE");
		objective.setAmount(1);

		final Quest quest = new Quest();
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quest.setTitle("Destination Quest");
		return quest;
	}
}
