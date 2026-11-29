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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.Inventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlacedEntityStoreTest {

	@Mock private JavaPlugin plugin;
	@Mock private World world;

	@TempDir
	private Path tempDir;
	private AutoCloseable mocks;
	private File dataFolder;

	@BeforeEach
	void setUp() {
		mocks = MockitoAnnotations.openMocks(this);
		dataFolder = tempDir.toFile();
		when(plugin.getDataFolder()).thenReturn(dataFolder);
		when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
		when(world.getUID()).thenReturn(UUID.randomUUID());
	}

	@AfterEach
	void tearDown() throws Exception {
		mocks.close();
	}

	@Test
	void recordPersistsEntryToDisk() throws Exception {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final Location loc = new Location(world, 100.5, 64, 200.5);

		store.recordChest(loc, UUID.randomUUID());
		store.flush();

		final File file = new File(dataFolder, "placed-entities.yml");
		assertTrue(file.exists());

		final YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
		assertEquals(1, cfg.getList("chests").size());
		assertEquals(0, cfg.getList("hidden-npcs").size());
	}

	@Test
	void forgetRemovesPersistedEntry() throws Exception {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final Location loc = new Location(world, 100.5, 64, 200.5);

		store.recordChest(loc, UUID.randomUUID());
		store.forget(PlacedEntityStore.Kind.CHEST, loc);
		store.flush();

		final File file = new File(dataFolder, "placed-entities.yml");
		final YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
		assertEquals(0, cfg.getList("chests").size());
	}

	@Test
	void entriesRoundTripAcrossInstances() throws Exception {
		final PlacedEntityStore first = new PlacedEntityStore(plugin);
		final Location chestLoc = new Location(world, 100.5, 64, 200.5);
		final Location npcLoc = new Location(world, 50.5, 70, 150.5);
		first.recordChest(chestLoc, UUID.randomUUID());
		first.recordHiddenNpc(npcLoc, UUID.randomUUID());
		first.flush();

		final PlacedEntityStore second = new PlacedEntityStore(plugin);
		final File file = new File(dataFolder, "placed-entities.yml");
		final YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
		assertEquals(1, cfg.getList("chests").size());
		assertEquals(1, cfg.getList("hidden-npcs").size());

		// Round-trip does not lose coordinates even after reload
		second.forget(PlacedEntityStore.Kind.CHEST, chestLoc);
		second.flush();
		final YamlConfiguration reloaded = YamlConfiguration.loadConfiguration(file);
		assertEquals(0, reloaded.getList("chests").size());
		assertEquals(1, reloaded.getList("hidden-npcs").size());
	}

	@Test
	void aMalformedEntryIsDroppedOnLoad() throws Exception {
		final File file = new File(dataFolder, "placed-entities.yml");
		Files.writeString(file.toPath(), "chests:\n- world: nonsense\n"
			+ "  x: 1\n  y: 2\n  z: 3\n");

		new PlacedEntityStore(plugin).flush();

		assertTrue(YamlConfiguration.loadConfiguration(file).getList("chests")
			.isEmpty());
	}

	@Test
	void aSweepAlsoDropsTheEntriesItCouldNotRead() throws Exception {
		final File file = new File(dataFolder, "placed-entities.yml");
		Files.writeString(file.toPath(), "chests:\n- world: nonsense\n"
			+ "  x: 1\n  y: 2\n  z: 3\nhidden-npcs:\n- loose\n");
		final PlacedEntityStore store = new PlacedEntityStore(plugin);

		store.sweepOrphans();
		store.flush();

		final YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
		assertTrue(saved.getList("chests").isEmpty());
		assertTrue(saved.getList("hidden-npcs").isEmpty());
	}

	/** One placed beside it shares its inventory: that half's loot stays. */
	@Test
	void removingAChestClearsOnlyItsOwnHalfOfADoubleChest() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID questId = UUID.randomUUID();
		final Location loc = new Location(world, 100.5, 64, 200.5);
		final Inventory own = mock(Inventory.class);
		final Inventory shared = mock(Inventory.class);
		final Chest chest = questChest(questId, own, shared);
		final Block block = mock(Block.class);
		when(block.getState()).thenReturn(chest);
		when(world.getBlockAt(loc)).thenReturn(block);
		when(world.isChunkLoaded(6, 12)).thenReturn(true);
		store.recordChest(loc, questId);

		store.removeChest(loc, questId);

		verify(own).clear();
		verify(shared, never()).clear();
		verify(block).setType(Material.AIR);
	}

	/** Its ground is still loading: the chest is nowhere yet. */
	@Test
	void aQuestWhoseChestWasNeverPlacedTouchesNoBlock() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);

		store.removeChest(new Location(world, 100.5, 64, 200.5),
			UUID.randomUUID());

		verify(world, never()).getBlockAt(any(Location.class));
		verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
	}

	/** Loading it would stall the server: the startup sweep takes it. */
	@Test
	void aChestWhoseChunkIsNotLoadedStaysOnRecord() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID questId = UUID.randomUUID();
		final Location loc = new Location(world, 100.5, 64, 200.5);
		store.recordChest(loc, questId);

		store.removeChest(loc, questId);

		verify(world, never()).getBlockAt(any(Location.class));
		verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
		store.flush();
		assertEquals(1, YamlConfiguration.loadConfiguration(
			new File(dataFolder, "placed-entities.yml")).getList("chests").size());
	}

	private static Chest questChest(final UUID questId, final Inventory own,
		final Inventory shared) {

		final PersistentDataContainer data = mock(PersistentDataContainer.class);
		when(data.get(any(NamespacedKey.class), eq(PersistentDataType.STRING)))
			.thenReturn(questId.toString());
		final Chest chest = mock(Chest.class);
		when(chest.getPersistentDataContainer()).thenReturn(data);
		when(chest.getBlockInventory()).thenReturn(own);
		when(chest.getInventory()).thenReturn(shared);
		return chest;
	}

	private List<?> savedHiddenNpcs(final PlacedEntityStore store) {
		store.flush();
		return YamlConfiguration.loadConfiguration(
			new File(dataFolder, "placed-entities.yml")).getList("hidden-npcs");
	}

	@Test
	void aLoadedHiddenVillagerIsRemovedAndForgotten() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final Villager hidden = mock(Villager.class);
		final UUID hiddenId = UUID.randomUUID();
		final Location loc = new Location(world, 50.5, 70, 150.5);
		store.recordHiddenNpc(loc, hiddenId);

		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			bukkit.when(() -> Bukkit.getEntity(hiddenId)).thenReturn(hidden);
			store.removeHiddenNpc(loc);
		}

		verify(hidden).remove();
		assertTrue(savedHiddenNpcs(store).isEmpty());
	}

	/** Its entities load later, and the villager goes then. */
	@Test
	void aHiddenVillagerNotLoadedStaysOnRecord() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID hiddenId = UUID.randomUUID();
		final Location loc = new Location(world, 50.5, 70, 150.5);
		store.recordHiddenNpc(loc, hiddenId);

		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			store.removeHiddenNpc(loc);
		}

		final List<?> kept = savedHiddenNpcs(store);
		assertEquals(1, kept.size());
		assertEquals(hiddenId.toString(), ((Map<?, ?>) kept.get(0)).get("entity"));
	}

	/**
	 * Tagged with a quest no longer on, the villager goes whenever its
	 * entities load, so the next start keeps no row for it.
	 */
	@Test
	void theStartupSweepDropsAHiddenVillagerNotLoaded() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		store.recordHiddenNpc(new Location(world, 50.5, 70, 150.5),
			UUID.randomUUID());

		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			bukkit.when(() -> Bukkit.getWorld(world.getUID())).thenReturn(world);
			store.sweepOrphans();
		}

		assertTrue(savedHiddenNpcs(store).isEmpty());
	}

	/** A removal is heard of at once, and the villager forgotten then. */
	@Test
	void aHiddenVillagerForgottenAsItIsRemovedIsRemovedAndForgotten() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID hiddenId = UUID.randomUUID();
		final Villager hidden = forgottenOnRemoval(store, hiddenId);
		final Location loc = new Location(world, 50.5, 70, 150.5);
		store.recordHiddenNpc(loc, hiddenId);

		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			bukkit.when(() -> Bukkit.getEntity(hiddenId)).thenReturn(hidden);
			store.removeHiddenNpc(loc);
		}

		verify(hidden).remove();
		assertTrue(savedHiddenNpcs(store).isEmpty());
	}

	@Test
	void theStartupSweepRemovesAHiddenVillagerForgottenAsItIsRemoved() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID hiddenId = UUID.randomUUID();
		final Villager hidden = forgottenOnRemoval(store, hiddenId);
		store.recordHiddenNpc(new Location(world, 50.5, 70, 150.5), hiddenId);

		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			bukkit.when(() -> Bukkit.getWorld(world.getUID())).thenReturn(world);
			bukkit.when(() -> Bukkit.getEntity(hiddenId)).thenReturn(hidden);
			assertEquals(1, store.sweepOrphans());
		}

		verify(hidden).remove();
	}

	private static Villager forgottenOnRemoval(final PlacedEntityStore store,
		final UUID hiddenId) {

		final Villager hidden = mock(Villager.class);
		doAnswer(call -> {
			store.forgetHiddenNpc(hiddenId);
			return null;
		}).when(hidden).remove();
		return hidden;
	}

	@Test
	void aHiddenVillagerGoneIsForgottenByItsId() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID hiddenId = UUID.randomUUID();
		store.recordHiddenNpc(new Location(world, 50.5, 70, 150.5), hiddenId);

		store.forgetHiddenNpc(hiddenId);

		assertTrue(savedHiddenNpcs(store).isEmpty());
	}

	/** Rows from before the villager's id was kept: found by name nearby. */
	@Test
	void aHiddenVillagerRecordedWithoutItsIdIsSweptByItsName() throws Exception {
		final File file = new File(dataFolder, "placed-entities.yml");
		Files.writeString(file.toPath(), "hidden-npcs:\n- world: "
			+ world.getUID() + "\n  x: 50\n  y: 70\n  z: 150\n");
		final Villager hidden = mock(Villager.class);
		when(hidden.getCustomName()).thenReturn("§6Hidden NPC: Hidden NPC");
		when(world.getNearbyEntities(any(Location.class), anyDouble(),
			anyDouble(), anyDouble())).thenReturn(List.of(hidden));
		final PlacedEntityStore store = new PlacedEntityStore(plugin);

		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			bukkit.when(() -> Bukkit.getWorld(world.getUID())).thenReturn(world);
			assertEquals(1, store.sweepOrphans());
		}

		verify(hidden).remove();
		assertTrue(savedHiddenNpcs(store).isEmpty());
	}
	@Test
	void aCaravanLeftByACrashIsSweptAtStartup() throws Exception {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID traderId = UUID.randomUUID();
		final Villager trader = mock(Villager.class);
		store.recordCaravan(new Location(world, 10.5, 64, 20.5), traderId);
		store.flush();

		final PlacedEntityStore restarted = new PlacedEntityStore(plugin);
		try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
			bukkit.when(() -> Bukkit.getWorld(world.getUID())).thenReturn(world);
			bukkit.when(() -> Bukkit.getEntity(traderId)).thenReturn(trader);
			assertEquals(1, restarted.sweepOrphans());
		}

		verify(trader).remove();
		assertTrue(savedCaravans(restarted).isEmpty());
	}

	@Test
	void aCaravanEntityGoneIsForgottenByItsId() {
		final PlacedEntityStore store = new PlacedEntityStore(plugin);
		final UUID llamaId = UUID.randomUUID();
		store.recordCaravan(new Location(world, 10.5, 64, 20.5), llamaId);

		store.forgetCaravan(llamaId);

		assertTrue(savedCaravans(store).isEmpty());
	}

	private List<?> savedCaravans(final PlacedEntityStore store) {
		store.flush();
		return YamlConfiguration.loadConfiguration(
			new File(dataFolder, "placed-entities.yml")).getList("caravans");
	}
}
