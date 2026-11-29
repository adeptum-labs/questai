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

import com.adeptum.questai.dialogue.ConversationManager;
import com.adeptum.questai.dialogue.DialogueGui;
import com.adeptum.questai.event.VillageEventManager;
import com.adeptum.questai.fortify.VillageFortification;
import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.quest.QuestLogGui;
import com.adeptum.questai.quest.QuestSystem;
import com.adeptum.questai.quest.QuestTags;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.star.StarFragment;
import com.adeptum.questai.star.Starfall;
import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.adeptum.questai.utility.ChatClient;
import com.adeptum.questai.utility.GuiItems;
import com.adeptum.questai.utility.TickedServerMock;
import com.adeptum.questai.villager.VillagerLifecycle;
import com.adeptum.questai.villager.VillagerNamer;
import com.adeptum.questai.villager.VillagerPersona;
import com.adeptum.questai.villager.VillagerProfileStore;
import com.gmail.nossr50.api.ExperienceAPI;
import io.papermc.paper.event.player.PlayerTradeEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.LivingEntityMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.map.MapViewMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Quests found out in the world: a hidden villager to find, a treasure
 * chest to open, each only for the player who took the quest on, and
 * gone from the world once the quest is over.
 */
class WorldQuestTest {

	private TickedServerMock server;
	private PluginMock plugin;
	private AsyncChunkWorldMock world;
	private RandomQuestPlugin quests;
	private QuestSystem questSystem;
	private VillagerProfileStore profiles;
	private BiConsumer<Player, Quest> accepted;
	private MockedStatic<ExperienceAPI> xp;
	private ConversationManager conversations;
	private final AtomicInteger asked = new AtomicInteger();

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock(new MapStandInServer());
		plugin = MockBukkit.createMockPlugin();
		world = new AsyncChunkWorldMock("quest");
		server.addWorld(world);
		xp = mockStatic(ExperienceAPI.class);
		conversations = mock(ConversationManager.class);
		profiles = new VillagerProfileStore(plugin);
		questSystem = questSystem();
		final ChatClient model = prompt -> {
			asked.incrementAndGet();
			return "Edric Stone";
		};
		final VillagerNamer namer = new VillagerNamer(plugin, model, profiles);
		quests = questsOn(questSystem, model, namer);
		final VillagerLifecycle villagers = new VillagerLifecycle(plugin, profiles,
			namer, entity -> QuestTags.questIdOf(entity) != null);
		server.getPluginManager().registerEvents(villagers, plugin);
		server.getPluginManager().registerEvents(quests, plugin);
		villagers.onEnable();
		quests.onEnable();
		accepted = questSystem.staging()::accept;
	}

	private QuestSystem questSystem() {
		return QuestSystem.create(plugin, profiles, mock(Standings.class),
			mock(VillageEventManager.class), mock(VillageFortification.class));
	}

	private RandomQuestPlugin questsOn(final QuestSystem system,
		final ChatClient model) {

		return questsOn(system, model, new VillagerNamer(plugin, model, profiles));
	}

	private RandomQuestPlugin questsOn(final QuestSystem system,
		final ChatClient model, final VillagerNamer namer) {

		return new RandomQuestPlugin(plugin, conversations, model, profiles,
			mock(Standings.class), system, namer);
	}

	/** The mock server cannot centre a map or have it track a position. */
	private static final class MapStandInServer extends TickedServerMock {
		private int maps;

		@Override
		public MapViewMock createMap(final World world) {
			return new MapViewMock(world, ++maps) {
				@Override
				public void setTrackingPosition(final boolean tracking) {
					// What the map shows is of no interest here
				}

				@Override
				public void setCenterX(final int x) {
					// What the map shows is of no interest here
				}

				@Override
				public void setCenterZ(final int z) {
					// What the map shows is of no interest here
				}
			};
		}
	}

	@AfterEach
	void tearDown() {
		xp.close();
		MockBukkit.unmock();
	}

	/** Takes a quest on as the dialogue does on accept. */
	private Quest takeOn(final Player player, final QuestObjective.Type type,
		final Location destination) {

		return takeOn(player, questTo(type, destination));
	}

	private Quest takeOn(final Player player, final Quest quest) {
		questSystem.manager().assignQuest(player, quest);
		accepted.accept(player, quest);
		return quest;
	}

	private static Quest questTo(final QuestObjective.Type type,
		final Location destination) {

		final QuestObjective objective = new QuestObjective();
		objective.setType(type);
		final Quest quest = new Quest();
		quest.setTitle("Far Away");
		quest.setDescription("Far away, something waits.");
		quest.setObjective(objective);
		quest.setRewardTarget("MINING");
		quest.setRewardAmount(100);
		quest.setDestination(destination);
		quest.setVillagerUuid(UUID.randomUUID());
		return quest;
	}

	/** A villager of the village, named before anyone asks the model. */
	private Villager villagerNamed(final String name, final Location where) {
		final Villager villager = world.spawn(where, Villager.class);
		profiles.register(villager.getUniqueId(),
			new VillagerPersona(name, List.of("kind"), "Hello."), "FARMER");
		return villager;
	}

	private Quest deliveryTo(final Player player, final Villager recipient) {
		final Quest quest = questTo(QuestObjective.Type.DELIVERY,
			recipient.getLocation());
		quest.getObjective().setTarget(profiles.getName(recipient.getUniqueId()));
		quest.setRecipientUuid(recipient.getUniqueId());
		return takeOn(player, quest);
	}

	private static long count(final Player player, final Material type) {
		return Arrays.stream(player.getInventory().getContents())
			.filter(item -> item != null && item.getType() == type).count();
	}

	private void abandonFirst(final Player player) {
		questSystem.manager().abandonQuest(player, questSystem.manager()
			.getActiveQuests(player).get(0).getQuest().getId());
	}

	private boolean isActive(final Player player, final Quest quest) {
		return questSystem.manager().getActiveQuests(player).stream()
			.anyMatch(progress -> progress.getQuest() == quest);
	}

	private Villager hiddenVillagerAt(final Location destination) {
		final List<Villager> found = world.getEntitiesByClass(Villager.class)
			.stream()
			.filter(v -> v.getLocation().distanceSquared(destination) < 1)
			.toList();
		assertEquals(1, found.size());
		return found.get(0);
	}

	private void click(final Player player, final Villager villager) {
		server.getPluginManager().callEvent(
			new PlayerInteractEntityEvent(player, villager));
	}

	/** Gives any naming call the ticks to come back. */
	private void settle() {
		server.getScheduler().performTicks(20);
	}

	@Test
	void theOffHandOfAClickNeitherSellsAFragmentNorTalks() {
		final Player player = server.addPlayer();
		final Villager villager =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		player.getInventory().setItemInMainHand(StarFragment.create());

		final PlayerInteractEntityEvent offHand =
			offHandClick(player, villager);

		assertTrue(offHand.isCancelled(), "nor lets the villager trade");
		assertEquals(1, player.getInventory().getItemInMainHand().getAmount());
		verify(conversations, never()).startConversation(any(), any(), any(),
			any(), anyBoolean(), anyBoolean(), any());
	}

	private PlayerInteractEntityEvent offHandClick(final Player player,
		final Entity clicked) {

		final PlayerInteractEntityEvent event =
			new PlayerInteractEntityEvent(player, clicked, EquipmentSlot.OFF_HAND);
		server.getPluginManager().callEvent(event);
		return event;
	}

	/** Such as a plugin guarding the land the villager stands on. */
	@Test
	void aClickAnotherPluginCancelledNeitherSellsNorTalks() {
		final Player player = server.addPlayer();
		final Villager villager =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		player.getInventory().setItemInMainHand(StarFragment.create());
		final PlayerInteractEntityEvent click =
			new PlayerInteractEntityEvent(player, villager, EquipmentSlot.HAND);
		click.setCancelled(true);

		server.getPluginManager().callEvent(click);

		assertEquals(1, player.getInventory().getItemInMainHand().getAmount());
		verify(conversations, never()).startConversation(any(), any(), any(),
			any(), anyBoolean(), anyBoolean(), any());
	}

	@Test
	void theOffHandOfAClickOnTheHiddenVillagerIsCancelledAndFindsNothing() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest search =
			takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);

		assertTrue(offHandClick(player, hidden).isCancelled());

		assertTrue(isActive(player, search));
		assertTrue(hidden.isValid());
	}

	/** Its trades, too, go through the dialogue and the standing it asks. */
	@Test
	void theOffHandOfAClickOnAVillagerNotYetNamedTradesNothing() {
		final Player player = server.addPlayer();
		final Villager stranger = world.spawn(new Location(world, 0, 64, 0),
			Villager.class);

		assertTrue(offHandClick(player, stranger).isCancelled());
		verify(conversations, never()).startConversation(any(), any(), any(),
			any(), anyBoolean(), anyBoolean(), any());
	}

	private Quest collecting(final Player player, final Material material,
		final int amount) {

		final Quest quest = questTo(QuestObjective.Type.COLLECT, null);
		quest.getObjective().setTarget(material.name());
		quest.getObjective().setAmount(amount);
		return takeOn(player, quest);
	}

	/**
	 * Picks items up as the server does: the event first, with what does
	 * not fit as the remainder, then what fits goes into the inventory.
	 */
	private void pickUp(final Player player, final Material material,
		final int offered, final int taken) {

		pickUp(player, world.dropItem(player.getLocation(),
			new ItemStack(material, offered)), taken);
	}

	private void pickUp(final Player player, final Item item, final int taken) {
		final ItemStack stack = item.getItemStack();
		server.getPluginManager().callEvent(new EntityPickupItemEvent(player,
			item, stack.getAmount() - taken));
		player.getInventory().addItem(stack.asQuantity(taken));
		server.getScheduler().performOneTick();
	}

	/** Sets everything the player holds of the material down in a chest. */
	private Inventory stash(final Player player, final Material material) {
		final Inventory chest = server.createInventory(null, 27);
		chest.addItem(new ItemStack(material, held(player, material)));
		player.getInventory().remove(material);
		return chest;
	}

	/** Takes everything back out of the chest and shuts it. */
	private void fetch(final PlayerMock player, final Inventory chest) {
		player.openInventory(chest);
		player.getInventory().addItem(Arrays.stream(chest.getContents())
			.filter(Objects::nonNull).toArray(ItemStack[]::new));
		chest.clear();
		player.closeInventory();
		server.getScheduler().performOneTick();
	}

	private void call(final Event event) {
		server.getPluginManager().callEvent(event);
	}

	private int collected(final Player player, final Quest quest) {
		return questSystem.manager().getActiveQuests(player).stream()
			.filter(progress -> progress.getQuest() == quest)
			.findFirst().orElseThrow().getCurrent();
	}

	@Test
	void aCollectQuestIsDoneOnceThePlayerHoldsEnough() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 3, 3);
		assertEquals(3, collected(player, quest));
		pickUp(player, Material.OAK_LOG, 2, 2);

		assertFalse(isActive(player, quest));
	}

	private static int held(final Player player, final Material material) {
		return Arrays.stream(player.getInventory().getContents())
			.filter(item -> item != null && item.getType() == material)
			.mapToInt(ItemStack::getAmount).sum();
	}

	@Test
	void aCollectQuestDoneTakesExactlyWhatItAskedFor() {
		final Player player = server.addPlayer();
		collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 7, 7);

		assertEquals(2, held(player, Material.OAK_LOG));
	}

	@Test
	void whatWasHeldOnAcceptingIsKeptOnHandingIn() {
		final Player player = server.addPlayer();
		player.getInventory().addItem(new ItemStack(Material.OAK_LOG, 4));
		final Quest quest = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 5, 5);

		assertFalse(isActive(player, quest));
		assertEquals(4, held(player, Material.OAK_LOG));
	}

	@Test
	void anItemInTheOffHandIsHandedInToo() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		pickUp(player, Material.OAK_LOG, 3, 3);

		call(new EntityPickupItemEvent(player, world.dropItem(
			player.getLocation(), new ItemStack(Material.OAK_LOG, 2)), 0));
		player.getInventory().setItemInOffHand(new ItemStack(Material.OAK_LOG, 2));
		server.getScheduler().performOneTick();

		assertFalse(isActive(player, quest));
		assertEquals(0, held(player, Material.OAK_LOG));
	}

	@Test
	void twoQuestsForOneItemArePaidFromTwoStocks() {
		final Player player = server.addPlayer();
		final Quest first = collecting(player, Material.OAK_LOG, 5);
		final Quest second = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 5, 5);
		assertFalse(isActive(player, first));
		assertEquals(0, collected(player, second));
		pickUp(player, Material.OAK_LOG, 5, 5);

		assertFalse(isActive(player, second));
		assertEquals(0, held(player, Material.OAK_LOG));
	}

	@Test
	void aStockHeldBeforeBothQuestsPaysNeitherOfThem() {
		final Player player = server.addPlayer();
		player.getInventory().addItem(new ItemStack(Material.OAK_LOG, 50));
		final Quest first = collecting(player, Material.OAK_LOG, 5);
		final Quest second = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 5, 5);

		assertFalse(isActive(player, first));
		assertTrue(isActive(player, second));
		assertEquals(0, collected(player, second));
		assertEquals(50, held(player, Material.OAK_LOG));
	}

	/** What the second quest held on accepting went to the first. */
	@Test
	void aQuestTakenOnMidwayCountsWhatComesAfterTheFirstIsHandedIn() {
		final Player player = server.addPlayer();
		final Quest first = collecting(player, Material.OAK_LOG, 5);
		pickUp(player, Material.OAK_LOG, 3, 3);
		final Quest second = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 2, 2);
		assertFalse(isActive(player, first));
		pickUp(player, Material.OAK_LOG, 5, 5);

		assertFalse(isActive(player, second));
	}

	@Test
	void anItemDroppedAndPickedUpAgainCountsOnce() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		pickUp(player, Material.OAK_LOG, 3, 3);

		player.getInventory().remove(Material.OAK_LOG);
		final Item dropped = world.dropItem(player.getLocation(),
			new ItemStack(Material.OAK_LOG, 3));
		dropped.setThrower(player.getUniqueId());
		pickUp(player, dropped, 3);

		assertEquals(3, collected(player, quest));
	}

	@Test
	void anItemAnotherPlayerThrewDoesNotCount() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		final Item thrown = world.dropItem(player.getLocation(),
			new ItemStack(Material.OAK_LOG, 3));
		thrown.setThrower(server.addPlayer().getUniqueId());

		pickUp(player, thrown, 3);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatABrokenChestSpillsDoesNotCount() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		final Block block = world.getBlockAt(5, 64, 5);
		block.setType(Material.CHEST);
		final Item spilled = world.dropItem(block.getLocation(),
			new ItemStack(Material.OAK_LOG, 3));

		call(new BlockDropItemEvent(block, block.getState(), player,
			new ArrayList<>(List.of(spilled))));
		pickUp(player, spilled, 3);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatAPlayerDroppedOnDyingDoesNotCount() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		final ItemStack stock = new ItemStack(Material.OAK_LOG, 5);

		call(new PlayerDeathEvent(player, DamageSource.builder(
			DamageType.GENERIC).build(), new ArrayList<>(List.of(stock)), 0,
			(String) null));
		final Item dropped = world.dropItem(player.getLocation(), stock);
		call(new ItemSpawnEvent(dropped));
		pickUp(player, dropped, 5);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatAnExplodedChestHeldDoesNotCount() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		final Block block = world.getBlockAt(5, 64, 5);
		block.setType(Material.CHEST);
		final Chest chest = (Chest) block.getState();
		chest.getInventory().addItem(new ItemStack(Material.OAK_LOG, 5));

		call(new EntityExplodeEvent(world.spawn(block.getLocation(),
			Creeper.class), block.getLocation(),
			new ArrayList<>(List.of(block)), 1.0f, ExplosionResult.DESTROY));
		final Item spilled = world.dropItem(block.getLocation(),
			new ItemStack(Material.OAK_LOG, 5));
		call(new ItemSpawnEvent(spilled));
		pickUp(player, spilled, 5);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatADispenserLetsGoDoesNotCount() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 3);
		final Block dispenser = world.getBlockAt(5, 64, 5);
		dispenser.setType(Material.DISPENSER);
		final ItemStack shot = new ItemStack(Material.OAK_LOG, 3);

		call(new BlockDispenseEvent(dispenser, shot, new Vector(0, 1, 0)));
		final Item spilled = world.dropItem(dispenser.getLocation(), shot);
		call(new ItemSpawnEvent(spilled));
		pickUp(player, spilled, 3);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatAnOrdinaryMobDropsCounts() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.ROTTEN_FLESH, 5);
		final Zombie zombie = world.spawn(new Location(world, 5, 64, 5),
			Zombie.class);
		final ItemStack loot = new ItemStack(Material.ROTTEN_FLESH, 3);

		call(new EntityDeathEvent(zombie, DamageSource.builder(
			DamageType.GENERIC).build(), List.of(loot)));
		final Item dropped = world.dropItem(zombie.getLocation(), loot);
		call(new ItemSpawnEvent(dropped));
		pickUp(player, dropped, 3);

		assertEquals(3, collected(player, quest));
	}

	@Test
	void aZombiesGearDoesNotCountButItsLootDoes() {
		final PlayerMock player = server.addPlayer();
		final Quest gear = collecting(player, Material.DIAMOND_SWORD, 5);
		final Quest loot = collecting(player, Material.ROTTEN_FLESH, 5);
		final Zombie zombie = world.spawn(new Location(world, 5, 64, 5),
			Zombie.class);
		zombie.getEquipment().setItemInMainHand(
			new ItemStack(Material.DIAMOND_SWORD));

		call(new EntityDeathEvent(zombie, DamageSource.builder(
			DamageType.GENERIC).build(),
			List.of(new ItemStack(Material.ROTTEN_FLESH, 3))));
		final Item sword = world.dropItem(zombie.getLocation(),
			new ItemStack(Material.DIAMOND_SWORD));
		call(new ItemSpawnEvent(sword));
		pickUp(player, sword, 1);
		final Item flesh = world.dropItem(zombie.getLocation(),
			new ItemStack(Material.ROTTEN_FLESH, 3));
		call(new ItemSpawnEvent(flesh));
		pickUp(player, flesh, 3);

		assertEquals(0, collected(player, gear));
		assertEquals(3, collected(player, loot));
	}

	@Test
	void whatADeadArmourStandDropsDoesNotCount() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.DIAMOND_CHESTPLATE, 5);
		final ArmorStand stand = world.spawn(new Location(world, 5, 64, 5),
			ArmorStand.class);
		final ItemStack plate = new ItemStack(Material.DIAMOND_CHESTPLATE);

		call(new EntityDeathEvent(stand, DamageSource.builder(
			DamageType.GENERIC).build(), List.of(plate)));
		final Item dropped = world.dropItem(stand.getLocation(), plate);
		call(new ItemSpawnEvent(dropped));
		pickUp(player, dropped, 1);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatABrokenItemFrameHeldDoesNotCount() {
		final PlayerMock player = server.addPlayer();
		final Quest held = collecting(player, Material.DIAMOND, 5);
		final Quest shell = collecting(player, Material.ITEM_FRAME, 5);
		final ItemFrame frame = world.spawn(new Location(world, 5, 64, 5),
			ItemFrame.class);
		frame.setItem(new ItemStack(Material.DIAMOND));

		call(new HangingBreakEvent(frame, HangingBreakEvent.RemoveCause.ENTITY));
		final Item framed = world.dropItem(frame.getLocation(),
			new ItemStack(Material.DIAMOND));
		call(new ItemSpawnEvent(framed));
		final Item broken = world.dropItem(frame.getLocation(),
			new ItemStack(Material.ITEM_FRAME));
		call(new ItemSpawnEvent(broken));
		pickUp(player, framed, 1);
		pickUp(player, broken, 1);

		assertEquals(0, collected(player, held));
		assertEquals(0, collected(player, shell));
	}

	@Test
	void anItemKnockedOutOfAFrameDoesNotCount() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.DIAMOND, 5);
		final ItemFrame frame = world.spawn(new Location(world, 5, 64, 5),
			ItemFrame.class);
		frame.setItem(new ItemStack(Material.DIAMOND));

		call(new EntityDamageByEntityEvent(player, frame,
			DamageCause.ENTITY_ATTACK, 1.0));
		final Item knocked = world.dropItem(frame.getLocation(),
			new ItemStack(Material.DIAMOND));
		call(new ItemSpawnEvent(knocked));
		pickUp(player, knocked, 1);

		assertEquals(0, collected(player, quest));
	}

	@Test
	void anExpectedSpillNeverSpawnedIsForgottenAfterATick() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 10);
		final ItemStack stock = new ItemStack(Material.OAK_LOG, 5);

		call(new PlayerDeathEvent(player, DamageSource.builder(
			DamageType.GENERIC).build(), new ArrayList<>(List.of(stock)), 0,
			(String) null));
		server.getScheduler().performOneTick();

		final Item dropped = world.dropItem(player.getLocation(), stock);
		call(new ItemSpawnEvent(dropped));
		pickUp(player, dropped, 5);

		assertEquals(5, collected(player, quest));
	}

	@Test
	void whatABrokenLogDropsCounts() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		final Block block = world.getBlockAt(5, 64, 5);
		block.setType(Material.OAK_LOG);
		final Item log = world.dropItem(block.getLocation(),
			new ItemStack(Material.OAK_LOG, 1));

		call(new BlockDropItemEvent(block, block.getState(), player,
			new ArrayList<>(List.of(log))));
		pickUp(player, log, 1);

		assertEquals(1, collected(player, quest));
	}

	@Test
	void aStockStashedBeforeAcceptingAndFetchedAfterDoesNotCount() {
		final PlayerMock player = server.addPlayer();
		player.getInventory().addItem(new ItemStack(Material.OAK_LOG, 5));
		final Inventory chest = stash(player, Material.OAK_LOG);
		final Quest quest = collecting(player, Material.OAK_LOG, 5);

		fetch(player, chest);

		assertTrue(isActive(player, quest));
		assertEquals(0, collected(player, quest));
	}

	@Test
	void aStockStashedAroundAnotherQuestsHandInDoesNotCount() {
		final PlayerMock player = server.addPlayer();
		player.getInventory().addItem(new ItemStack(Material.OAK_LOG, 5));
		final Quest first = collecting(player, Material.OAK_LOG, 5);
		final Quest second = collecting(player, Material.OAK_LOG, 5);
		final Inventory chest = stash(player, Material.OAK_LOG);

		pickUp(player, Material.OAK_LOG, 5, 5);
		fetch(player, chest);

		assertFalse(isActive(player, first));
		assertTrue(isActive(player, second));
		assertEquals(0, collected(player, second));
	}

	@Test
	void aQuestGatheredInFullWaitsUntilItsItemsAreHeld() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		pickUp(player, Material.OAK_LOG, 3, 3);
		final Inventory chest = stash(player, Material.OAK_LOG);

		pickUp(player, Material.OAK_LOG, 2, 2);
		assertTrue(isActive(player, quest));
		assertEquals(5, collected(player, quest));
		fetch(player, chest);

		assertFalse(isActive(player, quest));
		assertEquals(0, held(player, Material.OAK_LOG));
	}

	/** A workbench with one slot of its grid filled, its result ready. */
	private CraftingInventory workbench(final PlayerMock player,
		final ItemStack ingredient, final ItemStack result) {

		final CraftingInventory bench = (CraftingInventory)
			server.createInventory(null, InventoryType.WORKBENCH);
		final ItemStack[] grid = new ItemStack[9];
		grid[0] = ingredient;
		bench.setMatrix(grid);
		bench.setResult(result);
		player.openInventory(bench);
		return bench;
	}

	/** The shaped recipe that makes a block of its nine ingots. */
	private void blockFromIngots() {
		final ShapedRecipe block = new ShapedRecipe(
			new NamespacedKey("test", "iron_block_from_ingots"),
			new ItemStack(Material.IRON_BLOCK));
		block.shape("III", "III", "III");
		block.setIngredient('I',
			new RecipeChoice.MaterialChoice(Material.IRON_INGOT));
		server.addRecipe(block);
	}

	/** The shapeless recipe that makes planks from a log. */
	private void planksFromLogs() {
		final ShapelessRecipe planks = new ShapelessRecipe(
			new NamespacedKey("test", "oak_planks_from_log"),
			new ItemStack(Material.OAK_PLANKS, 4));
		planks.addIngredient(new RecipeChoice.MaterialChoice(Material.OAK_LOG));
		server.addRecipe(planks);
	}

	private void craft(final PlayerMock player, final boolean shift) {
		final InventoryView view = player.getOpenInventory();
		final CraftingInventory bench = (CraftingInventory) view.getTopInventory();
		call(new CraftItemEvent(new ShapelessRecipe(
			new NamespacedKey("test", "craft"), bench.getResult()), view,
			InventoryType.SlotType.RESULT, 0,
			shift ? ClickType.SHIFT_LEFT : ClickType.LEFT,
			shift ? InventoryAction.MOVE_TO_OTHER_INVENTORY
				: InventoryAction.PICKUP_ALL));
	}

	@Test
	void whatIsCraftedOntoTheCursorCounts() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_PLANKS, 8);
		workbench(player, new ItemStack(Material.OAK_LOG, 2),
			new ItemStack(Material.OAK_PLANKS, 4));

		craft(player, false);
		player.setItemOnCursor(new ItemStack(Material.OAK_PLANKS, 4));
		server.getScheduler().performOneTick();

		assertEquals(4, collected(player, quest));
	}

	@Test
	void aShiftClickCountsEveryCraftItMakes() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_PLANKS, 8);
		workbench(player, new ItemStack(Material.OAK_LOG, 2),
			new ItemStack(Material.OAK_PLANKS, 4));

		craft(player, true);
		player.getInventory().addItem(new ItemStack(Material.OAK_PLANKS, 8));
		server.getScheduler().performOneTick();

		assertFalse(isActive(player, quest));
		assertEquals(0, held(player, Material.OAK_PLANKS));
	}

	@Test
	void aShiftClickCountsNoMoreThanTheGridCanMake() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_PLANKS, 20);
		workbench(player, new ItemStack(Material.OAK_LOG, 2),
			new ItemStack(Material.OAK_PLANKS, 4));

		craft(player, true);
		player.getInventory().addItem(new ItemStack(Material.OAK_PLANKS, 12));
		server.getScheduler().performOneTick();

		assertEquals(8, collected(player, quest));
	}

	/** What the grid itself already held of the result was had, not made. */
	@Test
	void aGridStashOfTheResultMaterialCountsNothing() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_PLANKS, 20);
		final CraftingInventory bench = workbench(player,
			new ItemStack(Material.OAK_LOG, 5),
			new ItemStack(Material.OAK_PLANKS, 4));
		final ItemStack[] grid = bench.getMatrix();
		grid[1] = new ItemStack(Material.OAK_PLANKS, 6);
		bench.setMatrix(grid);

		craft(player, true);
		player.getInventory().addItem(new ItemStack(Material.OAK_PLANKS, 10));
		server.getScheduler().performOneTick();

		assertEquals(0, collected(player, quest));
	}

	@Test
	void craftingABlockBackIntoIngotsCreditsNothing() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.IRON_INGOT, 9);
		blockFromIngots();
		workbench(player, new ItemStack(Material.IRON_BLOCK),
			new ItemStack(Material.IRON_INGOT, 9));

		craft(player, false);
		player.setItemOnCursor(new ItemStack(Material.IRON_INGOT, 9));
		server.getScheduler().performOneTick();

		assertEquals(0, collected(player, quest));
	}

	@Test
	void craftingPlanksFromLogsStillCounts() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_PLANKS, 8);
		planksFromLogs();
		workbench(player, new ItemStack(Material.OAK_LOG),
			new ItemStack(Material.OAK_PLANKS, 4));

		craft(player, false);
		player.setItemOnCursor(new ItemStack(Material.OAK_PLANKS, 4));
		server.getScheduler().performOneTick();

		assertEquals(4, collected(player, quest));
	}

	@Test
	void aCraftingRepairOfTwoWornToolsCountsNothing() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.IRON_SWORD, 5);
		final CraftingInventory bench = workbench(player,
			new ItemStack(Material.IRON_SWORD),
			new ItemStack(Material.IRON_SWORD));
		final ItemStack[] grid = bench.getMatrix();
		grid[1] = new ItemStack(Material.IRON_SWORD);
		bench.setMatrix(grid);

		craft(player, false);
		player.setItemOnCursor(new ItemStack(Material.IRON_SWORD));
		server.getScheduler().performOneTick();

		assertEquals(0, collected(player, quest));
	}

	@Test
	void whatIsTakenOutOfAFurnaceCounts() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.IRON_INGOT, 5);
		final FurnaceInventory furnace = (FurnaceInventory)
			server.createInventory(null, InventoryType.FURNACE);
		furnace.setResult(new ItemStack(Material.IRON_INGOT, 3));
		final InventoryView view = player.openInventory(furnace);

		call(new InventoryClickEvent(view, InventoryType.SlotType.RESULT, 2,
			ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY));
		player.getInventory().addItem(new ItemStack(Material.IRON_INGOT, 3));
		server.getScheduler().performOneTick();

		assertEquals(3, collected(player, quest));
	}

	@Test
	void whatIsTakenFromAStonecutterCounts() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.STONE_BRICKS, 5);
		final Inventory cutter = server.createInventory(null,
			InventoryType.STONECUTTER);
		cutter.setItem(0, new ItemStack(Material.STONE, 2));
		cutter.setItem(1, new ItemStack(Material.STONE_BRICKS));
		final InventoryView view = player.openInventory(cutter);

		call(new InventoryClickEvent(view, InventoryType.SlotType.RESULT, 1,
			ClickType.LEFT, InventoryAction.PICKUP_ALL));
		player.setItemOnCursor(new ItemStack(Material.STONE_BRICKS));
		server.getScheduler().performOneTick();

		assertEquals(1, collected(player, quest));
	}

	@Test
	void aShiftClickAtAStonecutterCountsNoMoreThanItsInput() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.STONE_BRICKS, 10);
		final Inventory cutter = server.createInventory(null,
			InventoryType.STONECUTTER);
		cutter.setItem(0, new ItemStack(Material.STONE, 3));
		cutter.setItem(1, new ItemStack(Material.STONE_BRICKS));
		final InventoryView view = player.openInventory(cutter);

		call(new InventoryClickEvent(view, InventoryType.SlotType.RESULT, 1,
			ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY));
		player.getInventory().addItem(new ItemStack(Material.STONE_BRICKS, 5));
		server.getScheduler().performOneTick();

		assertEquals(3, collected(player, quest));
	}

	@Test
	void whatAGrindstoneGivesBackCountsNothing() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.IRON_SWORD, 5);
		final Inventory grindstone = server.createInventory(null,
			InventoryType.GRINDSTONE);
		grindstone.setItem(0, new ItemStack(Material.IRON_SWORD));
		grindstone.setItem(1, new ItemStack(Material.IRON_SWORD));
		grindstone.setItem(2, new ItemStack(Material.IRON_SWORD));
		final InventoryView view = player.openInventory(grindstone);

		call(new InventoryClickEvent(view, InventoryType.SlotType.RESULT, 2,
			ClickType.LEFT, InventoryAction.PICKUP_ALL));
		player.setItemOnCursor(new ItemStack(Material.IRON_SWORD));
		server.getScheduler().performOneTick();

		assertEquals(0, collected(player, quest));
	}

	@Test
	void aSmithingTrimOnTheSameMaterialCountsNothing() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.IRON_CHESTPLATE, 5);
		final Inventory smithing = server.createInventory(null,
			InventoryType.SMITHING);
		smithing.setItem(1, new ItemStack(Material.IRON_CHESTPLATE));
		smithing.setItem(3, new ItemStack(Material.IRON_CHESTPLATE));
		final InventoryView view = player.openInventory(smithing);

		call(new InventoryClickEvent(view, InventoryType.SlotType.RESULT, 3,
			ClickType.LEFT, InventoryAction.PICKUP_ALL));
		player.setItemOnCursor(new ItemStack(Material.IRON_CHESTPLATE));
		server.getScheduler().performOneTick();

		assertEquals(0, collected(player, quest));
	}

	/** A shift-click trades again and again, each trade announced. */
	@Test
	void everyTradeCountsWhatItBringsIn() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.BREAD, 6);
		final Villager baker =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		final MerchantRecipe trade =
			new MerchantRecipe(new ItemStack(Material.BREAD, 3), 12);

		call(new PlayerTradeEvent(player, baker, trade, true, true));
		call(new PlayerTradeEvent(player, baker, trade, true, true));
		player.getInventory().addItem(new ItemStack(Material.BREAD, 6));
		server.getScheduler().performOneTick();

		assertFalse(isActive(player, quest));
		assertEquals(0, held(player, Material.BREAD));
	}

	@Test
	void aTradeOnlyPartlyFittingCountsWhatCameIn() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.BREAD, 5);
		final Villager baker =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		final MerchantRecipe trade =
			new MerchantRecipe(new ItemStack(Material.BREAD, 3), 12);

		call(new PlayerTradeEvent(player, baker, trade, true, true));
		player.getInventory().addItem(new ItemStack(Material.BREAD, 2));
		server.getScheduler().performOneTick();

		assertEquals(2, collected(player, quest));
	}

	@Test
	void whatThePlayerHeldOnAcceptingDoesNotCount() {
		final Player player = server.addPlayer();
		player.getInventory().addItem(new ItemStack(Material.OAK_LOG, 4));
		final Quest quest = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 3, 3);

		assertEquals(3, collected(player, quest));
	}

	@Test
	void aPickupOnlyPartlyTakenCountsWhatWasTaken() {
		final Player player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);

		pickUp(player, Material.OAK_LOG, 10, 2);

		assertEquals(2, collected(player, quest));
	}

	@Test
	void whatComesOutOfAChestDoesNotCount() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_LOG, 5);
		final Inventory chest = server.createInventory(null, 9);
		chest.addItem(new ItemStack(Material.OAK_LOG, 5));

		fetch(player, chest);

		assertTrue(isActive(player, quest));
		assertEquals(0, collected(player, quest));
	}

	/**
	 * The server hands back what was on the cursor or in the crafting grid
	 * only once the window's close has been announced.
	 */
	@Test
	void aQuestGatheredInFullIsHandedInOnceItsWindowCloses() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = collecting(player, Material.OAK_PLANKS, 4);
		workbench(player, new ItemStack(Material.OAK_LOG, 1),
			new ItemStack(Material.OAK_PLANKS, 4));
		craft(player, false);
		player.setItemOnCursor(new ItemStack(Material.OAK_PLANKS, 4));
		server.getScheduler().performOneTick();

		player.closeInventory();
		player.getInventory().addItem(new ItemStack(Material.OAK_PLANKS, 4));
		server.getScheduler().performOneTick();

		assertFalse(isActive(player, quest));
	}

	@Test
	void aWindowClosedWithNothingNewSaysNothing() {
		final PlayerMock player = server.addPlayer();
		collecting(player, Material.OAK_LOG, 5);
		messages(player);
		player.openInventory(server.createInventory(null, 9));

		player.closeInventory();
		server.getScheduler().performOneTick();

		assertTrue(messages(player).isEmpty());
	}

	@Test
	void aWindowClosedWithNothingToCollectSchedulesNothing() {
		final PlayerMock player = server.addPlayer();
		player.openInventory(server.createInventory(null, 9));
		final int pending = server.getScheduler().getPendingTasks().size();

		player.closeInventory();

		assertEquals(pending, server.getScheduler().getPendingTasks().size());
	}

	@Test
	void aTreasureIsPlacedAndMappedOnlyOnceItsGroundHasLoaded() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		world.holdChunkLoads();

		takeOn(player, QuestObjective.Type.TREASURE, destination);
		assertNotEquals(Material.CHEST, destination.getBlock().getType());
		assertEquals(0, count(player, Material.FILLED_MAP));
		world.finishChunkLoads();

		chestAt(destination);
		assertEquals(1, count(player, Material.FILLED_MAP));
	}

	@Test
	void aSearchGivenUpWhileItsGroundLoadsPlacesNothing() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		world.holdChunkLoads();
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);

		questSystem.manager().abandonAllQuests(player);
		world.finishChunkLoads();

		assertTrue(world.getEntitiesByClass(Villager.class).isEmpty());
		assertEquals(0, count(player, Material.FILLED_MAP));
	}

	@Test
	void aTreasureWhoseSpotIsWaterIsBuriedOnGroundNearby() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		world.getBlockAt(900, AsyncChunkWorldMock.GROUND_Y, 900)
			.setType(Material.WATER);

		final Quest quest =
			takeOn(player, QuestObjective.Type.TREASURE, destination);

		assertNotEquals(destination.getBlock(),
			quest.getDestination().getBlock(), "not on the water");
		chestAt(quest.getDestination());
		assertEquals(Material.GRASS_BLOCK, quest.getDestination().getBlock()
			.getRelative(0, -1, 0).getType());
		assertTrue(quest.getDestination().distance(destination) < 32);
	}

	@Test
	void aTreasureBeyondTheWorldBorderIsBuriedInsideIt() {
		final Player player = server.addPlayer();
		world.getWorldBorder().setCenter(0, 0);
		world.getWorldBorder().setSize(200);
		final Location destination = new Location(world, 5000, 64, 5000);

		final Quest quest =
			takeOn(player, QuestObjective.Type.TREASURE, destination);

		assertTrue(isActive(player, quest));
		assertTrue(world.getWorldBorder().isInside(quest.getDestination()));
		chestAt(quest.getDestination());
		assertEquals(1, count(player, Material.FILLED_MAP));
	}

	/** Takes the player to a world all sea, where no place has ground. */
	private Location outAtSea(final Player player) {
		final AsyncChunkWorldMock sea =
			new AsyncChunkWorldMock("sea", Material.WATER);
		server.addWorld(sea);
		player.teleport(sea.getSpawnLocation());
		return new Location(sea, 5000, 64, 5000);
	}

	@Test
	void aTreasureWithNoGroundAnywhereNearOrFarIsGivenUp() {
		final Player player = server.addPlayer();

		final Quest quest =
			takeOn(player, QuestObjective.Type.TREASURE, outAtSea(player));

		assertFalse(isActive(player, quest));
		assertEquals(0, count(player, Material.FILLED_MAP));
	}

	/** Through no fault of the player's: the chain waits for its next go. */
	@Test
	void aChainStepWhoseTrailIsLostKeepsTheChain() {
		final Player player = server.addPlayer();
		final Villager giver =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		profiles.openChain(giver.getUniqueId(), player.getUniqueId(), 3,
			"Far Away");
		final Quest step =
			questTo(QuestObjective.Type.TREASURE, outAtSea(player));
		step.setVillagerUuid(giver.getUniqueId());
		step.setChainStep(2);
		step.setChainLength(3);

		takeOn(player, step);

		assertFalse(isActive(player, step));
		assertNotNull(profiles.chainState(giver.getUniqueId(),
			player.getUniqueId()));
	}

	private void entitiesLoad(final Villager villager) {
		server.getPluginManager().callEvent(new EntitiesLoadEvent(
			villager.getLocation().getChunk(), List.of(villager)));
	}

	private Chest chestAt(final Location destination) {
		assertEquals(Material.CHEST, destination.getBlock().getType());
		return (Chest) destination.getBlock().getState();
	}

	@Test
	void findingTheHiddenVillagerCompletesTheQuest() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.FIND_NPC,
			destination);
		final Villager hidden = hiddenVillagerAt(destination);

		click(player, hidden);

		assertFalse(isActive(player, quest));
		assertFalse(hidden.isValid(), "found, the villager goes home");
	}

	@Test
	void aRewardThatFailsStillSendsTheFoundVillagerHome() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);
		failingXp();

		click(player, hidden);

		assertFalse(hidden.isValid());
	}

	private void failingXp() {
		xp.when(() -> ExperienceAPI.addXP(any(Player.class), anyString(),
			anyInt(), anyString())).thenThrow(new IllegalStateException("no profile"));
	}

	@Test
	void aFragmentIsHandedBackWhenItsRewardFails() {
		final PlayerMock player = server.addPlayer();
		final Villager buyer =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		player.getInventory().setItemInMainHand(StarFragment.create());
		failingXp();

		click(player, buyer);

		assertEquals(1, fragmentsHeldBy(player));
		assertTrue(messages(player).contains(
			"§eThe villager cannot take the fragment just now and hands it back."));
	}

	@Test
	void aFragmentSoldTakesExactlyOneAndPays() {
		final Player player = server.addPlayer();
		final Villager buyer =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		final ItemStack fragments = StarFragment.create();
		fragments.setAmount(2);
		player.getInventory().setItemInMainHand(fragments);

		click(player, buyer);

		assertEquals(1, fragmentsHeldBy(player));
		xp.verify(() -> ExperienceAPI.addXP(eq(player), anyString(),
			eq(Starfall.SELL_XP), anyString()));
	}

	/** Whatever runs on the payment cannot leave it paid for nothing. */
	@Test
	void aFragmentIsTakenBeforeItIsPaidFor() {
		final Player player = server.addPlayer();
		final Villager buyer =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		player.getInventory().setItemInMainHand(StarFragment.create());
		final List<Integer> heldAtPayment = new ArrayList<>();
		xp.when(() -> ExperienceAPI.addXP(any(Player.class), anyString(),
			anyInt(), anyString())).thenAnswer(payment -> {
				heldAtPayment.add(fragmentsHeldBy(player));
				return null;
			});

		click(player, buyer);

		assertEquals(List.of(0), heldAtPayment);
		assertEquals(0, fragmentsHeldBy(player));
	}

	@Test
	void noFragmentInHandIsNothingToPayFor() {
		final Player player = server.addPlayer();
		final Villager buyer =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));

		click(player, buyer);

		xp.verifyNoInteractions();
	}

	private static int fragmentsHeldBy(final Player player) {
		return Arrays.stream(player.getInventory().getContents())
			.filter(Objects::nonNull)
			.filter(StarFragment::isFragment)
			.mapToInt(ItemStack::getAmount)
			.sum();
	}

	@Test
	void aVillagerNotYetNamedBuysAFragmentUnderItsStandInName() {
		final PlayerMock player = server.addPlayer();
		final Villager buyer =
			world.spawn(new Location(world, 0, 64, 0), Villager.class);
		player.getInventory().setItemInMainHand(StarFragment.create());

		click(player, buyer);

		assertTrue(messages(player).stream().anyMatch(message ->
			message.startsWith("§bVillager turns the fragment over")));
	}

	@Test
	void anotherPlayerFindingTheVillagerCompletesNothing() {
		final Player seeker = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(seeker, QuestObjective.Type.FIND_NPC,
			destination);
		final Villager hidden = hiddenVillagerAt(destination);

		click(server.addPlayer(), hidden);

		assertTrue(isActive(seeker, quest));
		assertTrue(hidden.isValid());
	}

	@Test
	void aSecondSeekerFromTheSameGiverStillFindsTheirOwn() {
		final Player first = server.addPlayer();
		final Player second = server.addPlayer();
		final Location firstPlace = new Location(world, 900, 64, 900);
		final Quest firstQuest = takeOn(first, QuestObjective.Type.FIND_NPC,
			firstPlace);
		final Quest secondQuest = takeOn(second, QuestObjective.Type.FIND_NPC,
			new Location(world, -900, 64, 900));
		final UUID giver = UUID.randomUUID();
		firstQuest.setVillagerUuid(giver);
		secondQuest.setVillagerUuid(giver);

		click(first, hiddenVillagerAt(firstPlace));

		assertFalse(isActive(first, firstQuest));
		assertTrue(isActive(second, secondQuest));
	}

	@Test
	void openingTheTreasureChestCompletesTheQuestAndKeepsTheLoot() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.TREASURE,
			destination);

		player.openInventory(chestAt(destination).getInventory());

		assertFalse(isActive(player, quest));
		assertFalse(chestAt(destination).getInventory().isEmpty());
	}

	@Test
	void openingTheTreasureAsHalfOfADoubleChestCompletesTheQuest() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.TREASURE,
			destination);
		final Location beside = destination.clone().add(1, 0, 0);
		beside.getBlock().setType(Material.CHEST);

		openDoubleChest(player, chestAt(beside), chestAt(destination));

		assertFalse(isActive(player, quest));
	}

	/** The mock server joins no chests: the server's double chest stands in. */
	private void openDoubleChest(final Player player, final Chest left,
		final Chest right) {

		final DoubleChest both = mock(DoubleChest.class);
		when(both.getLeftSide()).thenReturn(left);
		when(both.getRightSide()).thenReturn(right);
		final Inventory inventory = mock(Inventory.class);
		when(inventory.getHolder()).thenReturn(both);
		final InventoryView view = mock(InventoryView.class);
		when(view.getTopInventory()).thenReturn(inventory);
		when(view.getPlayer()).thenReturn(player);
		server.getPluginManager().callEvent(new InventoryOpenEvent(view));
	}

	@Test
	void aCompletedQuestIsNamedByItsTitle() {
		final PlayerMock player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.TREASURE, destination);

		player.openInventory(chestAt(destination).getInventory());

		assertTrue(messages(player)
			.contains("§aYou have completed the quest: Far Away"));
	}

	private static List<String> messages(final PlayerMock player) {
		final List<String> said = new ArrayList<>();
		for (String message = player.nextMessage(); message != null;
			message = player.nextMessage()) {
			said.add(message);
		}
		return said;
	}

	@Test
	void aHunterBreakingTheirChestFindsItAllTheSame() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.TREASURE,
			destination);

		server.getPluginManager().callEvent(
			new BlockBreakEvent(destination.getBlock(), player));

		assertFalse(isActive(player, quest));
		xp.verify(() -> ExperienceAPI.addXP(eq(player), eq("MINING"), eq(100),
			anyString()));
	}

	@Test
	void aChestBrokenBySomeoneElseCallsTheHuntOff() {
		final PlayerMock hunter = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(hunter, QuestObjective.Type.TREASURE,
			destination);

		server.getPluginManager().callEvent(
			new BlockBreakEvent(destination.getBlock(), server.addPlayer()));

		assertFalse(isActive(hunter, quest));
		assertEquals(0, count(hunter, Material.FILLED_MAP));
		assertTrue(messages(hunter).stream().anyMatch(m -> m.contains("Far Away")));
		xp.verifyNoInteractions();
	}

	@Test
	void aChestBlownUpCallsTheHuntOff() {
		final Player hunter = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(hunter, QuestObjective.Type.TREASURE,
			destination);

		server.getPluginManager().callEvent(new EntityExplodeEvent(
			world.spawn(destination, Creeper.class), destination,
			new ArrayList<>(List.of(destination.getBlock())), 1.0f,
			ExplosionResult.DESTROY));

		assertFalse(isActive(hunter, quest));
	}

	@Test
	void anotherPlayerOpeningTheChestCompletesNothing() {
		final Player hunter = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(hunter, QuestObjective.Type.TREASURE,
			destination);

		server.addPlayer().openInventory(chestAt(destination).getInventory());

		assertTrue(isActive(hunter, quest));
	}

	@Test
	void theHiddenVillagerIsNeverTakenForAVillageOne() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);

		entitiesLoad(hidden);
		settle();

		assertEquals(0, asked.get(), "no name is asked for");
		assertFalse(profiles.hasProfile(hidden.getUniqueId()));
		assertEquals(Component.text("Hidden NPC", NamedTextColor.GOLD),
			hidden.customName());
	}

	@Test
	void anAbandonedSearchTakesItsVillagerAway() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);

		abandonFirst(player);

		assertFalse(hidden.isValid());
	}

	/** Left behind where its entities were not loaded when the quest ended. */
	@Test
	void aVillagerOfASearchNoLongerOnGoesAsItsEntitiesLoad() {
		final Villager left = world.spawn(new Location(world, 900, 64, 900),
			Villager.class, villager -> QuestTags.tag(villager, new Quest()));

		entitiesLoad(left);

		assertFalse(left.isValid());
		assertFalse(profiles.hasProfile(left.getUniqueId()));
	}

	@Test
	void aVillagerOfASearchStillOnStaysAsItsEntitiesLoad() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);

		entitiesLoad(hidden);

		assertTrue(hidden.isValid());
	}

	@Test
	void aHiddenVillagerKilledIsNoLongerOnRecord() throws IOException {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);

		hidden.remove();
		server.getPluginManager().callEvent(
			new EntityRemoveEvent(hidden, EntityRemoveEvent.Cause.DEATH));
		questSystem.placed().flush();

		assertFalse(Files.readString(placedFile().toPath())
			.contains(hidden.getUniqueId().toString()));
	}

	private File placedFile() {
		return new File(plugin.getDataFolder(), "placed-entities.yml");
	}

	@Test
	void anAbandonedHuntTakesItsChestAndLootAway() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.TREASURE, destination);

		abandonFirst(player);

		assertEquals(Material.AIR, destination.getBlock().getType());
	}

	/** Out where no one is, as the far-off spots a hunt is sent to are. */
	private void unload(final Location where) {
		world.unloadChunk(where.getBlockX() >> 4, where.getBlockZ() >> 4);
		assertFalse(world.isChunkLoaded(where.getBlockX() >> 4,
			where.getBlockZ() >> 4));
	}

	private void chunkLoads(final Location where) {
		server.getPluginManager().callEvent(
			new ChunkLoadEvent(where.getChunk(), false));
	}

	@Test
	void aHuntAbandonedFarAwayTakesItsChestOnceItsChunkLoads() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.TREASURE, destination);
		unload(destination);
		abandonFirst(player);
		chestAt(destination);

		chunkLoads(destination);

		assertEquals(Material.AIR, destination.getBlock().getType());
	}

	@Test
	void aHuntStillOnKeepsItsChestAsItsChunkLoads() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.TREASURE, destination);
		unload(destination);

		chunkLoads(destination);

		chestAt(destination);
	}

	@Test
	void aChestPutWhereAnAbandonedHuntsStoodStays() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.TREASURE, destination);
		putOwnChest(destination);

		abandonFirst(player);

		assertOwnChestStands(destination);
	}

	private void putOwnChest(final Location where) {
		where.getBlock().setType(Material.AIR);
		where.getBlock().setType(Material.CHEST);
		chestAt(where).getInventory().addItem(new ItemStack(Material.DIAMOND, 7));
	}

	private void assertOwnChestStands(final Location where) {
		assertEquals(Material.CHEST, where.getBlock().getType());
		assertTrue(chestAt(where).getInventory()
			.containsAtLeast(new ItemStack(Material.DIAMOND), 7));
	}

	/** As after a crash: the next start sweeps what is on record. */
	private void startAgainWith(final String placed) throws IOException {
		final File file = new File(plugin.getDataFolder(), "placed-entities.yml");
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), placed);
		questsOn(questSystem(), prompt -> "Edric Stone").onEnable();
	}

	/** As after a crash, which ran no cleanup. */
	@Test
	void whatQuestsNoLongerOnLeftIsTakenAsThePlayerJoins() {
		final PlayerMock player = server.addPlayer();
		final Quest kept = takeOn(player, QuestObjective.Type.TREASURE,
			new Location(world, 900, 64, 900));
		final ItemStack leftOver = new ItemStack(Material.FILLED_MAP);
		QuestTags.tag(leftOver, new Quest());
		player.getInventory().addItem(leftOver);

		server.getPluginManager().callEvent(new PlayerJoinEvent(player,
			Component.empty()));

		assertEquals(1, count(player, Material.FILLED_MAP));
		assertEquals(kept.getId(), Arrays.stream(player.getInventory().getContents())
			.map(QuestTags::questIdOf).filter(Objects::nonNull).findFirst()
			.orElseThrow());
		assertEquals(1, count(player, Material.WRITTEN_BOOK), "the log stays too");
	}

	@Test
	void aPlayerWithNoQuestOnJoinsWithoutTheLogBook() {
		final PlayerMock player = server.addPlayer();
		takeOn(player, QuestObjective.Type.TREASURE, new Location(world, 900, 64, 900));
		final ItemStack book = Arrays.stream(player.getInventory().getContents())
			.filter(item -> item != null && item.getType() == Material.WRITTEN_BOOK)
			.findFirst().orElseThrow();
		abandonFirst(player);
		player.getInventory().addItem(book);

		server.getPluginManager().callEvent(new PlayerJoinEvent(player,
			Component.empty()));

		assertEquals(0, count(player, Material.WRITTEN_BOOK));
	}

	/** After a reload their buttons would be items anyone could take. */
	@Test
	void aStopClosesTheDialogueAndQuestLogWindows() {
		final PlayerMock talking = server.addPlayer();
		final PlayerMock reading = server.addPlayer();
		talking.openInventory(DialogueGui.createThinking("Edric Stone", "FARMER"));
		reading.openInventory(QuestLogGui.create(List.of()));

		quests.onDisable();

		assertEquals(InventoryType.CRAFTING, talking.getOpenInventory().getType());
		assertEquals(InventoryType.CRAFTING, reading.getOpenInventory().getType());
	}

	/** As after a start that threw before its quests were set up. */
	@Test
	void aStopAfterAStartThatNeverRanThrowsNothing() {
		final RandomQuestPlugin neverStarted =
			questsOn(questSystem(), prompt -> "Edric Stone");

		assertDoesNotThrow(neverStarted::onDisable);
	}

	private String chestRow(final Location where, final String extra) {
		return "chests:\n- world: " + world.getUID() + "\n  x: "
			+ where.getBlockX() + "\n  y: " + where.getBlockY() + "\n  z: "
			+ where.getBlockZ() + "\n" + extra;
	}

	@Test
	void theStartupSweepTakesOnlyTheChestItRecorded() throws IOException {
		final Location left = new Location(world, 900, 64, 900);
		final Location replaced = new Location(world, -900, 64, 900);
		final Quest quest = new Quest();
		left.getBlock().setType(Material.CHEST);
		final Chest tagged = chestAt(left);
		QuestTags.tag(tagged, quest);
		tagged.update();
		putOwnChest(replaced);

		startAgainWith(chestRow(left, "  quest: " + quest.getId() + "\n")
			+ chestRow(replaced, "  quest: " + quest.getId() + "\n")
				.substring("chests:\n".length()));

		assertEquals(Material.AIR, left.getBlock().getType());
		assertOwnChestStands(replaced);
	}

	/** Recorded before chests were tagged: any chest there is taken. */
	@Test
	void theStartupSweepTakesAChestRecordedWithoutItsQuest() throws IOException {
		final Location left = new Location(world, 900, 64, 900);
		left.getBlock().setType(Material.CHEST);

		startAgainWith(chestRow(left, ""));

		assertEquals(Material.AIR, left.getBlock().getType());
	}

	@Test
	void aDeliveryCompletesOnHandingOverItsPackageAndTakesItsMap() {
		final Player player = server.addPlayer();
		final Villager recipient = villagerNamed("Mira Bloom",
			new Location(world, 40, 64, 40));
		final Quest quest = deliveryTo(player, recipient);
		assertEquals(1, count(player, Material.BUNDLE));
		assertEquals(1, count(player, Material.FILLED_MAP));

		click(player, recipient);

		assertFalse(isActive(player, quest));
		assertEquals(0, count(player, Material.BUNDLE));
		assertEquals(0, count(player, Material.FILLED_MAP));
	}

	/** A chain step, as its giver hands it out. */
	private Quest chainStep(final Player player, final Quest step) {
		final Villager giver =
			villagerNamed("Edric Stone", new Location(world, 0, 64, 0));
		profiles.openChain(giver.getUniqueId(), player.getUniqueId(), 3,
			"Far Away");
		step.setVillagerUuid(giver.getUniqueId());
		step.setChainStep(2);
		step.setChainLength(3);
		return step;
	}

	private boolean chainKept(final Quest step, final Player player) {
		return profiles.chainState(step.getVillagerUuid(),
			player.getUniqueId()) != null;
	}

	/** Through no fault of the player's: the chain waits for its next go. */
	@Test
	void aDeliveryWhoseRecipientDiedEndsAndKeepsTheChain() {
		final PlayerMock player = server.addPlayer();
		final Villager recipient = villagerNamed("Mira Bloom",
			new Location(world, 40, 64, 40));
		final Quest step = chainStep(player, questTo(QuestObjective.Type.DELIVERY,
			recipient.getLocation()));
		step.getObjective().setTarget("Mira Bloom");
		step.setRecipientUuid(recipient.getUniqueId());
		takeOn(player, step);

		recipient.remove();
		server.getPluginManager().callEvent(
			new EntityRemoveEvent(recipient, EntityRemoveEvent.Cause.DEATH));

		assertFalse(isActive(player, step));
		assertTrue(chainKept(step, player));
		assertEquals(0, count(player, Material.BUNDLE));
		assertEquals(0, count(player, Material.FILLED_MAP));
		assertTrue(messages(player).stream().anyMatch(m -> m.contains("Far Away")));
	}

	@Test
	void aSearchWhoseHiddenVillagerDiedEndsAndKeepsTheChain() {
		final PlayerMock player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest step = takeOn(player, chainStep(player,
			questTo(QuestObjective.Type.FIND_NPC, destination)));
		final Villager hidden = hiddenVillagerAt(destination);

		hidden.remove();
		server.getPluginManager().callEvent(
			new EntityRemoveEvent(hidden, EntityRemoveEvent.Cause.DEATH));

		assertFalse(isActive(player, step));
		assertTrue(chainKept(step, player));
		assertEquals(0, count(player, Material.FILLED_MAP));
		assertTrue(messages(player).stream().anyMatch(m -> m.contains("Far Away")));
	}

	private Quest killing(final String target) {
		final Quest quest = questTo(QuestObjective.Type.KILL, null);
		quest.getObjective().setTarget(target);
		quest.getObjective().setAmount(3);
		return quest;
	}

	private static void killed(final Player killer, final Zombie zombie) {
		((LivingEntityMock) zombie).setKiller(killer);
		zombie.damage(100);
	}

	@Test
	void aKillQuestCountsItsPlayersKillsAndIsDoneAtItsCount() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = takeOn(player, killing("ZOMBIE"));
		final Location near = new Location(world, 5, 64, 5);

		killed(player, world.spawn(near, Zombie.class));
		assertEquals(1, collected(player, quest));
		killed(player, world.spawn(near, Zombie.class));
		killed(server.addPlayer(), world.spawn(near, Zombie.class));
		assertEquals(2, collected(player, quest));
		killed(player, world.spawn(near, Zombie.class));

		assertFalse(isActive(player, quest));
		xp.verify(() -> ExperienceAPI.addXP(eq(player), eq("MINING"), eq(100),
			anyString()));
	}

	/** Cancels every event of the type, as a plugin with its own say would. */
	private <T extends Event & Cancellable> void cancelling(final Class<T> type) {
		server.getPluginManager().registerEvent(type, new Listener() { },
			EventPriority.HIGHEST, (listener, event) -> {
				if (type.isInstance(event)) {
					type.cast(event).setCancelled(true);
				}
			}, plugin);
	}

	@Test
	void aDeathAnotherPluginCancelledCountsNoKill() {
		final PlayerMock player = server.addPlayer();
		final Quest quest = takeOn(player, killing("ZOMBIE"));
		cancelling(EntityDeathEvent.class);

		killed(player, world.spawn(new Location(world, 5, 64, 5), Zombie.class));

		assertEquals(0, collected(player, quest));
	}

	@Test
	void aTreasureOpenAnotherPluginCancelledCompletesNothing() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		final Quest quest = takeOn(player, QuestObjective.Type.TREASURE,
			destination);
		cancelling(InventoryOpenEvent.class);

		player.openInventory(chestAt(destination).getInventory());

		assertTrue(isActive(player, quest));
	}

	@Test
	void aChainStepEndedByLeavingTheServerKeepsTheChain() {
		final PlayerMock player = server.addPlayer();
		final Quest step = takeOn(player, chainStep(player, killing("ZOMBIE")));

		player.disconnect();

		assertFalse(isActive(player, step));
		assertTrue(chainKept(step, player));
	}

	@Test
	void aChainStepEndedByAServerStopKeepsTheChain() {
		final Player player = server.addPlayer();
		final Quest step = takeOn(player, chainStep(player, killing("ZOMBIE")));

		quests.onDisable();

		assertFalse(isActive(player, step));
		assertTrue(chainKept(step, player));
	}

	@Test
	void aChainStepGivenUpEndsTheChain() {
		final Player player = server.addPlayer();
		final Quest step = takeOn(player, chainStep(player, killing("ZOMBIE")));

		abandonFirst(player);

		assertFalse(chainKept(step, player));
	}

	@Test
	void aFoundHiddenVillagerTakenAwayEndsNothingMore() {
		final PlayerMock player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.FIND_NPC, destination);
		final Villager hidden = hiddenVillagerAt(destination);
		click(player, hidden);
		messages(player);

		server.getPluginManager().callEvent(
			new EntityRemoveEvent(hidden, EntityRemoveEvent.Cause.PLUGIN));

		assertTrue(messages(player).isEmpty());
	}

	private static void fill(final Player player) {
		for (int slot = 0; slot < player.getInventory().getContents().length;
			slot++) {
			player.getInventory().setItem(slot, new ItemStack(Material.DIRT, 64));
		}
	}

	private List<Material> droppedNear(final Player player) {
		return player.getWorld().getEntitiesByClass(Item.class).stream()
			.filter(item -> item.getLocation().distance(player.getLocation()) < 3)
			.map(item -> item.getItemStack().getType()).toList();
	}

	@Test
	void aDeliveryTakenOnWithFullHandsDropsItsMapAndPackage() {
		final Player player = server.addPlayer();
		fill(player);
		final Villager recipient = villagerNamed("Mira Bloom",
			new Location(world, 40, 64, 40));

		deliveryTo(player, recipient);

		assertTrue(droppedNear(player).containsAll(
			List.of(Material.FILLED_MAP, Material.BUNDLE)));
	}

	@Test
	void aHuntTakenOnWithFullHandsDropsItsMap() {
		final Player player = server.addPlayer();
		fill(player);

		takeOn(player, QuestObjective.Type.TREASURE,
			new Location(world, 900, 64, 900));

		assertTrue(droppedNear(player).contains(Material.FILLED_MAP));
	}

	/** An anvil names a bundle as well as the plugin does. */
	@Test
	void aBundleNamedLikeThePackageDeliversNothing() {
		final Player player = server.addPlayer();
		final Villager recipient = villagerNamed("Mira Bloom",
			new Location(world, 40, 64, 40));
		final Quest quest = deliveryTo(player, recipient);
		player.getInventory().remove(Material.BUNDLE);
		player.getInventory().addItem(GuiItems.item(Material.BUNDLE,
			"§6Sealed Package for Mira Bloom"));

		click(player, recipient);

		assertTrue(isActive(player, quest));
	}

	@Test
	void anEndedHuntTakesOnlyItsOwnMap() {
		final Player player = server.addPlayer();
		takeOn(player, QuestObjective.Type.TREASURE,
			new Location(world, 900, 64, 900));
		final Quest kept = takeOn(player, QuestObjective.Type.TREASURE,
			new Location(world, -900, 64, 900));

		abandonFirst(player);

		assertEquals(1, count(player, Material.FILLED_MAP));
		assertEquals(kept.getId(), Arrays.stream(player.getInventory().getContents())
			.map(QuestTags::questIdOf).filter(Objects::nonNull).findFirst()
			.orElseThrow());
	}

	@Test
	void aCompletedHuntTakesItsMap() {
		final Player player = server.addPlayer();
		final Location destination = new Location(world, 900, 64, 900);
		takeOn(player, QuestObjective.Type.TREASURE, destination);

		player.openInventory(chestAt(destination).getInventory());

		assertEquals(0, count(player, Material.FILLED_MAP));
	}
}
