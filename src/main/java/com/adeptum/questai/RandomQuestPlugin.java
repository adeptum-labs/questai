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
import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.event.VillageEvents;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.fortify.WorkRewards;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.DeliveryPackage;
import com.adeptum.questai.quest.DestinationMarkerRenderer;
import com.adeptum.questai.quest.PlacedEntityStore;
import com.adeptum.questai.quest.QuestChains;
import com.adeptum.questai.quest.QuestDestinations;
import com.adeptum.questai.quest.QuestManager;
import com.adeptum.questai.quest.QuestProgress;
import com.adeptum.questai.quest.QuestTags;
import com.adeptum.questai.relic.QuestRelic;
import com.adeptum.questai.relic.RelicEffects;
import com.adeptum.questai.relic.RelicItems;
import com.adeptum.questai.relic.RelicRoll;
import com.adeptum.questai.reputation.Reputation;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.star.StarFragment;
import com.adeptum.questai.star.Starfall;
import com.adeptum.questai.utility.AiChat;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.Cooldowns;
import com.adeptum.questai.utility.Inventories;
import com.adeptum.questai.utility.Pick;
import com.adeptum.questai.utility.SkillXp;
import com.adeptum.questai.villager.AmbientGreetingTask;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.MemorySummarizer;
import com.adeptum.questai.villager.Relationship;
import com.adeptum.questai.villager.VillagerPersona;
import com.adeptum.questai.villager.VillagerProfile;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.VillagerCareerChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapView;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Plugin that creates generated villager quests and conversational dialogue.
 */
public class RandomQuestPlugin implements SubPlugin {

	private static final long GOSSIP_INTERVAL_TICKS = 12_000L;
	/**
	 * How many naming calls may be out to the model at once. The first start
	 * on a world full of unnamed villagers names every loaded one, and a
	 * model met with that many requests at once throttles or drops them.
	 */
	private static final int MAX_NAMING_REQUESTS = 2;
	/**
	 * How long, in server ticks, a villager the model could not name waits
	 * before it is asked again: an outage or a missing key fails every call,
	 * and each chunk load would otherwise ask for every villager in it.
	 */
	/* default */ static final int NAMING_RETRY_TICKS = 20 * 60 * 10;
	private static final String UNNAMED_VILLAGER = "Villager";
	private static final Set<EntityRemoveEvent.Cause> VILLAGER_GONE = EnumSet.of(
		EntityRemoveEvent.Cause.DEATH, EntityRemoveEvent.Cause.DESPAWN,
		EntityRemoveEvent.Cause.OUT_OF_WORLD,
		EntityRemoveEvent.Cause.TRANSFORMATION, EntityRemoveEvent.Cause.PLUGIN,
		EntityRemoveEvent.Cause.DISCARD);

	private final JavaPlugin plugin;
	private final ConversationManager conversationManager;
	private final ChatClient chatClient;
	private final VillagerProfileStore profileStore;
	private final VillageEventManager eventManager;
	private final VillageFortification fortification;

	private QuestManager questManager;
	private PlacedEntityStore placedEntityStore;
	private BukkitTask ambientGreetingTask;
	private BukkitTask gossipTask;
	private Standings standings;
	/**
	 * Villagers asked or waiting to be named. Like the queue and the count,
	 * server thread only, as every trigger (the enable sweep, spawns,
	 * entity loads, the gossip round and a click) and every model reply
	 * runs there: no lock needed. Both
	 * hold ids: a chunk loaded again brings each villager back as a new
	 * entity, which is looked up when its turn or its name comes.
	 */
	private final Set<UUID> naming = new HashSet<>();
	private final Queue<UUID> waitingForName = new ArrayDeque<>();
	private int namingRequests;
	/** Villagers the model could not name, by server tick. */
	private final Cooldowns<UUID> namingRetry = new Cooldowns<>();

	public RandomQuestPlugin(JavaPlugin plugin, ConversationManager conversationManager,
		ChatClient chatClient,
		VillagerProfileStore profileStore, VillageEventManager eventManager,
		VillageFortification fortification) {

		super();
		this.plugin = plugin;
		this.conversationManager = conversationManager;
		this.chatClient = chatClient;
		this.profileStore = profileStore;
		this.eventManager = eventManager;
		this.fortification = fortification;
	}

	/** Wired after construction; standing hooks stay quiet until set. */
	public void setStandings(final Standings standings) {
		this.standings = standings;
	}

