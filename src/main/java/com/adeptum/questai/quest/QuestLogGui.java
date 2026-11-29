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
import com.adeptum.questai.resourcepack.ResourcePackManager;
import com.adeptum.questai.utility.GuiItems;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

/**
 * Factory for the quest log chest inventory GUI.
 * <p>
 * Layout (27-slot chest):
 * <pre>
 *   Row 0: [F][F][F][F][F][F][F][F][F]         filler
 *   Row 1: [F][Q1][Q2][Q3][Q4][Q5][Q6][Q7][F]  quest items (slots 10-16)
 *   Row 2: [F][A1][A2][A3][A4][A5][A6][A7][F]  abandon buttons (slots 19-25)
 * </pre>
 */
public final class QuestLogGui {

	public static final String TITLE = "\u00a76Quest Log";
	private static final int ROWS = 27;

	/** First quest info slot (row 1, column 1). */
	public static final int QUEST_START_SLOT = 10;
	/** First abandon button slot (row 2, column 1). */
	public static final int ABANDON_START_SLOT = 19;
	/** Maximum number of quests displayed at once. */
	public static final int MAX_DISPLAY = 7;

	private static final int[] BORDER_SLOTS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 17, 18, 26};

	private QuestLogGui() {
	}

	/**
	 * The quest whose abandon button the slot of this log is, or null for
	 * any other slot or window. The log keeps the quests it was opened
	 * with: one that ended while it was open is no neighbour's button.
	 */
	public static UUID questAt(final InventoryView view, final int slot) {
		final int index = slot - ABANDON_START_SLOT;
		return view.getTopInventory().getHolder() instanceof QuestLogHolder log
			&& index >= 0 && index < log.shown.size() ? log.shown.get(index) : null;
	}

	/**
	 * Returns true for inventories created by this factory, identified by
	 * their marker holder rather than by parsing the view title.
	 */
	public static boolean isQuestLogInventory(final InventoryView view) {
		final Inventory top = view.getTopInventory();
		return top != null && top.getHolder() instanceof QuestLogHolder;
	}

	/** Marker holder identifying quest log inventories. */
	private static final class QuestLogHolder implements InventoryHolder {
		private final List<UUID> shown;
		private Inventory inventory;

		private QuestLogHolder(final List<UUID> shown) {
			this.shown = shown;
		}

		@Override
		public Inventory getInventory() {
			return inventory;
		}
	}

	private static Inventory createBase(final List<UUID> shown) {
		final QuestLogHolder holder = new QuestLogHolder(shown);
		final Inventory inv = Bukkit.createInventory(holder, ROWS, TITLE);
		holder.inventory = inv;
		fillBorder(inv);
		return inv;
	}

	public static Inventory create(final List<QuestProgress> quests) {
		if (quests == null || quests.isEmpty()) {
			return createEmpty();
		}

		final List<QuestProgress> shown =
			quests.subList(0, Math.min(quests.size(), MAX_DISPLAY));
		final Inventory inv = createBase(shown.stream()
			.map(progress -> progress.getQuest().getId()).toList());
		for (int i = 0; i < shown.size(); i++) {
			final QuestProgress progress = shown.get(i);
			inv.setItem(QUEST_START_SLOT + i, questItem(progress));
			inv.setItem(ABANDON_START_SLOT + i, abandonButton());
		}
		return inv;
	}

	private static ItemStack questItem(final QuestProgress progress) {
		final Quest quest = progress.getQuest();
		final QuestObjective obj = quest.getObjective();

		final String progressLine = obj.getType().isCountable()
			? progress.getCurrent() + "/" + obj.getAmount()
			: "Follow your quest map";

		return GuiItems.item(materialForType(obj.getType()),
			"\u00a76" + quest.getTitle(),
			List.of(
				"\u00a77Objective: \u00a7f" + obj.describe(),
				"\u00a77Progress: \u00a7f" + progressLine,
				"\u00a77Reward: \u00a7a" + quest.getRewardAmount()
					+ " MCMMO XP in " + quest.getRewardTarget(),
				"",
				"\u00a77Time remaining: "
					+ QuestProgress.formatDuration(progress.getRemainingMillis(), false)
			));
	}

	private static Material materialForType(final QuestObjective.Type type) {
		return switch (type) {
			case KILL -> Material.IRON_SWORD;
			case COLLECT -> Material.CHEST;
			case TREASURE -> Material.FILLED_MAP;
			case FIND_NPC -> Material.COMPASS;
			case DELIVERY -> Material.BUNDLE;
			case ESCORT -> Material.LEAD;
		};
	}

	private static ItemStack abandonButton() {
		return GuiItems.item(Material.BARRIER, "\u00a7c\u00a7lAbandon Quest",
			List.of("\u00a77Click to abandon this quest"));
	}

	private static Inventory createEmpty() {
		final Inventory inv = createBase(List.of());
		inv.setItem(13, GuiItems.item(Material.PAPER, "\u00a77No active quests",
			List.of("\u00a77Talk to villagers to discover quests!"),
			ResourcePackManager.CMD));
		return inv;
	}

	private static void fillBorder(final Inventory inv) {
		final ItemStack filler = GuiItems.filler();
		for (final int slot : BORDER_SLOTS) {
			inv.setItem(slot, filler.clone());
		}
	}
}
