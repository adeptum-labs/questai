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

package com.adeptum.questai.teleport;

import com.adeptum.questai.utility.AsyncChunkWorldMock;
import com.adeptum.questai.village.NamedVillage;
import com.adeptum.questai.village.VillageRegistry;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * A stone carries the village id it was bound to on the day it was handed
 * over, and never learns that its village has since been taken into another.
 * Every book the teleport package keeps has therefore to be filed under the
 * id that is still standing rather than the one on the item, or a stone in a
 * pocket writes a row nothing will ever look at again while the living
 * village goes on believing its own stone is out there.
 */
class VillageTeleportStonesTest {

	private static final double RADIUS = 64.0;

	@TempDir
	private Path tempDir;

	private ServerMock server;
	private AsyncChunkWorldMock world;
	private VillageRegistry registry;
	private TeleportStoneStore store;
	private VillageTeleportStones stones;
	private JavaPlugin plugin;
	/** Whether loading a chunk throws at once, as a broken server may. */
	private boolean refusingLoads;
	/** Whether a chunk load comes back empty, as a cancelled one does. */
	private boolean cancellingLoads;
	/** How many chunk loads have been asked for. */
	private int loadsAsked;

	/** The row that kept its name, and the one it took in. */
	private NamedVillage survivor;
	private String absorbedId;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		world = new AsyncChunkWorldMock("stone-test") {
			@Override
			public CompletableFuture<Chunk> getChunkAtAsync(final int x,
				final int z, final boolean generate, final boolean urgent) {

				loadsAsked++;
				if (refusingLoads) {
					throw new IllegalStateException("the chunk system is down");
				}
				if (cancellingLoads) {
					return CompletableFuture.completedFuture(null);
				}
				return super.getChunkAtAsync(x, z, generate, urgent);
			}
		};
		server.addWorld(world);