	@Override
	public void onEnable() {
		final Logger logger = plugin.getLogger();
		logger.info("[RandomQuestPlugin] onEnable() start");

		// Before the sweep: the chunks it loads bring entities to admit
		this.questManager = new QuestManager(plugin);
		questManager.setQuestCleanup(this::cleanupQuestEntities);
		this.placedEntityStore = new PlacedEntityStore(plugin);
		final int swept = placedEntityStore.sweepOrphans();
		if (swept > 0) {
			logger.info("[RandomQuestPlugin] Swept " + swept
				+ " orphaned quest block(s)/entity(ies) from previous session.");
		}

		conversationManager.setQuestManager(questManager);
		conversationManager.setQuestAcceptHandler(this::onQuestAccepted);

		assignUniqueNamesToAllVillagers();
		this.ambientGreetingTask = Bukkit.getScheduler().runTaskTimer(plugin,
			new AmbientGreetingTask(profileStore, conversationManager,
				this::holdsParcelFor), 100L, 100L);
		this.gossipTask = Bukkit.getScheduler().runTaskTimer(plugin,
			this::gossipRound, GOSSIP_INTERVAL_TICKS, GOSSIP_INTERVAL_TICKS);
		logger.info("[RandomQuestPlugin] onEnable() end -> plugin fully enabled.");
	}

	@Override
	public void onDisable() {
		try {
			if (gossipTask != null) {
				gossipTask.cancel();
			}
			if (ambientGreetingTask != null) {
				ambientGreetingTask.cancel();
			}
			// Either is missing only when the start threw before setting it
			if (questManager != null) {
				questManager.cleanupAllQuests();
			}
		} finally {
			try {
				sightLoadedVillagers();
			} finally {
				// After the cleanup, which forgets every chest and NPC it
				// removes, and even when it threw, so what is still placed
				// is on record
				if (placedEntityStore != null) {
					placedEntityStore.flush();
				}
			}
		}
	}

	/**
	 * Sights the loaded villagers as well, so a crash, which runs no stop,
	 * costs at most one round of sightings.
	 */
	private void gossipRound() {
		sightLoadedVillagers();
		nameLoadedUnnamedVillagers();
		profileStore.spreadGossip();
	}

