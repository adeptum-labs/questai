package com.adeptum.questai.craft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.adeptum.questai.fortify.VillageWorksStore;
import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.reputation.Standings;
import com.adeptum.questai.reputation.VillageReputationStore;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.MemoryEvent;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The counter must never take a price it cannot fill, and never fill one
 * it has not taken; what it hands over is remembered and earns standing.
 */
class VillageCommissionsTest {

	private static final UUID SMITH = UUID.randomUUID();

	private ServerMock server;
	private CommissionStore store;
	private VillagerProfileStore profiles;
	private Standings standings;
	private VillageCommissions commissions;
	private String row;
	private Path folder;
	private JavaPlugin plugin;
	private VillageRegistry registry;

	@BeforeEach
	void setUp(@TempDir final Path folder) {
		server = MockBukkit.mock();
		this.folder = folder;
		plugin = mock(JavaPlugin.class);
		when(plugin.getDataFolder()).thenReturn(folder.toFile());
		when(plugin.getConfig()).thenReturn(new YamlConfiguration());
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);
		when(plugin.getLogger()).thenReturn(quiet);

		final World world = server.addSimpleWorld("village");
		registry = new VillageRegistry(plugin, 64.0);
		row = registry.claim(new Location(world, 10, 64, 20), "Harrowdale").id();
		standings = new Standings(registry, new VillageReputationStore(plugin));
		profiles = mock(VillagerProfileStore.class);
		store = new CommissionStore(plugin);
		final CommissionDesk desk = new CommissionDesk(store,
			mock(VillageWorksStore.class), standings);
		commissions = new VillageCommissions(plugin, store, desk, registry,
			profiles, new MobForge(MockBukkit.createMockPlugin()), standings);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	/** Arrows: flint 16, feathers 16, logs 8. */
	private static void payFor(final PlayerMock player) {
		player.getInventory().addItem(new ItemStack(Material.FLINT, 16));
		player.getInventory().addItem(new ItemStack(Material.FEATHER, 16));
		player.getInventory().addItem(new ItemStack(Material.OAK_LOG, 8));
	}

	private void orderArrows(final PlayerMock player) {
		commissions.order(player, row, SMITH,
			Commission.QUIVER_OF_ARROWS.name());
	}

	private static int count(final PlayerMock player, final Material material) {
		int total = 0;
		for (final ItemStack item : player.getInventory().getContents()) {
			if (item != null && item.getType() == material) {
				total += item.getAmount();
			}
		}
		return total;
	}

	@Test
	void thePriceIsTakenAndTheWorkBegins() {
		final PlayerMock player = server.addPlayer();
		payFor(player);
		orderArrows(player);

		assertNotNull(store.get(row, player.getUniqueId()));
		assertEquals(0, count(player, Material.FLINT));
		assertEquals(0, count(player, Material.FEATHER));
		assertEquals(0, count(player, Material.OAK_LOG));
	}

	@Test
	void aPlayerWhoTurnsUpShortKeepsWhatTheyCarry() {
		final PlayerMock player = server.addPlayer();
		player.getInventory().addItem(new ItemStack(Material.FLINT, 16));
		player.getInventory().addItem(new ItemStack(Material.FEATHER, 4));
		orderArrows(player);

		assertNull(store.get(row, player.getUniqueId()),
			"no order should be taken that cannot be paid for");
		assertEquals(16, count(player, Material.FLINT));
		assertEquals(4, count(player, Material.FEATHER));
	}

	@Test
	void aSecondOrderIsRefusedWhileOneIsOnTheBench() {
		final PlayerMock player = server.addPlayer();
		payFor(player);
		orderArrows(player);
		payFor(player);
		orderArrows(player);

		assertEquals(16, count(player, Material.FLINT),
			"the second price should not have been taken");
	}

	@Test
	void aSecondOrderIsRefusedOutLoud() {
		final PlayerMock player = server.addPlayer();
		payFor(player);
		orderArrows(player);
		player.nextMessage();

		orderArrows(player);

		assertEquals("\u00a77The bench is still busy with your last order.",
			player.nextMessage());
	}

