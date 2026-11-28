package com.adeptum.questai.reputation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VillageReputationStoreTest {

	private static final String ROW = "world_100_100";
	private static final UUID PLAYER = UUID.randomUUID();
	private static final long NOON = 1_700_000_000_000L;
	private static final long TWO_HOURS = 2L * 60 * 60 * 1000;

	private static JavaPlugin pluginIn(final Path folder) {
		final JavaPlugin plugin = mock(JavaPlugin.class);
		when(plugin.getDataFolder()).thenReturn(folder.toFile());
		// Anonymous and detached so the malformed-row warning this suite
		// deliberately provokes does not land in the build log
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);
		when(plugin.getLogger()).thenReturn(quiet);
		return plugin;
	}

	@Test
	void strangersStartAtZero(@TempDir final Path folder) {
		assertEquals(0,
			new VillageReputationStore(pluginIn(folder)).get(ROW, PLAYER));
	}

	@Test
	void deedsAccumulateAndSurviveAReload(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, 5, NOON);
		store.adjustAt(ROW, PLAYER, 10, NOON);
		store.flush();

		final VillageReputationStore reloaded =
			new VillageReputationStore(pluginIn(folder));
		assertEquals(15, reloaded.getAt(ROW, PLAYER, NOON));
	}

	@Test
	void standingIsClampedAtBothEnds(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		assertEquals(-100, store.adjustAt(ROW, PLAYER, -250, NOON));
		assertEquals(100, store.adjustAt(ROW, PLAYER, 500, NOON));
	}

	@Test
	void grudgesMendWhileNobodyIsLooking(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, -10, NOON);

		assertEquals(-7, store.getAt(ROW, PLAYER, NOON + 3 * TWO_HOURS));
		// Reading never writes; the stored value still mends from NOON
		assertEquals(-6, store.getAt(ROW, PLAYER, NOON + 4 * TWO_HOURS));
	}

	@Test
	void adjustingMendsFirstThenApplies(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, -10, NOON);

		assertEquals(-2,
			store.adjustAt(ROW, PLAYER, 5, NOON + 3 * TWO_HOURS));
	}

	@Test
	void separateVillagesAndPlayersKeepSeparateLedgers(
		@TempDir final Path folder) {

		final UUID other = UUID.randomUUID();
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, 20, NOON);
		store.adjustAt("world_500_500", PLAYER, -20, NOON);

		assertEquals(20, store.getAt(ROW, PLAYER, NOON));
		assertEquals(-20, store.getAt("world_500_500", PLAYER, NOON));
		assertEquals(0, store.getAt(ROW, other, NOON));
	}

	@Test
	void oneMalformedEntryDoesNotPoisonTheRest(@TempDir final Path folder)
		throws Exception {

		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, 7, NOON);
		store.flush();

		final File file = new File(folder.toFile(), "village-reputation.yml");
		final String text = Files.readString(file.toPath());
		Files.writeString(file.toPath(), text
			+ "\n  broken:\n    " + UUID.randomUUID()
			+ ":\n      value: not-a-number\n      at: 1\n");

		final VillageReputationStore reloaded =
			new VillageReputationStore(pluginIn(folder));
		assertEquals(7, reloaded.getAt(ROW, PLAYER, NOON));
		assertEquals(0, reloaded.getAt("broken", PLAYER, NOON));
	}

	@Test
	void oneBadEntryCostsTheRestOfItsVillageNothing(@TempDir final Path folder)
		throws Exception {

		final UUID broken = UUID.randomUUID();
		final UUID newcomer = UUID.randomUUID();
		Files.writeString(folder.resolve("village-reputation.yml"),
			"reputation:\n  " + ROW + ":\n"
				+ "    " + broken + ":\n      value: not-a-number\n      at: 1\n"
				+ "    " + PLAYER + ":\n      value: 9\n      at: " + NOON + "\n");

		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		assertEquals(9, store.getAt(ROW, PLAYER, NOON));
		store.adjustAt(ROW, newcomer, 3, NOON);
		store.flush();

		final VillageReputationStore reloaded =
			new VillageReputationStore(pluginIn(folder));
		assertEquals(9, reloaded.getAt(ROW, PLAYER, NOON));
		assertEquals(3, reloaded.getAt(ROW, newcomer, NOON));
		assertEquals(0, reloaded.getAt(ROW, broken, NOON));
	}

	@Test
	void aMalformedRowIsKeptThroughASave(@TempDir final Path folder)
		throws Exception {

		final Path file = folder.resolve("village-reputation.yml");
		final String broken = UUID.randomUUID().toString();
		Files.writeString(file, "reputation:\n  broken:\n    " + broken
			+ ":\n      value: not-a-number\n      at: 1\n");

		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, 4, NOON);
		store.flush();

		final YamlConfiguration saved =
			YamlConfiguration.loadConfiguration(file.toFile());
		assertEquals("not-a-number",
			saved.getString("reputation.broken." + broken + ".value"));
		assertEquals(4,
			saved.getInt("reputation." + ROW + "." + PLAYER + ".value"));
	}

	@Test
	void aBadEntryGoesWithTheVillageMergedAway(@TempDir final Path folder)
		throws Exception {

		final Path file = folder.resolve("village-reputation.yml");
		Files.writeString(file, "reputation:\n  hawthorn:\n    "
			+ UUID.randomUUID() + ":\n      value: not-a-number\n");
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));

		store.mergeAt("hawthorn", ROW, NOON);
		store.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file.toFile())
			.contains("reputation.hawthorn"));
	}

	@Test
	void mergingSumsWhatEachSideIsWorthNow(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt("woldmere", PLAYER, -3, NOON);
		store.adjustAt("hawthorn", PLAYER, 3, NOON);

		store.mergeAt("hawthorn", "woldmere", NOON);

		assertEquals(0, store.getAt("woldmere", PLAYER, NOON));
		assertEquals(0, store.getAt("hawthorn", PLAYER, NOON));
	}

	@Test
	void mergingCarriesAcrossAPlayerTheSurvivorNeverMet(
		@TempDir final Path folder) {

		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt("hawthorn", PLAYER, 7, NOON);

		store.mergeAt("hawthorn", "woldmere", NOON);

		assertEquals(7, store.getAt("woldmere", PLAYER, NOON));
	}

	@Test
	void aMergeSurvivesAReload(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt("hawthorn", PLAYER, 7, NOON);

		store.mergeAt("hawthorn", "woldmere", NOON);
		store.flush();

		final VillageReputationStore reloaded =
			new VillageReputationStore(pluginIn(folder));
		assertEquals(7, reloaded.getAt("woldmere", PLAYER, NOON));
		assertEquals(0, reloaded.getAt("hawthorn", PLAYER, NOON));
	}

	@Test
	void mergingClampsRatherThanOverflowing(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt("woldmere", PLAYER, Reputation.MAX, NOON);
		store.adjustAt("hawthorn", PLAYER, Reputation.MAX, NOON);

		store.mergeAt("hawthorn", "woldmere", NOON);

		assertEquals(Reputation.MAX, store.getAt("woldmere", PLAYER, NOON));
	}

	@Test
	void mergingMendsEachSideBeforeSumming(@TempDir final Path folder) {
		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt("hawthorn", PLAYER, -10, NOON);

		final long mergeTime = NOON + 3 * TWO_HOURS;
		store.mergeAt("hawthorn", "woldmere", mergeTime);

		// -10 mends by one point per two hours elapsed, so three
		// intervals later it is worth -7, not the raw -10 still on file
		assertEquals(-7, store.getAt("woldmere", PLAYER, mergeTime));
	}

	@Test
	void mergingAVillageIntoItselfLeavesItsStandingIntact(
		@TempDir final Path folder) {

		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, 9, NOON);

		store.mergeAt(ROW, ROW, NOON);

		assertEquals(9, store.getAt(ROW, PLAYER, NOON));
	}

	@Test
	void aVillageKnowsHowManyPlayersItHasAnOpinionOf(
		@TempDir final Path folder) {

		final VillageReputationStore store =
			new VillageReputationStore(pluginIn(folder));
		store.adjustAt(ROW, PLAYER, 5, NOON);
		store.adjustAt(ROW, UUID.randomUUID(), -3, NOON);

		assertEquals(2, store.playerCount(ROW));
		assertEquals(0, store.playerCount("nobody"));
		assertEquals(0, store.playerCount(null));
	}
}
