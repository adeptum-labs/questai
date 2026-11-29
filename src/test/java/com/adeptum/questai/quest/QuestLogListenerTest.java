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
import java.util.Arrays;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Item;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;

/** The quest log book opens the log, and letting it go ends every quest. */
class QuestLogListenerTest {

	private ServerMock server;
	private PluginMock plugin;
	private PlayerMock player;
	private QuestManager quests;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		server.addSimpleWorld("village");
		player = server.addPlayer();
		quests = new QuestManager(plugin);
		server.getPluginManager().registerEvents(new QuestLogListener(quests),
			plugin);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Quest takeOn(final String title) {
		final QuestObjective objective = new QuestObjective();
		objective.setType(QuestObjective.Type.KILL);
		objective.setTarget("ZOMBIE");
		objective.setAmount(3);
		final Quest quest = new Quest();
		quest.setTitle(title);
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quests.assignQuest(player, quest);
		return quest;
	}

	private ItemStack book() {
		return Arrays.stream(player.getInventory().getContents())
			.filter(quests.getQuestLogBook()::isQuestLogBook)
			.findFirst().orElseThrow();
	}

	private boolean isActive(final Quest quest) {
		return quests.findQuest(player, quest.getId()) != null;
	}

	@Test
	void theBookRightClickedOpensTheLog() {
		takeOn("Turnip Trouble");
		final PlayerInteractEvent use = new PlayerInteractEvent(player,
			Action.RIGHT_CLICK_AIR, book(), null, BlockFace.SELF, EquipmentSlot.HAND);

		server.getPluginManager().callEvent(use);

		assertTrue(use.isCancelled(), "the book is not read as a book");
		assertTrue(QuestLogGui.isQuestLogInventory(player.getOpenInventory()));
	}

	/** Any player can sign a book with the log's title. */
	@Test
	void aBookSignedWithTheLogsTitleIsNoLog() {
		final Quest quest = takeOn("Turnip Trouble");
		final ItemStack forged = new ItemStack(Material.WRITTEN_BOOK);
		final BookMeta meta = (BookMeta) forged.getItemMeta();
		meta.setTitle("Quest Log");
		forged.setItemMeta(meta);
		final Item dropped = player.getWorld().dropItem(player.getLocation(), forged);

		server.getPluginManager().callEvent(new PlayerDropItemEvent(player, dropped));

		assertTrue(isActive(quest));
	}

	@Test
	void theBookDroppedEndsEveryQuestAndIsGone() {
		final Quest first = takeOn("Turnip Trouble");
		final Quest second = takeOn("Beet Blight");
		final Item dropped = player.getWorld().dropItem(player.getLocation(), book());
		player.getInventory().remove(Material.WRITTEN_BOOK);

		server.getPluginManager().callEvent(new PlayerDropItemEvent(player, dropped));

		assertFalse(isActive(first));
		assertFalse(isActive(second));
		assertFalse(dropped.isValid());
	}

	@Test
	void anotherItemDroppedEndsNothing() {
		final Quest quest = takeOn("Turnip Trouble");
		final Item dropped = player.getWorld().dropItem(player.getLocation(),
			new ItemStack(Material.WRITTEN_BOOK));

		server.getPluginManager().callEvent(new PlayerDropItemEvent(player, dropped));

		assertTrue(isActive(quest));
	}

	@Test
	void dyingEndsEveryQuestAndLeavesNoBookBehind() {
		final Quest quest = takeOn("Turnip Trouble");

		player.setHealth(0);

		assertFalse(isActive(quest));
		assertTrue(player.getWorld().getEntitiesByClass(Item.class).stream()
			.noneMatch(item -> quests.getQuestLogBook()
				.isQuestLogBook(item.getItemStack())));
	}

	/** Cancels every event of the type, as a plugin with its own say would. */
	private <T extends Event & Cancellable> void cancelling(final Class<T> type) {
		server.getPluginManager().registerEvent(type, new Listener() { },
			EventPriority.LOW, (listener, event) -> {
				if (type.isInstance(event)) {
					type.cast(event).setCancelled(true);
				}
			}, plugin);
	}

	@Test
	void aDeathAnotherPluginCancelledEndsNothing() {
		final Quest quest = takeOn("Turnip Trouble");
		cancelling(PlayerDeathEvent.class);

		player.setHealth(0);

		assertTrue(isActive(quest));
	}

	@Test
	void aDropAnotherPluginCancelledEndsNothing() {
		final Quest quest = takeOn("Turnip Trouble");
		final Item dropped = player.getWorld().dropItem(player.getLocation(), book());
		cancelling(PlayerDropItemEvent.class);

		server.getPluginManager().callEvent(new PlayerDropItemEvent(player, dropped));

		assertTrue(isActive(quest));
	}

	private void clickLog(final int slot) {
		server.getPluginManager().callEvent(new InventoryClickEvent(
			player.getOpenInventory(), InventoryType.SlotType.CONTAINER, slot,
			ClickType.LEFT, InventoryAction.PICKUP_ALL));
	}

	@Test
	void anAbandonButtonAbandonsTheQuestAboveIt() {
		final Quest first = takeOn("Turnip Trouble");
		final Quest second = takeOn("Beet Blight");
		player.openInventory(QuestLogGui.create(quests.getActiveQuests(player)));

		clickLog(QuestLogGui.ABANDON_START_SLOT + 1);

		assertTrue(isActive(first));
		assertFalse(isActive(second));
		assertTrue(QuestLogGui.isQuestLogInventory(player.getOpenInventory()),
			"the log shows what is left");
	}

	/** Such as one expired or completed meanwhile. */
	@Test
	void aQuestEndedWhileTheLogWasOpenLeavesItsNeighbourAlone() {
		final Quest first = takeOn("Turnip Trouble");
		final Quest second = takeOn("Beet Blight");
		player.openInventory(QuestLogGui.create(quests.getActiveQuests(player)));
		quests.completeQuest(player, first);

		clickLog(QuestLogGui.ABANDON_START_SLOT);

		assertTrue(isActive(second));
	}

	@Test
	void theLastQuestAbandonedClosesTheLog() {
		takeOn("Turnip Trouble");
		player.openInventory(QuestLogGui.create(quests.getActiveQuests(player)));

		clickLog(QuestLogGui.ABANDON_START_SLOT);

		assertFalse(quests.hasActiveQuest(player));
		assertEquals(InventoryType.CRAFTING, player.getOpenInventory().getType());
	}

	@Test
	void aClickOnAQuestInTheLogAbandonsNothing() {
		final Quest quest = takeOn("Turnip Trouble");
		player.openInventory(QuestLogGui.create(quests.getActiveQuests(player)));

		clickLog(QuestLogGui.QUEST_START_SLOT);

		assertTrue(isActive(quest));
	}
}
