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

package com.adeptum.questai;

import static com.adeptum.questai.model.world.quest.QuestObjective.Type.*;

import com.adeptum.questai.dialogue.ConversationManager;
import com.adeptum.questai.dialogue.DialogueGui;
import com.adeptum.questai.dialogue.DialoguePrompts;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.CollectCounter;
import com.adeptum.questai.quest.DeliveryPackage;
import com.adeptum.questai.quest.PlacedEntityStore;
import com.adeptum.questai.quest.QuestLogGui;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.quest.QuestProgress;
import com.adeptum.questai.quest.QuestRewards;
import com.adeptum.questai.quest.QuestSystem;
import com.adeptum.questai.quest.QuestTags;
import com.adeptum.questai.relic.QuestRelic;
import com.adeptum.questai.relic.RelicEffects;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.star.FragmentBuyer;
import com.adeptum.questai.utility.AiChat;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.villager.AmbientGreetingTask;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.MemorySummarizer;
import com.adeptum.questai.villager.Relationship;
import com.adeptum.questai.villager.VillagerProfile;
import com.adeptum.questai.villager.VillagerLifecycle;
import com.adeptum.questai.villager.VillagerNamer;
import com.adeptum.questai.villager.VillagerProfileStore;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Sees the quests villagers hand out through in the world: a click on a
 * villager opens its dialogue or hands a delivery over, and kills, finds
 * and what is gathered count towards the quests they serve.
 */
public class RandomQuestPlugin implements SubPlugin {

	private static final Set<InventoryType> SMELTERS = Set.of(InventoryType.FURNACE,
		InventoryType.SMOKER, InventoryType.BLAST_FURNACE);
	private static final Set<InventoryType> STATIONS = Set.of(
		InventoryType.STONECUTTER, InventoryType.SMITHING, InventoryType.LOOM,
		InventoryType.CARTOGRAPHY);
	private static final int MERCHANT_RESULT_SLOT = 2;

	private final JavaPlugin plugin;
	private final ConversationManager conversationManager;
	private final ChatClient chatClient;
	private final VillagerProfileStore profileStore;
	private final Standings standings;
	private final QuestManager questManager;
	private final PlacedEntityStore placedEntityStore;
	private final QuestRewards rewards;
	private final FragmentBuyer fragmentBuyer;
	private final CollectCounter collects;
	private final VillagerNamer namer;

	private BukkitTask ambientGreetingTask;

	public RandomQuestPlugin(final JavaPlugin plugin,
		final ConversationManager conversationManager,
		final ChatClient chatClient, final VillagerProfileStore profileStore,
		final Standings standings, final QuestSystem quests,
		final VillagerNamer namer) {

		this.plugin = plugin;
		this.conversationManager = conversationManager;
		this.chatClient = chatClient;
		this.profileStore = profileStore;
		this.standings = standings;
		this.questManager = quests.manager();
		this.placedEntityStore = quests.placed();
		this.rewards = quests.rewards();
		this.fragmentBuyer =
			new FragmentBuyer(plugin.getLogger(), profileStore, rewards);
		this.collects = new CollectCounter(plugin, questManager, rewards);
		this.namer = namer;
	}

