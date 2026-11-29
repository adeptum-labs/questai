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

import static com.adeptum.questai.model.world.quest.QuestObjective.Type.COLLECT;

import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.utility.Keys;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Counts towards a collect quest only what its player gathers while on
 * it: picked up off the ground, crafted, smelted or traded for. What comes
 * out of a chest or any other store, or was thrown down by a player, was
 * had already, so a stock set aside before or between quests pays none.
 * A quest gathered in full is handed in once its player holds that many,
 * and waits while they hold fewer, having used some up. Every quest for an
 * item counts each gathering, and one handed in takes what it took from
 * what the others gathered, so two quests for one item want two stocks.
 */
public class CollectCounter {

	private static final NamespacedKey SPILLED = Keys.of("spilled");
	private static final int SPILL_RADIUS = 8;

	private final JavaPlugin plugin;
	private final QuestManager questManager;
	private final QuestRewards rewards;
	private final List<ExpectedSpill> spills = new ArrayList<>();

	public CollectCounter(final JavaPlugin plugin,
		final QuestManager questManager, final QuestRewards rewards) {

		this.plugin = plugin;
		this.questManager = questManager;
		this.rewards = rewards;
	}

	/**
	 * Marks an item a dying player, mob or armour stand, an exploding or
	 * broken chest or other store, a dispenser or dropper, a destroyed
	 * storage minecart or a broken or knocked-out item frame let go: it
	 * was had, not gathered.
	 */
	public static void markSpilled(final Item item) {
		item.getPersistentDataContainer()
			.set(SPILLED, PersistentDataType.BOOLEAN, true);
	}

	/**
	 * True when the item was had already: a player threw it, or a dying
	 * player, mob or armour stand, an explosion, a dispenser, a storage
	 * minecart or an item frame let it go.
	 */
	public static boolean wasHad(final Item item) {
		return item.getThrower() != null
			|| item.getPersistentDataContainer().has(SPILLED);
	}

	/** Something let go of at a place, as it will spawn there this tick. */
	private record ExpectedSpill(Location where, ItemStack stack) {

		private boolean matches(final Location there, final ItemStack spawned) {
			return where.getWorld() == there.getWorld()
				&& where.distanceSquared(there) <= SPILL_RADIUS * SPILL_RADIUS
				&& stack.getAmount() == spawned.getAmount()
				&& stack.isSimilar(spawned);
		}
	}

	/**
	 * Expects these items to be let go at a place within the tick, so the
	 * items that spawn there are known to have been had, not gathered.
	 * What does not spawn within the tick was not spilled, so the
	 * expectation lapses.
	 */
	public void expectSpill(final Location where,
		final Collection<ItemStack> items) {

		final Location spot = where.clone();
		final List<ExpectedSpill> batch = items.stream()
			.filter(Objects::nonNull).filter(item -> !item.isEmpty())
			.map(item -> new ExpectedSpill(spot, item.clone())).toList();
		if (batch.isEmpty()) {
			return;
		}
		spills.addAll(batch);
		Bukkit.getScheduler().runTask(plugin, () -> spills.removeAll(batch));
	}

	/**
	 * Takes the expectation this spawned item answers, if any: one let go
	 * within eight blocks and as the same stack.
	 *
	 * @return true when the item was expected, so it was had already
	 */
	public boolean claimSpill(final Item item) {
		if (spills.isEmpty()) {
			return false;
		}
		final ItemStack spawned = item.getItemStack();
		final Iterator<ExpectedSpill> expected = spills.iterator();
		while (expected.hasNext()) {
			if (expected.next().matches(item.getLocation(), spawned)) {
				expected.remove();
				return true;
			}
		}
		return false;
	}

	/**
	 * Counts what was gathered once it is in the inventory, a tick on: a
	 * pickup is announced before the items arrive.
	 */
	public void gathered(final Player player, final Material material,
		final int amount) {

		if (amount > 0 && !collecting(player, material).isEmpty()) {
			Bukkit.getScheduler().runTask(plugin,
				() -> credit(player, material, amount));
		}
	}