		plugin = mock(JavaPlugin.class);
		when(plugin.isEnabled()).thenReturn(true);
		when(plugin.getServer()).thenReturn(server);
		when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);
		when(plugin.getLogger()).thenReturn(quiet);
		when(plugin.getConfig()).thenReturn(new YamlConfiguration());

		registry = new VillageRegistry(plugin, RADIUS);
		survivor = registry.claim(at(0, 0), "Woldmere Hamlets");
		final NamedVillage absorbed = registry.claim(
			at(30, 0), "Larkspur Hollow");
		absorbedId = absorbed.id();
		registry.absorb(absorbedId, survivor.id());

		store = new TeleportStoneStore(plugin);
		stones = new VillageTeleportStones(plugin, registry, store);
	}

	private void use(final PlayerMock player, final ItemStack stone) {
		stones.onPlayerInteract(new PlayerInteractEvent(player,
			Action.RIGHT_CLICK_AIR, stone, null, BlockFace.SELF,
			EquipmentSlot.HAND));
	}

	@Test
	void aStoneTakesItsHolderHomeOnceTheVillageGroundHasLoaded() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		final ItemStack stone =
			VillageTeleportStone.create(survivor.id(), "Woldmere Hamlets", 120);
		world.holdChunkLoads();

		use(player, stone);
		assertEquals(900, player.getLocation().getBlockX(), "not yet");
		use(player, stone);
		world.finishChunkLoads();

		assertEquals(0, player.getLocation().getBlockX());
		assertEquals(AsyncChunkWorldMock.GROUND_Y + 1,
			player.getLocation().getBlockY());
		player.teleport(at(900, 900));
		use(player, stone);
		assertEquals(900, player.getLocation().getBlockX(), "the stone is cold");
	}

	private ItemStack homeStone() {
		return VillageTeleportStone.create(survivor.id(), "Woldmere Hamlets", 120);
	}

	@Test
	void aStoneUsedByOneWhoDiesWhileItsVillageLoadsStaysWarm() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		world.holdChunkLoads();
		use(player, homeStone());

		player.setHealth(0);
		world.finishChunkLoads();
		assertEquals(900, player.getLocation().getBlockX(), "the dead go nowhere");
		player.respawn();
		player.teleport(at(900, 900));
		use(player, homeStone());

		assertEquals(0, player.getLocation().getBlockX(), "ready to use again");
	}

	@Test
	void aStoneWhoseVillageGroundIsNotLoadedTakesNoOneAnywhere() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		cancellingLoads = true;
		use(player, homeStone());

		cancellingLoads = false;
		assertEquals(900, player.getLocation().getBlockX(), "nowhere to land");
		use(player, homeStone());

		assertEquals(0, player.getLocation().getBlockX(), "ready to use again");
	}

	@Test
	void aStoneTakesNoOneAnywhereOnceStoppedWhileItsVillageLoads() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		world.holdChunkLoads();
		use(player, homeStone());

		when(plugin.isEnabled()).thenReturn(false);
		world.finishChunkLoads();

		assertEquals(900, player.getLocation().getBlockX());
	}

	@Test
	void aJourneyRefusedLeavesTheStoneWarm() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		final Listener refusing = new Listener() {
			@EventHandler
			public void onTeleport(final PlayerTeleportEvent event) {
				event.setCancelled(true);
			}
		};
		server.getPluginManager().registerEvents(refusing,
			MockBukkit.createMockPlugin());
		use(player, homeStone());

		HandlerList.unregisterAll(refusing);
		use(player, homeStone());

		assertEquals(0, player.getLocation().getBlockX(), "ready to use again");
	}

	/** A plugin guarding the land the player stands on said no. */
	@Test
	void aStoneUseAnotherPluginRefusedTakesNoOneAnywhere() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		final PlayerInteractEvent refused = new PlayerInteractEvent(player,
			Action.RIGHT_CLICK_AIR, homeStone(), null, BlockFace.SELF,
			EquipmentSlot.HAND);
		refused.setCancelled(true);

		stones.onPlayerInteract(refused);

		assertEquals(900, player.getLocation().getBlockX());
	}

	@Test
	void aLoadThatThrowsLeavesTheStoneFreeToTryAgain() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		refusingLoads = true;
		assertDoesNotThrow(() -> use(player, homeStone()));

		refusingLoads = false;
		use(player, homeStone());

		assertEquals(0, player.getLocation().getBlockX());
	}

	private static String actionBarOf(final PlayerMock player) {
		final Component line = player.nextActionBar();
		return line == null ? null
			: PlainTextComponentSerializer.plainText().serialize(line);
	}

	@Test
	void aStoneWhoseVillageCannotBeReachedSaysSo() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		cancellingLoads = true;

		use(player, homeStone());

		assertEquals("The way home will not open just now.", actionBarOf(player));
	}

	@Test
	void aJourneyRefusedSaysSo() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		server.getPluginManager().registerEvents(new Listener() {
			@EventHandler
			public void onTeleport(final PlayerTeleportEvent event) {
				event.setCancelled(true);
			}
		}, MockBukkit.createMockPlugin());

		use(player, homeStone());

		assertEquals("Something holds you where you stand.", actionBarOf(player));
	}

	@Test
	void aPlayerWhoLeftWhileTheirVillageLoadedCanUseTheStoneOnReturn() {
		final PlayerMock player = server.addPlayer();
		player.teleport(at(900, 900));
		world.holdChunkLoads();
		use(player, homeStone());

		stones.onPlayerQuit(new PlayerQuitEvent(player, Component.empty(),
			PlayerQuitEvent.QuitReason.DISCONNECTED));
		use(player, homeStone());

		assertEquals(2, loadsAsked, "a journey still pending on one who left");
	}

	@Test
	void aStoneOfAVillageNoLongerKnownIsNotTakenOntoTheBooks() {
		final PlayerMock player = server.addPlayer();

		use(player, VillageTeleportStone.create("world_5_5", "Gone", 120));

		assertFalse(store.issued("world_5_5"));
		assertEquals("The bond has faded.", actionBarOf(player));
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private Location at(final double x, final double z) {
		return new Location(world, x, 64, z);
	}

	/** A stone bound to the row that was taken in. */
	private ItemStack absorbedStone() {
		return VillageTeleportStone.create(absorbedId, "Larkspur Hollow", 120);
	}

	/** The removal of an item entity carrying this stone, for this reason. */
	private EntityRemoveEvent removalOf(final ItemStack stack,
		final EntityRemoveEvent.Cause cause) {

		final Item entity = mock(Item.class);
		when(entity.getItemStack()).thenReturn(stack);
		final EntityRemoveEvent event = mock(EntityRemoveEvent.class);
		when(event.getEntity()).thenReturn(entity);
		when(event.getCause()).thenReturn(cause);
		return event;
	}

	@Test
	void aStoneBoundToAnAbsorbedRowStillCountsAgainstItsVillage() {
		final PlayerMock player = server.addPlayer();
		store.issue(survivor.id(), player.getUniqueId());

		assertTrue(stones.stoneIssued(absorbedId),
			"the village whose stone this is must not be offered a second");
	}

	@Test
	void aDroppedStoneBoundToAnAbsorbedRowBlocksItsVillageFromAnother() {
		world.dropItem(at(0, 0), absorbedStone());

		assertTrue(stones.stoneIssued(survivor.id()),
			"the stone lying there is the living village's own");
		assertTrue(store.issued(survivor.id()));
	}

	@Test
	void destroyingAStoneBoundToAnAbsorbedRowFreesItsVillage() {
		final PlayerMock player = server.addPlayer();
		store.issue(survivor.id(), player.getUniqueId());

		stones.onEntityRemove(
			removalOf(absorbedStone(), EntityRemoveEvent.Cause.DESPAWN));

		assertFalse(store.issued(survivor.id()),
			"a destroyed stone has to free the village that issued it");
		assertFalse(stones.stoneIssued(survivor.id()));
	}

	@Test
	void anItemPickedUpIsStillNotADestroyedStone() {
		final PlayerMock player = server.addPlayer();
		store.issue(survivor.id(), player.getUniqueId());

		stones.onEntityRemove(
			removalOf(absorbedStone(), EntityRemoveEvent.Cause.PICKUP));

		assertTrue(store.issued(survivor.id()));
	}

	@Test
	void aStoneFoundOnAJoiningPlayerIsNotFiledUnderARetiredId() {
		final PlayerMock player = server.addPlayer();
		player.getInventory().addItem(absorbedStone());
		final PlayerJoinEvent join = mock(PlayerJoinEvent.class);
		when(join.getPlayer()).thenReturn(player);

		stones.onPlayerJoin(join);

		assertTrue(store.issued(survivor.id()),
			"the living village has to be told its stone is out there");
		assertFalse(store.issued(absorbedId),
			"a row keyed to a retired id is one nothing will ever fold away");
		assertEquals(player.getUniqueId(),
			StoneRecords.holder(store, tempDir, survivor.id()));
	}

	@Test
	void aStoneHandedOutForAnAbsorbedRowIsBoundToTheLivingOne() {
		final PlayerMock player = server.addPlayer();

		stones.grant(player, absorbedId);

		final ItemStack granted = player.getInventory().getItem(0);
		assertEquals(survivor.id(), VillageTeleportStone.rowIdOf(granted));
		assertTrue(store.issued(survivor.id()));
		assertFalse(store.issued(absorbedId));
	}

	@Test
	void anIdThatWasNeverAbsorbedIsLeftExactlyAsItIs() {
		final PlayerMock player = server.addPlayer();

		stones.grant(player, survivor.id());

		assertEquals(survivor.id(),
			VillageTeleportStone.rowIdOf(player.getInventory().getItem(0)));
		assertTrue(stones.stoneIssued(survivor.id()));

		stones.onEntityRemove(removalOf(
			VillageTeleportStone.create(survivor.id(), survivor.name(), 120),
			EntityRemoveEvent.Cause.DISCARD));
		assertFalse(store.issued(survivor.id()));
	}
}