	@Override
	public void onEnable() {
		final Logger logger = plugin.getLogger();

		final int swept = placedEntityStore.sweepOrphans();
		if (swept > 0) {
			logger.info("Swept " + swept
				+ " orphaned quest block(s)/entity(ies) from previous session.");
		}

		for (final World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class)
				.forEach(this::sendHomeIfSearchEnded);
		}
		this.ambientGreetingTask = Bukkit.getScheduler().runTaskTimer(plugin,
			new AmbientGreetingTask(profileStore, conversationManager,
				this::holdsParcelFor), 100L, 100L);
	}

	@Override
	public void onDisable() {
		if (ambientGreetingTask != null) {
			ambientGreetingTask.cancel();
		}
		questManager.cleanupAllQuests();
		closeWindows();
	}

	/**
	 * Closes the dialogue and quest log windows: once this plugin's
	 * listeners are gone, as after a reload, they are plain chests whose
	 * buttons can be taken. Run after the quests are cleaned up, and each
	 * dialogue ended first, so closing schedules nothing more.
	 */
	private void closeWindows() {
		for (final Player player : Bukkit.getOnlinePlayers()) {
			if (DialogueGui.isDialogueInventory(player.getOpenInventory())) {
				conversationManager.endConversation(player);
			}
			if (DialogueGui.isDialogueInventory(player.getOpenInventory())
				|| QuestLogGui.isQuestLogInventory(player.getOpenInventory())) {
				player.closeInventory();
			}
		}
	}

	/**
	 * Ends all active quests when the player disconnects so that any
	 * placed treasure chests or hidden NPCs are cleaned up rather than
	 * leaking into the world until the 6-hour timeout fires.
	 */
	@EventHandler
	public void onPlayerQuit(final PlayerQuitEvent event) {
		questManager.leaveAllQuests(event.getPlayer());
	}

	/**
	 * Takes away what quests no longer on left in a joining player's
	 * inventory: a crash runs no cleanup, so maps, packages and the log
	 * book of quests long over would stay for good.
	 */
	@EventHandler
	public void onPlayerJoin(final PlayerJoinEvent event) {
		final Player player = event.getPlayer();
		final PlayerInventory inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getSize(); slot++) {
			final UUID questId = QuestTags.questIdOf(inventory.getItem(slot));
			if (questId != null && !questManager.isLive(questId)) {
				inventory.setItem(slot, null);
			}
		}
		if (!questManager.hasActiveQuest(player)) {
			questManager.getQuestLogBook().remove(player);
		}
	}

	/**
	 * Answers a click on a quest's hidden villager or a named one. A
	 * sleeping villager, or one trading with someone else, is clicked with
	 * both hands: only the main hand's click is answered, but the off hand's
	 * is cancelled too, or the server would trade or interact on it. One
	 * the model has not named yet talks under a stand-in name meanwhile, so
	 * its trades still go through the dialogue and the standing it asks.
	 * Runs after a plugin guarding land has had its say: a click it
	 * cancelled is no click at all.
	 */
	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onVillagerClick(PlayerInteractEntityEvent event) {
		if (!(event.getRightClicked() instanceof Villager villager)) {
			return;
		}
		event.setCancelled(true);
		if (event.getHand() != EquipmentSlot.HAND) {
			return;
		}
		final UUID questId = QuestTags.questIdOf(villager);
		if (questId != null) {
			findHiddenVillager(event.getPlayer(), villager, questId);
			return;
		}
		final String uniqueName = namer.nameOrStandIn(villager);

		namer.sight(villager);
		final Player player = event.getPlayer();
		if (tryDeliveryHandover(player, villager)) {
			return;
		}
		if (fragmentBuyer.trySell(player, villager, uniqueName)) {
			return;
		}

		final Villager.Profession profession = villager.getProfession();
		final int standing =
			standings.at(villager.getLocation(), player.getUniqueId());
		conversationManager.startConversation(player, villager.getUniqueId(),
			uniqueName, profession.name(),
			isQuestAvailable(villager, player, standing),
			isTradeable(profession, standing),
			standings.rowIdAt(villager.getLocation()));
	}

	/** Only the player who set out to find the villager finds it. */
	private void findHiddenVillager(final Player player, final Villager villager,
		final UUID questId) {

		final QuestProgress search = questManager.findQuest(player, questId);
		if (search != null && completeFound(player, search)) {
			villager.remove();
			placedEntityStore.forgetHiddenNpc(villager.getUniqueId());
		}
	}

	/**
	 * Completes a treasure hunt as its own hunter opens the chest, alone or
	 * as half of a double chest someone placed beside it; the loot stays in
	 * it, and the chest in the world, as the hunter's find.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onTreasureOpen(InventoryOpenEvent event) {
		if (!(event.getPlayer() instanceof Player player)) {
			return;
		}
		for (final Chest chest : chestsOf(event.getInventory().getHolder())) {
			final QuestProgress hunt =
				questManager.findQuest(player, QuestTags.questIdOf(chest));
			if (hunt != null && completeFound(player, hunt)) {
				placedEntityStore.forget(PlacedEntityStore.Kind.CHEST,
					hunt.getQuest().getDestination());
				return;
			}
		}
	}

	/**
	 * Completes a hunt whose hunter breaks the chest instead, the loot
	 * spilling out for them, and calls off one whose chest someone else
	 * broke: it can no longer be found.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onTreasureBroken(BlockBreakEvent event) {
		final UUID questId = treasureQuestOf(event.getBlock());
		if (questId == null) {
			return;
		}
		final QuestProgress hunt = questManager.findQuest(event.getPlayer(), questId);
		if (hunt == null || !completeFound(event.getPlayer(), hunt)) {
			callOffHuntFor(questId);
		}
		placedEntityStore.forget(PlacedEntityStore.Kind.CHEST,
			event.getBlock().getLocation());
	}

	/**
	 * Calls off the hunts whose chest an explosion took, and expects what
	 * the stores it breaks held to spawn as had, not gathered.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityExplode(EntityExplodeEvent event) {
		event.blockList().forEach(this::treasureBlownUp);
		expectBlockSpills(event.blockList());
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBlockExplode(BlockExplodeEvent event) {
		event.blockList().forEach(this::treasureBlownUp);
		expectBlockSpills(event.blockList());
	}

	/** What an exploding chest or other store held was stored, not gathered. */
	private void expectBlockSpills(final List<Block> blocks) {
		for (final Block block : blocks) {
			if (block.getState() instanceof BlockInventoryHolder holder) {
				collects.expectSpill(block.getLocation(), contentsOf(holder));
			}
		}
	}

	private static List<ItemStack> contentsOf(final InventoryHolder holder) {
		return Arrays.asList(holder.getInventory().getContents());
	}

	private void treasureBlownUp(final Block block) {
		final UUID questId = treasureQuestOf(block);
		if (questId != null) {
			callOffHuntFor(questId);
			placedEntityStore.forget(PlacedEntityStore.Kind.CHEST, block.getLocation());
		}
	}

	/** The hunt a treasure chest was placed for, or null for any other block. */
	private static UUID treasureQuestOf(final Block block) {
		return block.getType() == Material.CHEST
			&& block.getState() instanceof Chest chest ? QuestTags.questIdOf(chest)
			: null;
	}

	private static List<Chest> chestsOf(final InventoryHolder holder) {
		if (holder instanceof DoubleChest both) {
			return Stream.of(both.getLeftSide(), both.getRightSide())
				.filter(Chest.class::isInstance).map(Chest.class::cast).toList();
		}
		return holder instanceof Chest chest ? List.of(chest) : List.of();
	}

	private boolean completeFound(final Player player,
		final QuestProgress progress) {

		if (!rewards.complete(player, progress, "§aYou have completed the quest: "
			+ progress.getQuest().getTitle())) {
			return false;
		}
		player.playSound(player.getLocation(),
			Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
		return true;
	}

	private boolean isQuestAvailable(final Villager villager, final Player player,
		final int standing) {

		// A pending chain means the giver always has the next step ready
		if (profileStore.chainState(villager.getUniqueId(),
			player.getUniqueId()) != null) {
			return true;
		}

		if (questManager.gaveQuestRecently(villager.getUniqueId())) {
			return true;
		}
		final double chance = RelicEffects.questOfferChance(RelicItems.holds(
			player.getInventory().getContents(), QuestRelic.WHISPERING_LOCKET))
			* Reputation.offerScale(standing);
		return ThreadLocalRandom.current().nextDouble() <= chance;
	}

	/** True when the profession trades at all and standing has not soured. */
	private static boolean isTradeable(final Villager.Profession profession,
		final int standing) {

		return profession != Villager.Profession.NONE
			&& profession != Villager.Profession.NITWIT
			&& Reputation.tradesWith(standing);
	}

	/**
	 * Completes an active delivery when the clicked villager is its
	 * recipient and the player still carries the package.
	 *
	 * @return true when a delivery was completed
	 */
	private boolean tryDeliveryHandover(Player player, Villager villager) {
		final QuestProgress delivery =
			findDeliveryFor(player, villager.getUniqueId());
		if (delivery == null) {
			return false;
		}

		final Quest quest = delivery.getQuest();
		final String recipientName = quest.getObjective().getTarget();
		if (!DeliveryPackage.carried(player.getInventory(), quest)) {
			player.sendMessage("§eYou seem to have misplaced the package for "
				+ recipientName + ".");
			return false;
		}

		// Capture the reaction context before the delivery is memorised
		sendRecipientReaction(player, quest, recipientName);
		rewards.complete(player, delivery,
			"§aYou delivered the package to " + recipientName + ".");
		recordParcelReceived(quest, player);
		player.playSound(player.getLocation(),
			Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f);
		player.playSound(player.getLocation(),
			Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
		return true;
	}

	private boolean holdsParcelFor(final Player player, final UUID recipientId) {
		final QuestProgress delivery = findDeliveryFor(player, recipientId);
		return delivery != null && DeliveryPackage.isFor(
			player.getInventory().getItemInMainHand(), delivery.getQuest());
	}

	private QuestProgress findDeliveryFor(Player player, UUID recipientId) {
		return questManager.getActiveQuests(player).stream()
			.filter(p -> p.getQuest().getObjective().getType() == DELIVERY
				&& recipientId.equals(p.getQuest().getRecipientUuid()))
			.findFirst().orElse(null);
	}

	/**
	 * Names the delivery giver from the recipient's point of view,
	 * including their tie when the two villagers know each other.
	 */
	private String describeGiver(final Quest quest) {
		final String giverName = profileStore.getName(quest.getVillagerUuid());
		if (giverName == null) {
			return "a fellow villager";
		}
		final Relationship tie = profileStore.tieBetween(
			quest.getRecipientUuid(), quest.getVillagerUuid());
		return tie == null ? giverName
			: "your " + tie.type().noun() + " " + giverName;
	}

	private void recordParcelReceived(Quest quest, Player player) {
		final String giverName = profileStore.getName(quest.getVillagerUuid());
		profileStore.recordEvent(quest.getRecipientUuid(), player.getUniqueId(),
			MemoryEvent.Type.PARCEL_RECEIVED,
			giverName == null ? "a villager" : giverName);
	}

	private void sendRecipientReaction(Player player, Quest quest,
		String recipientName) {

		final VillagerProfile recipient = profileStore.get(quest.getRecipientUuid());
		if (recipient == null) {
			return;
		}
		final String prompt = DialoguePrompts.deliveryReaction(recipientName,
			recipient.getProfession(), describeGiver(quest),
			MemorySummarizer.context(recipient, player.getUniqueId()));

		AiChat.askAsync(plugin, chatClient, "a delivery reaction", prompt,
			"A parcel for me? Thank you kindly, traveler.",
			reaction -> player.sendMessage(
				"§a" + recipientName + "§7: §f" + reaction));
	}

	/** Sends a quest's hidden villager home once its search is over. */
	private void sendHomeIfSearchEnded(final Villager villager) {
		final UUID questId = QuestTags.questIdOf(villager);
		if (questId != null && !questManager.isLive(questId)) {
			villager.remove();
			placedEntityStore.forgetHiddenNpc(villager.getUniqueId());
		}
	}

	/**
	 * Counts the kills a death made, and expects what the dying entity
	 * held to spawn as had, not gathered: a store's contents, a mob's
	 * gear, an armour stand's drops. Ordinary loot was not held, so it
	 * still counts. Only a death that happens: one another plugin
	 * cancelled is none.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityDeath(EntityDeathEvent event) {
		final LivingEntity entity = event.getEntity();
		expectHeldSpills(entity, event);
		final Player killer = entity.getKiller();
		if (killer == null) {
			return;
		}
		handleKill(killer, entity.getType().name());
	}

	/** What a dead entity held was had, not gathered. */
	private void expectHeldSpills(final LivingEntity entity,
		final EntityDeathEvent event) {

		if (entity instanceof Player) {
			return;
		}
		if (entity instanceof InventoryHolder holder) {
			collects.expectSpill(entity.getLocation(), contentsOf(holder));
		}
		collects.expectSpill(entity.getLocation(), equipmentOf(entity));
		if (entity instanceof ArmorStand) {
			collects.expectSpill(entity.getLocation(), event.getDrops());
		}
	}

	private static List<ItemStack> equipmentOf(final LivingEntity entity) {
		final EntityEquipment equipment = entity.getEquipment();
		if (equipment == null) {
			return List.of();
		}
		return Stream.concat(Arrays.stream(equipment.getArmorContents()),
			Stream.of(equipment.getItemInMainHand(),
				equipment.getItemInOffHand())).toList();
	}

	/**
	 * Ends the quests a villager gone for good leaves undoable: the search
	 * for a hidden villager, which is no longer on record either, and the
	 * deliveries to a village one.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntityRemove(EntityRemoveEvent event) {
		if (!VillagerLifecycle.isGoneForGood(event)) {
			return;
		}
		final Entity entity = event.getEntity();
		final UUID questId = QuestTags.questIdOf(entity);
		if (questId != null) {
			placedEntityStore.forgetHiddenNpc(entity.getUniqueId());
			callOffSearchFor(questId);
		} else {
			cancelDeliveriesTo(entity.getUniqueId());
		}
	}

	private void cancelDeliveriesTo(UUID recipientId) {
		callOff(quest -> quest.getObjective().getType() == DELIVERY
			&& recipientId.equals(quest.getRecipientUuid()),
			"§cThe recipient of your delivery '%s' is gone.");
	}

	private void callOffHuntFor(final UUID questId) {
		callOff(quest -> quest.getId().equals(questId),
			"§cThe treasure your quest '%s' sought is gone.");
	}

	/** Calls off the search for a hidden villager gone before it is found. */
	private void callOffSearchFor(final UUID questId) {
		callOff(quest -> quest.getId().equals(questId),
			"§cThe villager your quest '%s' sought is gone.");
	}

	/**
	 * Ends every quest on that can no longer be done, through no fault of
	 * its player's, so a chain it is a step of stands, and takes back what
	 * the quest handed out.
	 */
	private void callOff(final Predicate<Quest> undoable, final String message) {
		for (final Player player : Bukkit.getOnlinePlayers()) {
			for (final QuestProgress progress
				: List.copyOf(questManager.getActiveQuests(player))) {

				final Quest quest = progress.getQuest();
				if (undoable.test(quest)
					&& questManager.withdrawQuest(player, progress)) {
					QuestTags.removeFrom(player.getInventory(), quest);
					player.sendMessage(message.formatted(quest.getTitle()));
				}
			}
		}
	}

	/** Counts what fit of an item picked up that was not had already. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onItemPickup(EntityPickupItemEvent event) {
		final Item item = event.getItem();
		if (event.getEntity() instanceof Player player
			&& !CollectCounter.wasHad(item)) {
			final ItemStack stack = item.getItemStack();
			collects.gathered(player, stack.getType(),
				stack.getAmount() - event.getRemaining());
		}
	}

	/** What a broken store spills was stored, not gathered. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBlockDrops(BlockDropItemEvent event) {
		if (event.getBlockState() instanceof BlockInventoryHolder) {
			event.getItems().forEach(CollectCounter::markSpilled);
		}
	}

	/** What a dying player drops was had, not gathered. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onPlayerDeath(PlayerDeathEvent event) {
		collects.expectSpill(event.getEntity().getLocation(), event.getDrops());
	}

	/**
	 * Marks an item the server spawns as had when a death, an explosion,
	 * a dispenser, a destroyed store or a broken or knocked-out item frame
	 * was expected to let it go.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onItemSpawn(ItemSpawnEvent event) {
		if (collects.claimSpill(event.getEntity())) {
			CollectCounter.markSpilled(event.getEntity());
		}
	}

	/** What a dispenser or dropper lets go was its store's, not gathered. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onBlockDispense(BlockDispenseEvent event) {
		collects.expectSpill(event.getBlock().getLocation(),
			List.of(event.getItem()));
	}

	/** What a destroyed storage or hopper minecart held was not gathered. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onVehicleDestroy(VehicleDestroyEvent event) {
		if (event.getVehicle() instanceof InventoryHolder holder) {
			collects.expectSpill(event.getVehicle().getLocation(),
				contentsOf(holder));
		}
	}

	/** What a broken item frame held, and the frame itself, was had. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onHangingBreak(HangingBreakEvent event) {
		if (event.getEntity() instanceof ItemFrame frame) {
			final Material shell = frame instanceof GlowItemFrame
				? Material.GLOW_ITEM_FRAME : Material.ITEM_FRAME;
			collects.expectSpill(frame.getLocation(),
				List.of(frame.getItem(), new ItemStack(shell)));
		}
	}

	/** What a hit knocks out of an item frame was had, not gathered. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onFrameHit(EntityDamageByEntityEvent event) {
		if (event.getEntity() instanceof ItemFrame frame
			&& !frame.getItem().isEmpty()) {
			collects.expectSpill(frame.getLocation(), List.of(frame.getItem()));
		}
	}

	/**
	 * Counts what is crafted or taken from a furnace, stonecutter or other
	 * station as it is taken out: a shift click crafts as often as the
	 * ingredients allow, and a furnace gives what its output slot holds.
	 * A result whose inputs already held its material was had, not made,
	 * so it credits nothing. The furnace's own extract event is no
	 * measure: it fires once for each recipe smelted since the last take,
	 * and not at all for a second take before the next smelt. A
	 * grindstone is no measure either: its result is the input given back.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onResultTaken(InventoryClickEvent event) {
		if (event.getSlotType() != InventoryType.SlotType.RESULT
			|| !(event.getWhoClicked() instanceof Player player)) {
			return;
		}
		final Inventory top = event.getView().getTopInventory();
		if (event instanceof CraftItemEvent craft) {
			final CraftingInventory grid = craft.getInventory();
			final ItemStack result = grid.getResult();
			if (!reversible(grid) && !hadInput(result, grid.getMatrix())) {
				measure(player, result,
					event.isShiftClick() ? fewest(grid.getMatrix()) : 1,
					top, event.getRawSlot());
			}
		} else if (SMELTERS.contains(top.getType())) {
			measure(player, event.getCurrentItem(), 1, top, event.getRawSlot());
		} else if (STATIONS.contains(top.getType())) {
			final ItemStack result = event.getCurrentItem();
			if (!hadInput(result, inputsOf(top, event.getRawSlot()))) {
				measure(player, result, stationTimes(event, top),
					top, event.getRawSlot());
			}
		}
	}

	/** How many results a station's click takes, at most. */
	private static int stationTimes(final InventoryClickEvent event,
		final Inventory top) {

		if (!event.isShiftClick()
			|| top.getType() != InventoryType.STONECUTTER) {
			return 1;
		}
		final ItemStack input = top.getItem(0);
		return input == null ? 0 : input.getAmount();
	}

	/**
	 * True when an input slot already held the result's material, as two
	 * worn iron swords repaired into one: the input was had, so the result
	 * was too.
	 */
	private static boolean hadInput(final ItemStack result,
		final ItemStack[] inputs) {

		if (result == null || result.isEmpty()) {
			return false;
		}
		return Arrays.stream(inputs).anyMatch(input -> input != null
			&& !input.isEmpty() && input.getType() == result.getType());
	}

	/** The top's slots other than the clicked result slot. */
	private static ItemStack[] inputsOf(final Inventory top, final int resultSlot) {
		final ItemStack[] inputs = top.getContents();
		if (resultSlot >= 0 && resultSlot < inputs.length) {
			inputs[resultSlot] = null;
		}
		return inputs;
	}

	/**
	 * True when the grid holds a material that can itself be made from the
	 * result, as a stored block taken apart again into the ingots it was
	 * made of: those were had, not made.
	 */
	private static boolean reversible(final CraftingInventory grid) {
		final ItemStack result = grid.getResult();
		if (result == null || result.isEmpty()) {
			return false;
		}
		final ItemStack sample = new ItemStack(result.getType());
		return Arrays.stream(grid.getMatrix())
			.filter(item -> item != null && !item.isEmpty())
			.map(ItemStack::getType).distinct()
			.anyMatch(ingredient -> Bukkit.getRecipesFor(new ItemStack(ingredient))
				.stream().anyMatch(recipe -> madeFrom(recipe, sample)));
	}

	private static boolean madeFrom(final Recipe recipe, final ItemStack sample) {
		if (recipe instanceof ShapedRecipe shaped) {
			return shaped.getChoiceMap().values().stream()
				.anyMatch(choice -> choice.test(sample));
		}
		return recipe instanceof ShapelessRecipe shapeless
			&& shapeless.getChoiceList().stream()
				.anyMatch(choice -> choice.test(sample));
	}

	private void measure(final Player player, final ItemStack result,
		final int times, final Inventory top, final int resultSlot) {

		if (result != null && !result.isEmpty()) {
			collects.measure(player, result.getType(), result.getAmount() * times,
				top, resultSlot);
		}
	}

	private static int fewest(final ItemStack[] grid) {
		return Arrays.stream(grid).filter(item -> item != null && !item.isEmpty())
			.mapToInt(ItemStack::getAmount).min().orElse(0);
	}

	/**
	 * Counts what a trade with a villager, a wandering trader or another
	 * merchant brings in, at most the trade's own result. A shift click
	 * trades again and again, each announced on its own, and each measures
	 * against the count before its own announcement, so their sum is
	 * right.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onTrade(PlayerPurchaseEvent event) {
		final Player player = event.getPlayer();
		final ItemStack result = event.getTrade().getResult();
		collects.measure(player, result.getType(), result.getAmount(),
			merchantTop(player), MERCHANT_RESULT_SLOT);
	}

	private static Inventory merchantTop(final Player player) {
		final Inventory top = player.getOpenInventory().getTopInventory();
		return top != null && top.getType() == InventoryType.MERCHANT ? top : null;
	}

	/** Hands in what was gathered in full and set down, once it is back. */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onWindowClosed(InventoryCloseEvent event) {
		if (event.getPlayer() instanceof Player player) {
			collects.recheck(player);
		}
	}

	private void handleKill(final Player killer, final String target) {
		final QuestProgress progress =
			questManager.incrementProgress(killer, KILL, target, 1);
		if (progress != null) {
			reportProgress(killer, progress, "killed");
		}
	}

	/** Completes the quest once its count is reached, or shows the count. */
	private void reportProgress(final Player player, final QuestProgress progress,
		final String verb) {

		final QuestObjective objective = progress.getQuest().getObjective();
		if (progress.getCurrent() >= objective.getAmount()) {
			rewards.complete(player, progress,
				"§6Quest Update: You've completed the objective!");
		} else {
			player.sendMessage("§eQuest Update: " + progress.getCurrent() + "/"
				+ objective.getAmount() + " " + objective.getTarget() + "(s) "
				+ verb + ".");
		}
	}

	/**
	 * Takes away a treasure chest whose hunt ended while its chunk, as far
	 * off as hunts are sent, was not loaded.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onChunkLoad(ChunkLoadEvent event) {
		placedEntityStore.removeChestsLeftIn(event.getChunk(), questManager::isLive);
	}

	/**
	 * Sends home the hidden villagers of searches no longer on as their
	 * entities load: left behind where they were not loaded when the
	 * search ended.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntitiesLoad(EntitiesLoadEvent event) {
		for (final Entity entity : event.getEntities()) {
			if (entity instanceof Villager villager) {
				sendHomeIfSearchEnded(villager);
			}
		}
	}
}