	/**
	 * Counts what a result slot or a trade brings in, at most what it can
	 * make. Measured a tick on, as the server moves it into the inventory
	 * or onto the cursor only after the click or trade is announced, and a
	 * shift click makes as many as fit. The top inventory counts too, but
	 * not the clicked result slot: what leaves a crafting grid, furnace or
	 * station in the same click was had, so it nets nothing. A null top
	 * counts only the player's inventory and cursor.
	 */
	public void measure(final Player player, final Material material,
		final int most, final Inventory top, final int resultSlot) {

		if (most <= 0 || collecting(player, material).isEmpty()) {
			return;
		}
		final int before = carried(player, material, top, resultSlot);
		Bukkit.getScheduler().runTask(plugin, () -> credit(player, material,
			Math.clamp(carried(player, material, top, resultSlot) - before, 0,
				most)));
	}

	/**
	 * Hands in the quests gathered in full once what a shut window held
	 * is back in the inventory, a tick on: the cursor's and the crafting
	 * grid's items return only after the close is announced.
	 */
	public void recheck(final Player player) {
		if (!collectedMaterials(player).isEmpty()) {
			Bukkit.getScheduler().runTask(plugin, () -> collectedMaterials(player)
				.forEach(material -> settle(player, material)));
		}
	}

	private static int carried(final Player player, final Material material,
		final Inventory top, final int resultSlot) {

		final ItemStack cursor = player.getItemOnCursor();
		int count = Inventories.count(player, material)
			+ (cursor.getType() == material ? cursor.getAmount() : 0);
		if (top == null) {
			return count;
		}
		for (int slot = 0; slot < top.getSize(); slot++) {
			final ItemStack item = top.getItem(slot);
			if (slot != resultSlot && item != null
				&& item.getType() == material) {
				count += item.getAmount();
			}
		}
		return count;
	}

	private void credit(final Player player, final Material material,
		final int amount) {

		if (amount == 0) {
			return;
		}
		for (final QuestProgress progress : collecting(player, material)) {
			progress.setGathered(progress.getGathered() + amount);
		}
		settle(player, material);
	}

	private void settle(final Player player, final Material material) {
		for (final QuestProgress progress : collecting(player, material)) {
			final QuestObjective objective = progress.getQuest().getObjective();
			final int amount = objective.getAmount();
			if (progress.getGathered() >= amount
				&& Inventories.count(player, material) >= amount) {
				handIn(player, progress, material);
			} else if (showGathered(progress)) {
				player.sendMessage("§eQuest Update: " + progress.getCurrent() + "/"
					+ amount + " " + objective.getTarget() + "(s) collected"
					+ (progress.getCurrent() < amount ? "."
						: "; hold them all to hand them in."));
			}
		}
	}

	/** @return true when the count shown changed */
	private static boolean showGathered(final QuestProgress progress) {
		final int shown = Math.min(progress.getGathered(),
			progress.getQuest().getObjective().getAmount());
		final boolean changed = shown != progress.getCurrent();
		progress.setCurrent(shown);
		return changed;
	}

	private void handIn(final Player player, final QuestProgress progress,
		final Material material) {

		final QuestObjective objective = progress.getQuest().getObjective();
		if (!rewards.complete(player, progress, "§6Quest Update: You hand over "
			+ objective.getAmount() + " " + objective.getTarget() + "(s).")) {
			return;
		}
		final int taken = Inventories.take(player, material, objective.getAmount());
		for (final QuestProgress other : collecting(player, material)) {
			other.setGathered(Math.max(0, other.getGathered() - taken));
			showGathered(other);
		}
	}

	private List<QuestProgress> collecting(final Player player,
		final Material material) {

		return questManager.getActiveQuests(player).stream()
			.filter(progress -> progress.getQuest().getObjective().getType() == COLLECT
				&& material == Material.matchMaterial(
					progress.getQuest().getObjective().getTarget()))
			.toList();
	}

	private List<Material> collectedMaterials(final Player player) {
		return questManager.getActiveQuests(player).stream()
			.map(progress -> progress.getQuest().getObjective())
			.filter(objective -> objective.getType() == COLLECT)
			.map(objective -> Material.matchMaterial(objective.getTarget()))
			.filter(Objects::nonNull).distinct().toList();
	}
}