	@Test
	void anOrderOverOneNobodyCanReadIsRefusedAndTakesNothing()
		throws Exception {

		final PlayerMock player = server.addPlayer();
		Files.writeString(folder.resolve("village-commissions.yml"),
			"commissions:\n  " + row + ":\n    " + player.getUniqueId()
				+ ":\n      commission: A_PIECE_WE_NO_LONGER_MAKE\n");
		store = new CommissionStore(plugin);
		commissions = new VillageCommissions(plugin, store,
			new CommissionDesk(store, mock(VillageWorksStore.class), standings),
			registry, profiles, mock(MobForge.class), standings);
		payFor(player);

		orderArrows(player);

		assertEquals(16, count(player, Material.FLINT));
		assertEquals("\u00a77Nobody can make out what your last order was,"
			+ " so the bench takes on no other.", player.nextMessage());
	}

	@Test
	void anUnfinishedPieceIsNotHandedOver() {
		final PlayerMock player = server.addPlayer();
		payFor(player);
		orderArrows(player);
		commissions.collect(player, row);

		assertEquals(0, count(player, Material.ARROW));
		assertNotNull(store.get(row, player.getUniqueId()),
			"the bench should not be cleared before the piece is done");
	}

	@Test
	void aFinishedPieceIsHandedOverAndTheBenchCleared() {
		final PlayerMock player = server.addPlayer();
		store.place(row, player.getUniqueId(), new CommissionOrder(
			Commission.QUIVER_OF_ARROWS.name(), SMITH, 0L, 1L));

		commissions.collect(player, row);

		assertEquals(64, count(player, Material.ARROW));
		assertNull(store.get(row, player.getUniqueId()));
	}

	@Test
	void aFilledCommissionIsRememberedAndRaisesTheStanding() {
		final PlayerMock player = server.addPlayer();
		store.place(row, player.getUniqueId(), new CommissionOrder(
			Commission.QUIVER_OF_ARROWS.name(), SMITH, 0L, 1L));

		commissions.collect(player, row);

		verify(profiles).recordEvent(SMITH, player.getUniqueId(),
			MemoryEvent.Type.COMMISSION_FILLED,
			Commission.QUIVER_OF_ARROWS.getDisplayName());
		assertEquals(3, standings.of(row, player.getUniqueId()));
	}

	@Test
	void gearIsHandedOverEnchantedAndNamed() {
		final PlayerMock player = server.addPlayer();
		store.place(row, player.getUniqueId(), new CommissionOrder(
			Commission.KEEN_BLADE.name(), SMITH, 0L, 1L));

		commissions.collect(player, row);

		final ItemStack blade = player.getInventory().getItem(0);
		assertEquals(Material.IRON_SWORD, blade.getType());
		assertEquals(3, blade.getEnchantmentLevel(Enchantment.SHARPNESS));
		assertEquals("\u00a7fKeen Blade", blade.getItemMeta().getDisplayName());
	}

	@Test
	void theMasterworkIsAWhetstone() {
		final PlayerMock player = server.addPlayer();
		store.place(row, player.getUniqueId(), new CommissionOrder(
			Commission.CRAFTSMANS_WHETSTONE.name(), SMITH, 0L, 1L));

		commissions.collect(player, row);

		assertTrue(CraftsmansWhetstone.isWhetstone(
			player.getInventory().getItem(0)));
	}

	@Test
	void aPieceCannotBeCollectedTwice() {
		final PlayerMock player = server.addPlayer();
		store.place(row, player.getUniqueId(), new CommissionOrder(
			Commission.QUIVER_OF_ARROWS.name(), SMITH, 0L, 1L));

		commissions.collect(player, row);
		commissions.collect(player, row);

		assertEquals(64, count(player, Material.ARROW),
			"a stale screen should not pay out a second time");
	}
}