	/** Asks again for a villager the model could not name and still loaded. */
	private void nameLoadedUnnamedVillagers() {
		for (World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class).stream()
				.filter(villager -> QuestTags.questIdOf(villager) == null
					&& !profileStore.hasProfile(villager.getUniqueId()))
				.forEach(this::generateUniqueNameForVillager);
		}
	}

	public QuestManager getQuestManager() {
		return questManager;
	}

	/**
	 * Runs the shared quest-completion sequence: boss bars, quest removal,
	 * villager data, completion message and reward.
	 *
	 * @return true if the quest was still active and is now completed
	 */
	private boolean completeAndReward(Player player, QuestProgress progress,
		String message) {

		final Quest quest = progress.getQuest();
		questManager.removeBossBars(player, progress);
		if (!questManager.completeQuest(player, quest)) {
			return false;
		}
		QuestTags.removeFrom(player.getInventory(), quest);
		questManager.forgetQuestGiven(quest.getVillagerUuid());

		String completionMessage = message;
		final int standingBefore = readStandingBefore(player, quest);
		if (quest.getVillagerUuid() != null) {
			profileStore.recordEvent(quest.getVillagerUuid(), player.getUniqueId(),
				MemoryEvent.Type.QUEST_COMPLETED, quest.getTitle());
			awardQuestStanding(player, quest.getVillagerUuid());
			final String giverName = profileStore.getName(quest.getVillagerUuid());
			if (giverName != null) {
				completionMessage = message + " §7— §a" + giverName
					+ "§7 is grateful.";
			}
		}
		final double relicChance = progressChain(player, quest);
		player.sendMessage(completionMessage);
		try {
			rewardPlayer(player, quest, standingBefore);
		} catch (final RuntimeException e) {
			plugin.getLogger().log(Level.WARNING, "[RandomQuestPlugin] Could not"
				+ " reward " + player.getName() + " for " + quest.getTitle(), e);
		}
		maybeAwardRelic(player, relicChance);
		return true;
	}

	/**
	 * Standing with the quest's anchor village before this completion's
	 * award lands; zero when standing is unwired or the quest names no
	 * giver, so an unwired reward path stays unscaled.
	 */
	private int readStandingBefore(final Player player, final Quest quest) {
		if (standings == null || quest.getVillagerUuid() == null) {
			return 0;
		}
		return standings.at(questAnchor(player, quest.getVillagerUuid()),
			player.getUniqueId());
	}

	/**
	 * Standing is earned with the giver's village — falling back to
	 * wherever the player stands when the giver has no known home.
	 */
	private void awardQuestStanding(final Player player, final UUID giver) {
		if (standings == null) {
			return;
		}
		standings.change(player, questAnchor(player, giver),
			Reputation.QUEST_COMPLETED);
	}

	/**
	 * The village a quest is anchored to: the giver's stored home, or
	 * wherever the player stands when the giver has none known.
	 */
	private Location questAnchor(final Player player, final UUID giver) {
		Location where = player.getLocation();
		final VillagerProfile profile = profileStore.get(giver);
		if (profile != null && profile.getLocation() != null) {
			final Location home = profile.getLocation().toLocation();
			where = home != null ? home : where;
		}
		return where;
	}

	/**
	 * Advances, finishes or possibly opens a quest chain for the giver.
	 *
	 * @return the relic chance to use for this completion
	 */
	private double progressChain(final Player player, final Quest quest) {
		final UUID giver = quest.getVillagerUuid();
		if (giver == null) {
			return RelicRoll.QUEST_AWARD_CHANCE;
		}
		if (quest.getChainStep() > 0) {
			return advanceChain(player, quest, giver);
		}
		maybeOpenChain(player, quest, giver);
		return RelicRoll.QUEST_AWARD_CHANCE;
	}

	private double advanceChain(final Player player, final Quest quest,
		final UUID giver) {

		if (QuestChains.isFinale(quest.getChainStep(), quest.getChainLength())) {
			profileStore.clearChain(giver, player.getUniqueId());
			player.sendMessage(
				"§6You have seen this matter through to its end!");
			return QuestChains.finaleRelicChance();
		}
		profileStore.advanceChain(giver, player.getUniqueId(),
			quest.getTitle());
		player.sendMessage("§eIt seems the matter is not yet finished...");
		return RelicRoll.QUEST_AWARD_CHANCE;
	}

	private void maybeOpenChain(final Player player, final Quest quest,
		final UUID giver) {

		final ThreadLocalRandom rng = ThreadLocalRandom.current();
		if (QuestChains.opens(rng) && profileStore.openChain(giver,
			player.getUniqueId(), QuestChains.rollLength(rng),
			quest.getTitle())) {
			final String name = profileStore.getName(giver);
			player.sendMessage("§e" + (name == null ? "The villager" : name)
				+ " has more work for you. Come back soon.");
		}
	}

	private void maybeAwardRelic(final Player player, final double chance) {
		final QuestRelic relic = RelicRoll.roll(ThreadLocalRandom.current(),
			chance,
			RelicItems.ownedRelics(player.getInventory().getContents()));
		if (relic == null) {
			return;
		}

		Inventories.giveOrDrop(player, RelicItems.create(relic));
		player.sendMessage("§6§lA relic finds its way to you: §r"
			+ relic.getDisplayName() + "§6§l!");
		player.playSound(player.getLocation(),
			org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.2f);
	}

	/**
	 * Abandons all active quests when the player disconnects so that any
	 * placed treasure chests or hidden NPCs are cleaned up rather than
	 * leaking into the world until the 6-hour timeout fires.
	 */
	@EventHandler
	public void onPlayerQuit(final PlayerQuitEvent event) {
		questManager.abandonAllQuests(event.getPlayer());
	}

	/**
	 * Answers a click on a quest's hidden villager or a named one. A
	 * sleeping villager, or one trading with someone else, is clicked with
	 * both hands: only the main hand's click is answered, but the off hand's
	 * is cancelled too, or the server would trade or interact on it. One
	 * the model has not named yet talks under a stand-in name meanwhile, so
	 * its trades still go through the dialogue and the standing it asks.
	 */
	@EventHandler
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
		final String uniqueName = nameOrStandIn(villager);

		sight(villager);
		final Player player = event.getPlayer();
		if (tryDeliveryHandover(player, villager)) {
			return;
		}
		if (trySellFragment(player, villager, uniqueName)) {
			return;
		}

		final Villager.Profession profession = villager.getProfession();
		final boolean tradeable = isTradeable(villager, player, profession);

		conversationManager.startConversation(player, villager.getUniqueId(),
			uniqueName, profession.name(), isQuestAvailable(villager, player),
			tradeable, villageRowId(villager));
	}

	private String nameOrStandIn(final Villager villager) {
		final String name = profileStore.getName(villager.getUniqueId());
		if (name != null) {
			return name;
		}
		generateUniqueNameForVillager(villager);
		return UNNAMED_VILLAGER;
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
	@EventHandler(ignoreCancelled = true)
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

	private static List<Chest> chestsOf(final InventoryHolder holder) {
		if (holder instanceof DoubleChest both) {
			return Stream.of(both.getLeftSide(), both.getRightSide())
				.filter(Chest.class::isInstance).map(Chest.class::cast).toList();
		}
		return holder instanceof Chest chest ? List.of(chest) : List.of();
	}

	private boolean completeFound(final Player player,
		final QuestProgress progress) {

		if (!completeAndReward(player, progress, "§aYou have completed the quest: "
			+ progress.getQuest().getTitle())) {
			return false;
		}
		player.playSound(player.getLocation(),
			org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
		return true;
	}

	/** The dialogue's village key; none while standing is unwired. */
	private String villageRowId(final Villager villager) {
		return standings == null ? null
			: standings.rowIdAt(villager.getLocation());
	}

	private boolean isQuestAvailable(final Villager villager, final Player player) {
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
			* offerScaleFor(villager, player);
		return ThreadLocalRandom.current().nextDouble() <= chance;
	}

	private double offerScaleFor(final Villager villager, final Player player) {
		return standings == null ? 1.0 : Reputation.offerScale(
			standings.at(villager.getLocation(), player.getUniqueId()));
	}

	/** True when the profession trades at all and standing has not soured. */
	private boolean isTradeable(final Villager villager, final Player player,
		final Villager.Profession profession) {

		if (profession == Villager.Profession.NONE
			|| profession == Villager.Profession.NITWIT) {
			return false;
		}
		return standings == null || Reputation.tradesWith(
			standings.at(villager.getLocation(), player.getUniqueId()));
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
		completeAndReward(player, delivery,
			"§aYou delivered the package to " + recipientName + ".");
		recordParcelReceived(quest, player);
		player.playSound(player.getLocation(),
			org.bukkit.Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f);
		player.playSound(player.getLocation(),
			org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);
		return true;
	}

	/**
	 * Buys a star fragment held in the player's main hand: pays a hefty
	 * reward, consumes it, remembers the sale and rolls a boosted relic. The
	 * fragment is taken before it is paid for, so nothing a payment runs can
	 * leave it paid for and kept; a payment that fails hands it back.
	 *
	 * @return true when the click was a fragment offered
	 */
	private boolean trySellFragment(final Player player, final Villager villager,
		final String name) {

		final ItemStack hand = player.getInventory().getItemInMainHand();
		if (!StarFragment.isFragment(hand)) {
			return false;
		}
		final ItemStack fragment = hand.asOne();
		hand.setAmount(hand.getAmount() - 1);
		final String skill =
			SkillXp.randomRewardSkill(ThreadLocalRandom.current());
		try {
			SkillXp.award(player, skill, Starfall.SELL_XP);
		} catch (final RuntimeException e) {
			plugin.getLogger().log(Level.WARNING, "[RandomQuestPlugin] Could not"
				+ " pay " + player.getName() + " for a star fragment", e);
			Inventories.giveOrDrop(player, fragment);
			player.sendMessage("§eThe villager cannot take the fragment just now"
				+ " and hands it back.");
			return true;
		}

		player.sendMessage("§b" + name + " turns the fragment over in wonder"
			+ " — §a" + Starfall.SELL_XP + " MCMMO XP in " + skill + "!");
		player.playSound(player.getLocation(),
			org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.2f);
		player.playSound(player.getLocation(),
			org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.0f);

		profileStore.recordEvent(villager.getUniqueId(), player.getUniqueId(),
			MemoryEvent.Type.CLAIMED_STAR, "a fragment of a fallen star");
		maybeAwardRelic(player, Starfall.SELL_RELIC_CHANCE);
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
	@EventHandler
	public void onInventoryClick(InventoryClickEvent event) {
		if (!DialogueGui.isDialogueInventory(event.getView())) {
			return;
		}

		event.setCancelled(true);

		final Inventory clickedInventory = event.getClickedInventory();
		if (clickedInventory == null) {
			return;
		}

		final ItemStack clickedItem = event.getCurrentItem();
		if (clickedItem == null || clickedItem.getType() == Material.AIR) {
			return;
		}

		final Player player = (Player) event.getWhoClicked();
		conversationManager.handleClick(player, event.getRawSlot());
	}

	@EventHandler
	public void onInventoryClose(InventoryCloseEvent event) {
		if (!DialogueGui.isDialogueInventory(event.getView())) {
			return;
		}

		final Player player = (Player) event.getPlayer();
		if (conversationManager.isInConversation(player)) {
			Bukkit.getScheduler().runTask(plugin, () -> {
				if (conversationManager.isInConversation(player)) {
					final var view = player.getOpenInventory();
					if (!DialogueGui.isDialogueInventory(view)) {
						conversationManager.endConversation(player);
					}
				}
			});
		}
	}
	private void onQuestAccepted(Player player, Quest quest) {
		final QuestObjective.Type type = quest.getObjective().getType();

		if (type == TREASURE || type == FIND_NPC) {
			QuestDestinations.settle(plugin, quest.getDestination(),
				spot -> placeFind(player, quest, spot),
				() -> loseTrail(player, quest));
		} else if (type == DELIVERY) {
			Inventories.giveOrDrop(player, createMapItem(quest, "Delivery"));
			Inventories.giveOrDrop(player, DeliveryPackage.create(quest));
		} else if (type == COLLECT) {
			questManager.findQuest(player, quest.getId()).setHeldOnAccept(
				held(player, Material.matchMaterial(quest.getObjective().getTarget())));
		}
	}

	/**
	 * Places the treasure or the hidden villager once its ground is loaded,
	 * and maps the way to it; nothing when the quest is over by then,
	 * abandoned, expired or its player gone.
	 */
	private void placeFind(final Player player, final Quest quest,
		final Location spot) {

		if (questManager.findQuest(player, quest.getId()) == null) {
			return;
		}
		quest.setDestination(spot);
		if (quest.getObjective().getType() == TREASURE) {
			spawnTreasureChest(quest, player);
			Inventories.giveOrDrop(player, createMapItem(quest, "Treasure Hunt"));
		} else {
			spawnHiddenVillager(quest, "Hidden NPC");
			Inventories.giveOrDrop(player, createMapItem(quest, "Find NPC"));
		}
	}

	/**
	 * Ends the quest when there is nowhere to place its find. No fault of
	 * the player's: nothing was placed or handed out yet, and a chain the
	 * quest is a step of waits for the step to be given again.
	 */
	private void loseTrail(final Player player, final Quest quest) {
		final QuestProgress progress =
			questManager.findQuest(player, quest.getId());
		if (progress != null && questManager.withdrawQuest(player, progress)) {
			player.sendMessage("§cThe trail of your quest '"
				+ quest.getTitle() + "' has gone cold.");
		}
	}
	/**
	 * Cleans up spawned entities and items associated with an abandoned or
	 * expired quest: treasure chests, hidden NPCs, quest maps.
	 */
	private void cleanupQuestEntities(Player player, Quest quest) {
		final QuestObjective.Type type = quest.getObjective().getType();
		final org.bukkit.Location dest = quest.getDestination();

		if (type == TREASURE && dest != null) {
			placedEntityStore.removeChest(dest, quest.getId());
		}

		if (type == FIND_NPC && dest != null) {
			placedEntityStore.removeHiddenNpc(dest);
		}

		QuestTags.removeFrom(player.getInventory(), quest);

		// Clear the giver's given quest and any broken chain
		if (quest.getVillagerUuid() != null) {
			if (quest.getChainStep() > 0) {
				profileStore.clearChain(quest.getVillagerUuid(),
					player.getUniqueId());
			}
			questManager.forgetQuestGiven(quest.getVillagerUuid());
		}
	}

	private void assignUniqueNamesToAllVillagers() {
		for (World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class).forEach(this::admit);
		}
	}

	/**
	 * Sights every loaded villager: one whose chunk stayed loaded since it
	 * was last sighted would look long vanished to the next start.
	 */
	private void sightLoadedVillagers() {
		for (World world : Bukkit.getWorlds()) {
			world.getEntitiesByClass(Villager.class).forEach(this::sight);
		}
	}

	/**
	 * Names and sights a village's villager. A quest's hidden villager is
	 * none: it is left nameless, and goes once its quest is over.
	 */
	private void admit(final Villager villager) {
		final UUID questId = QuestTags.questIdOf(villager);
		if (questId == null) {
			applyVillagerName(villager);
		} else if (!questManager.isLive(questId)) {
			villager.remove();
			placedEntityStore.forgetHiddenNpc(villager.getUniqueId());
		}
	}

	/**
	 * Applies the stored unique name to a villager, or generates one if the
	 * villager has not been named yet.
	 */
	private void applyVillagerName(Villager villager) {
		final String name = profileStore.getName(villager.getUniqueId());
		if (name == null) {
			generateUniqueNameForVillager(villager);
		} else {
			villager.setCustomName("§a" + name);
			villager.setCustomNameVisible(true);
			sight(villager);
		}
	}

	@EventHandler
	public void onCreatureSpawn(CreatureSpawnEvent event) {
		if (!(event.getEntity() instanceof Villager villager)
			|| QuestTags.questIdOf(villager) != null) {
			return;
		}
		if (!profileStore.hasProfile(villager.getUniqueId())) {
			generateUniqueNameForVillager(villager);
		}
	}

	/**
	 * Asks the model to name the villager, once however often it is seen
	 * meanwhile, and only a few at a time: the rest wait their turn.
	 */
	private void generateUniqueNameForVillager(Villager villager) {
		if (!namingRetry.isReady(villager.getUniqueId(), Bukkit.getCurrentTick())
			|| !naming.add(villager.getUniqueId())) {
			return;
		}
		if (namingRequests < MAX_NAMING_REQUESTS) {
			askForName(villager);
		} else {
			waitingForName.add(villager.getUniqueId());
		}
	}

	/**
	 * A villager gone by the time its name comes is left to be named when it
	 * next loads, and one the model could not name, once it has waited.
	 */
	private void askForName(Villager villager) {
		final UUID villagerId = villager.getUniqueId();
		final String prompt = VillagerPersona.prompt(villagerId,
			villager.getProfession().name());
		namingRequests++;
		AiChat.askAsync(plugin, chatClient, "a villager's name", prompt,
			reply -> afterNaming(villagerId, () -> name(villagerId, reply)),
			() -> afterNaming(villagerId, () -> namingRetry.start(villagerId,
				Bukkit.getCurrentTick(), NAMING_RETRY_TICKS)));
	}

	private void name(final UUID villagerId, final String reply) {
		if (Bukkit.getEntity(villagerId) instanceof Villager named) {
			final String uniqueName = profileStore.register(villagerId,
				VillagerPersona.parse(reply), named.getProfession().name());
			named.setCustomName("§a" + uniqueName);
			named.setCustomNameVisible(true);
			sight(named);
		}
	}

	private void afterNaming(final UUID villagerId, final Runnable outcome) {
		try {
			outcome.run();
		} finally {
			namingRequests--;
			naming.remove(villagerId);
			askForNextName();
		}
	}

	/** One gone meanwhile is left to be named when it next loads. */
	private void askForNextName() {
		while (namingRequests < MAX_NAMING_REQUESTS && !waitingForName.isEmpty()) {
			final UUID next = waitingForName.poll();
			if (Bukkit.getEntity(next) instanceof Villager villager) {
				askForName(villager);
			} else {
				naming.remove(next);
			}
		}
	}

	private void rewardPlayer(Player player, Quest quest, int standingBefore) {
		final boolean quill = RelicItems.holds(
			player.getInventory().getContents(), QuestRelic.ELDERS_QUILL);
		final boolean festival =
			eventManager.festivalBoostApplies(player.getLocation());
		final String skill = quest.getRewardTarget();

		int xp = RelicEffects.questXp(quest.getRewardAmount(), quill);
		if (festival) {
			xp = VillageEvents.festivalXp(xp);
		}
		if (fortification != null
			&& fortification.bellBoostApplies(player.getLocation())) {
			xp = WorkRewards.bellBoost(xp);
		}
		xp = Reputation.rewardScale(xp, standingBefore);
		SkillXp.award(player, skill, xp);
		player.sendMessage("§aYou earned " + xp + " MCMMO XP in " + skill + "!"
			+ (quill ? " §6(Elder's Quill +25%)" : "")
			+ (festival ? " §6(Festival +50%)" : ""));
	}
	private void spawnTreasureChest(final Quest quest, final Player player) {
		final Location loc = quest.getDestination();
		loc.getBlock().setType(Material.CHEST);
		if (loc.getBlock().getState() instanceof Chest chest) {
			// Tagged first: the update writes the state back, contents too
			QuestTags.tag(chest, quest);
			chest.update();
			fillTreasureLoot(chest.getInventory(),
				RelicItems.ownedRelics(player.getInventory().getContents()));
		}
		placedEntityStore.recordChest(loc, quest.getId());
	}

	private void fillTreasureLoot(final Inventory inv,
		final java.util.Set<QuestRelic> owned) {
		final var rng = ThreadLocalRandom.current();
		final ItemStack[] common = {
			new ItemStack(Material.IRON_INGOT, 4 + rng.nextInt(5)),
			new ItemStack(Material.BREAD, 4 + rng.nextInt(4)),
			new ItemStack(Material.ARROW, 8 + rng.nextInt(9)),
			new ItemStack(Material.GOLDEN_CARROT, 2 + rng.nextInt(3)),
			new ItemStack(Material.EMERALD, 1 + rng.nextInt(3)),
		};
		final ItemStack[] uncommon = {
			new ItemStack(Material.DIAMOND, 1 + rng.nextInt(3)),
			new ItemStack(Material.GOLDEN_APPLE, 1),
			new ItemStack(Material.ENCHANTED_BOOK, 1),
			new ItemStack(Material.EXPERIENCE_BOTTLE, 2 + rng.nextInt(4)),
			new ItemStack(Material.NAME_TAG, 1),
		};
		final ItemStack[] rare = {
			new ItemStack(Material.NETHERITE_SCRAP, 1),
			new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 1),
			new ItemStack(Material.TOTEM_OF_UNDYING, 1),
			new ItemStack(Material.NETHER_STAR, 1),
		};

		// Always give 2-3 common drops, 1-2 uncommon, and a 15% rare
		for (int i = 0; i < 2 + rng.nextInt(2); i++) {
			inv.addItem(Pick.oneOf(common).clone());
		}
		for (int i = 0; i < 1 + rng.nextInt(2); i++) {
			inv.addItem(Pick.oneOf(uncommon).clone());
		}
		addTreasureExtras(inv, rng, rare, owned);
	}

	private void addTreasureExtras(final Inventory inv,
		final ThreadLocalRandom rng, final ItemStack[] rare,
		final java.util.Set<QuestRelic> owned) {

		if (rng.nextDouble() < RelicEffects.treasureRareChance(
			owned.contains(QuestRelic.PROSPECTORS_CHARM))) {
			inv.addItem(Pick.oneOf(rare).clone());
		}
		final QuestRelic jackpot = RelicRoll.roll(rng,
			RelicRoll.TREASURE_JACKPOT_CHANCE, owned);
		if (jackpot != null) {
			inv.addItem(RelicItems.create(jackpot));
		}
	}

	private void spawnHiddenVillager(final Quest quest, final String questTitle) {
		final Location loc = quest.getDestination();
		final Villager hidden = loc.getWorld().spawn(loc, Villager.class, v -> {
			QuestTags.tag(v, quest);
			v.setPersistent(true);
			v.customName(Component.text("§6Hidden NPC: " + questTitle));
			v.setCustomNameVisible(true);
			v.setProfession(Villager.Profession.NITWIT);
		});
		placedEntityStore.recordHiddenNpc(loc, hidden.getUniqueId());
	}

	private ItemStack createMapItem(final Quest quest, final String title) {
		final Location dest = quest.getDestination();
		final ItemStack mapItem = new ItemStack(Material.FILLED_MAP);
		final MapMeta meta = (MapMeta) mapItem.getItemMeta();
		final World world = dest.getWorld();

		final MapView mapView = Bukkit.createMap(world);
		mapView.addRenderer(new DestinationMarkerRenderer(dest));
		mapView.setScale(MapView.Scale.FAR);
		mapView.setTrackingPosition(true);
		mapView.setCenterX(dest.getBlockX());
		mapView.setCenterZ(dest.getBlockZ());

		meta.setMapView(mapView);
		meta.displayName(Component.text("§6Quest Map: " + title));
		mapItem.setItemMeta(meta);
		QuestTags.tag(mapItem, quest);
		return mapItem;
	}
	@EventHandler
	public void onEntityDeath(EntityDeathEvent event) {
		final LivingEntity entity = event.getEntity();
		final Player killer = entity.getKiller();
		if (killer == null) {
			return;
		}
		handleKill(killer, entity.getType().name());
	}

	/**
	 * Forgets a villager that is gone for good: dead, struck into a witch,
	 * or removed by a plugin, but not one whose chunk unloaded. A dying
	 * villager is removed only once its death has played out, after every
	 * death handler, such as a raid counting its losses, has looked its
	 * profile up. A zombie villager holding a profile is forgotten alike,
	 * and a quest's hidden villager is no longer on record.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntityRemove(EntityRemoveEvent event) {
		final Entity entity = event.getEntity();
		if (!(entity instanceof Villager || entity instanceof ZombieVillager)
			|| !VILLAGER_GONE.contains(event.getCause())
			|| isCopyOfAnother(entity)) {
			return;
		}
		final UUID questId = QuestTags.questIdOf(entity);
		if (questId != null) {
			placedEntityStore.forgetHiddenNpc(entity.getUniqueId());
			callOffSearchFor(questId);
			return;
		}
		cancelDeliveriesTo(entity.getUniqueId());
		// Even without a profile read: one kept unreadable is forgotten too
		profileStore.remove(entity.getUniqueId());
	}

	/**
	 * True for a copy loaded under the id of an entity still in the world,
	 * which the server discards when it finds the two.
	 */
	private static boolean isCopyOfAnother(final Entity entity) {
		final Entity holder = Bukkit.getEntity(entity.getUniqueId());
		return holder != null && holder != entity;
	}

	/**
	 * Carries a villager's profile over to the zombie villager it turns
	 * into, and back to the villager it is cured into: each takes a new id.
	 * A zombie stands nowhere a villager is looked for, and the cured one is
	 * sighted again. Runs before the old entity is removed and the new one
	 * spawns.
	 */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onEntityTransform(EntityTransformEvent event) {
		final EntityTransformEvent.TransformReason reason =
			event.getTransformReason();
		if (reason != EntityTransformEvent.TransformReason.INFECTION
			&& reason != EntityTransformEvent.TransformReason.CURED) {
			return;
		}
		final Entity transformed = event.getTransformedEntity();
		profileStore.move(event.getEntity().getUniqueId(),
			transformed.getUniqueId());
		if (transformed instanceof Villager cured) {
			sight(cured);
		} else {
			profileStore.unlocate(transformed.getUniqueId());
		}
	}

	private void cancelDeliveriesTo(UUID recipientId) {
		callOff(quest -> quest.getObjective().getType() == DELIVERY
			&& recipientId.equals(quest.getRecipientUuid()),
			"§cThe recipient of your delivery '%s' is gone.");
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
	/** Counts what a player collecting it holds, once the pickup is in. */
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onItemPickup(EntityPickupItemEvent event) {
		final Material material = event.getItem().getItemStack().getType();
		if (event.getEntity() instanceof Player player
			&& questManager.findQuest(player, COLLECT, material.name()) != null) {
			Bukkit.getScheduler().runTask(plugin,
				() -> countCollected(player, material));
		}
	}

	/**
	 * A collect quest counts what the player holds beyond what they held on
	 * taking it on: an item dropped and picked up again counts once, and
	 * only what fit is counted. The count is of possession, not of where an
	 * item came from: the baseline never drops, so items set down in a chest
	 * before taking the quest on count once fetched back.
	 */
	private void countCollected(final Player player, final Material material) {
		final QuestProgress progress =
			questManager.findQuest(player, COLLECT, material.name());
		final int count = progress == null ? 0
			: Math.max(0, held(player, material) - progress.getHeldOnAccept());
		if (progress != null && count != progress.getCurrent()) {
			progress.setCurrent(count);
			reportProgress(player, progress, "collected");
		}
	}

	/**
	 * Counts what came in other than by a pickup, crafted, traded or taken
	 * from a chest, once the window it came through shuts. That is a tick
	 * on: the cursor's and the crafting grid's items go back to the player
	 * only after the close is announced.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onWindowClosed(InventoryCloseEvent event) {
		if (event.getPlayer() instanceof Player player) {
			Bukkit.getScheduler().runTask(plugin,
				() -> countAllCollected(player));
		}
	}

	private void countAllCollected(final Player player) {
		questManager.getActiveQuests(player).stream()
			.map(progress -> progress.getQuest().getObjective())
			.filter(objective -> objective.getType() == COLLECT)
			.map(objective -> Material.matchMaterial(objective.getTarget()))
			.filter(Objects::nonNull).distinct().toList()
			.forEach(material -> countCollected(player, material));
	}

	private static int held(final Player player, final Material material) {
		return Arrays.stream(player.getInventory().getContents())
			.filter(item -> item != null && item.getType() == material)
			.mapToInt(ItemStack::getAmount).sum();
	}

	private void handleKill(final Player killer, final String target) {
		questManager.incrementProgress(killer, KILL, target, 1);
		final QuestProgress progress = questManager.findQuest(killer, KILL, target);
		if (progress != null) {
			reportProgress(killer, progress, "killed");
		}
	}

	/** Completes the quest once its count is reached, or shows the count. */
	private void reportProgress(final Player player, final QuestProgress progress,
		final String verb) {

		final QuestObjective objective = progress.getQuest().getObjective();
		if (progress.getCurrent() >= objective.getAmount()) {
			completeAndReward(player, progress,
				"§6Quest Update: You've completed the objective!");
		} else {
			player.sendMessage("§eQuest Update: " + progress.getCurrent() + "/"
				+ objective.getAmount() + " " + objective.getTarget() + "(s) "
				+ verb + ".");
		}
	}
	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
	public void onVillagerCareerChange(VillagerCareerChangeEvent event) {
		profileStore.updateProfession(event.getEntity().getUniqueId(),
			event.getProfession().name());
	}

	/**
	 * Admits the villagers of a chunk as its entities load: this is the
	 * event that carries them.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntitiesLoad(EntitiesLoadEvent event) {
		for (final Entity entity : event.getEntities()) {
			if (entity instanceof Villager villager) {
				admit(villager);
			}
		}
	}

	/**
	 * Sights the villagers of a chunk as it unloads, so one that stood in a
	 * loaded chunk all along is not taken for vanished.
	 */
	@EventHandler(priority = EventPriority.MONITOR)
	public void onEntitiesUnload(EntitiesUnloadEvent event) {
		for (final Entity entity : event.getEntities()) {
			if (entity instanceof Villager villager) {
				sight(villager);
			}
		}
	}

	/** Notes where a profiled villager stands and what it works as. */
	private void sight(final Villager villager) {
		profileStore.updateLocation(villager.getUniqueId(),
			villager.getLocation());
		profileStore.updateProfession(villager.getUniqueId(),
			villager.getProfession().name());
	}
}
