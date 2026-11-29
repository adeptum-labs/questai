package com.adeptum.questai.fortify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.adeptum.questai.villager.StoredLocation;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VillageWorksStoreTest {

	private static final String ROW = "world_100_100";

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
	void donationsAccumulateAndSurviveAReload(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 12);
		store.donate(ROW, "logs", 20);
		store.donate(ROW, "rough_stone", 5);
		store.flush();

		final VillageWorksStore reloaded = new VillageWorksStore(pluginIn(folder));
		final WorkState state = reloaded.get(ROW);
		assertNotNull(state);
		assertEquals(32, state.getTally().get("logs"));
		assertEquals(5, state.getTally().get("rough_stone"));
		assertEquals(0, state.getTier());
	}

	@Test
	void aVillageIsAtTheTierItHasBuiltUpTo(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 1);
		store.completeTier(ROW);

		assertEquals(1, store.tierOf(ROW));
		assertEquals(0, store.tierOf("nowhere"));
	}

	@Test
	void unknownVillageHasNoState(@TempDir final Path folder) {
		assertNull(new VillageWorksStore(pluginIn(folder)).get("nowhere"));
	}

	@Test
	void buildProgressSurvivesAReload(@TempDir final Path folder) {
		final UUID world = UUID.randomUUID();
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 1);
		store.beginBuild(ROW, new StoredLocation(world, 8, 64, 16), 2);
		store.advanceStage(ROW, 1_700_000_000_000L);
		store.flush();

		final WorkState state = new VillageWorksStore(pluginIn(folder)).get(ROW);
		assertEquals(1, state.getStage());
		assertEquals(1_700_000_000_000L, state.getStageAt());
		assertEquals(2, state.getRotation());
		assertEquals(world, state.getSite().worldId());
		assertEquals(16, state.getSite().z());
	}

	@Test
	void completingATierClearsTheTallyAndSite(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 32);
		store.beginBuild(ROW, new StoredLocation(UUID.randomUUID(), 1, 2, 3), 0);
		store.completeTier(ROW);

		final WorkState state = store.get(ROW);
		assertEquals(1, state.getTier());
		assertEquals(0, state.getStage());
		assertNull(state.getSite());
		assertEquals(0, state.getTally().size());
	}

	@Test
	void aCompletedTierKeepsItsSiteOnRecord(@TempDir final Path folder) {
		final UUID world = UUID.randomUUID();
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.beginBuild(ROW, new StoredLocation(world, 40, 65, -12), 3);
		store.completeTier(ROW);
		store.flush();

		final WorkState reloaded =
			new VillageWorksStore(pluginIn(folder)).get(ROW);
		final WorkState.BuiltSite built = reloaded.getBuiltSites().get(0);
		assertNotNull(built, "the finished tier lost its site");
		assertEquals(world, built.origin().worldId());
		assertEquals(40, built.origin().x());
		assertEquals(-12, built.origin().z());
		assertEquals(3, built.rotation());
	}

	@Test
	void oneMalformedRowDoesNotPoisonTheRest(@TempDir final Path folder)
		throws Exception {

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 7);
		store.flush();

		final File file = new File(folder.toFile(), "village-works.yml");
		final String text = java.nio.file.Files.readString(file.toPath());
		java.nio.file.Files.writeString(file.toPath(),
			text + "\n  broken:\n    tier: not-a-number\n");

		final VillageWorksStore reloaded = new VillageWorksStore(pluginIn(folder));
		assertEquals(7, reloaded.get(ROW).getTally().get("logs"));
		assertNull(reloaded.get("broken"));
	}

	@Test
	void aMalformedRowKeepsItsDonationsOnDiskThroughASave(
		@TempDir final Path folder) throws Exception {

		final File file = new File(folder.toFile(), "village-works.yml");
		java.nio.file.Files.writeString(file.toPath(), "works:\n"
			+ "  broken:\n    tier: not-a-number\n    tally:\n      logs: 64\n");

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 7);
		store.flush();

		final YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
		assertEquals(64, saved.getInt("works.broken.tally.logs"));
		assertEquals("not-a-number", saved.getString("works.broken.tier"));
		assertEquals(7, saved.getInt("works." + ROW + ".tally.logs"));
	}

	@Test
	void aDonationToAnUnreadableRowStartsItAfreshAndSurvivesAReload(
		@TempDir final Path folder) throws Exception {

		final File file = new File(folder.toFile(), "village-works.yml");
		java.nio.file.Files.writeString(file.toPath(), "works:\n"
			+ "  " + ROW + ":\n    tier: 3\n    site:\n      world: nowhere\n");

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 7);
		store.flush();

		final WorkState reloaded = new VillageWorksStore(pluginIn(folder)).get(ROW);
		assertNotNull(reloaded);
		assertEquals(7, reloaded.getTally().get("logs"));
		assertNull(reloaded.getSite());
	}

	@Test
	void anUnreadableRowIsToldApartFromWorksNeverBegun(
		@TempDir final Path folder) throws Exception {

		java.nio.file.Files.writeString(
			new File(folder.toFile(), "village-works.yml").toPath(), "works:\n"
			+ "  " + ROW + ":\n    tier: 3\n    site:\n      world: nowhere\n");

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));

		assertTrue(store.unreadable(ROW));
		assertFalse(store.unreadable("world_900_900"));
	}

	@Test
	void anUnreadableRowGoesWithTheVillageMergedAway(@TempDir final Path folder)
		throws Exception {

		final File file = new File(folder.toFile(), "village-works.yml");
		java.nio.file.Files.writeString(file.toPath(),
			"works:\n  hawthorn:\n    tier: not-a-number\n");
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));

		store.merge("hawthorn", ROW);
		store.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file)
			.contains("works.hawthorn"));
	}

	@Test
	void aCorruptStageTimestampSkipsTheRow(@TempDir final Path folder)
		throws Exception {

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 7);
		store.flush();

		final File file = new File(folder.toFile(), "village-works.yml");
		final String text = java.nio.file.Files.readString(file.toPath());
		java.nio.file.Files.writeString(file.toPath(),
			text + "\n  broken2:\n    stageAt: not-a-number\n");

		final VillageWorksStore reloaded = new VillageWorksStore(pluginIn(folder));
		assertEquals(7, reloaded.get(ROW).getTally().get("logs"));
		assertNull(reloaded.get("broken2"));
	}

	@Test
	void aCorruptSiteCoordinateSkipsTheRow(@TempDir final Path folder)
		throws Exception {

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 7);
		store.flush();

		final File file = new File(folder.toFile(), "village-works.yml");
		final String text = java.nio.file.Files.readString(file.toPath());
		java.nio.file.Files.writeString(file.toPath(), text
			+ "\n  broken3:\n    site:\n      world: " + UUID.randomUUID()
			+ "\n      x: not-a-number\n      y: 64\n      z: 0\n");

		final VillageWorksStore reloaded = new VillageWorksStore(pluginIn(folder));
		assertEquals(7, reloaded.get(ROW).getTally().get("logs"));
		assertNull(reloaded.get("broken3"));
	}

	@Test
	void palisadeFrontsAndGapsSurviveAReload(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 1);
		store.advanceFronts(ROW, 12, 9, 1_700_000_000_000L);
		store.recordGap(ROW, 40);
		store.recordGap(ROW, 41);
		store.recordGap(ROW, 40);
		store.flush();

		final WorkState state = new VillageWorksStore(pluginIn(folder)).get(ROW);
		assertEquals(12, state.getFrontForward());
		assertEquals(9, state.getFrontBackward());
		assertEquals(1_700_000_000_000L, state.getStageAt());
		assertEquals(java.util.List.of(40, 41), state.getRingGaps());
	}

	@Test
	void mendingAGapForgetsThatSlotAndNothingElse(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 1);
		store.recordGap(ROW, 40);
		store.recordGap(ROW, 41);
		// A slot nobody skipped, then one that reads as a list position
		store.clearGap(ROW, 99);
		store.clearGap(ROW, 1);
		assertEquals(java.util.List.of(40, 41), store.get(ROW).getRingGaps());

		store.clearGap(ROW, 40);
		store.flush();
		final WorkState state = new VillageWorksStore(pluginIn(folder)).get(ROW);
		assertEquals(java.util.List.of(41), state.getRingGaps());
	}

	@Test
	void worksAtNamesTheRowStandingAtABlock(@TempDir final Path folder) {
		final UUID world = UUID.randomUUID();
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 1);
		store.beginBuild(ROW, new StoredLocation(world, 40, 64, 40), 0);
		store.completeTier(ROW);

		// Layer 0 wall course: local (2,0,2) is a placed watchtower cell
		final VillageWorksStore.WorksHit hit = store.worksAt(world, 42, 64, 42);
		assertNotNull(hit);
		assertEquals(ROW, hit.rowId());
		assertEquals(BuiltBlocks.Hit.STRUCTURE, hit.hit());
		assertNull(store.worksAt(world, 500, 64, 500),
			"nothing of the village stands out there");
		assertNull(store.worksAt(UUID.randomUUID(), 42, 64, 42),
			"the same coordinates in another world are not the village's");
	}

	@Test
	void mendingTheLastGapLeavesTheRingWithNone(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 1);
		store.recordGap(ROW, 7);
		store.clearGap(ROW, 7);
		store.flush();

		assertTrue(new VillageWorksStore(pluginIn(folder))
			.get(ROW).getRingGaps().isEmpty());
	}

	@Test
	void mergingAddsTalliesAndKeepsTheFurtherTier(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate("woldmere", "logs", 12);
		store.completeTier("woldmere");
		store.donate("woldmere", "logs", 4);
		store.donate("hawthorn", "logs", 5);
		store.donate("hawthorn", "rough_stone", 3);

		store.merge("hawthorn", "woldmere");

		final WorkState state = store.get("woldmere");
		assertEquals(1, state.getTier());
		assertEquals(9, state.getTally().get("logs"));
		assertEquals(3, state.getTally().get("rough_stone"));
		assertNull(store.get("hawthorn"));
	}

	@Test
	void mergingKeepsTheHigherTierWhenTheAbsorbedIsFurtherAlong(
		@TempDir final Path folder) {

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate("woldmere", "logs", 1);
		store.donate("hawthorn", "logs", 12);
		store.completeTier("hawthorn");

		store.merge("hawthorn", "woldmere");

		assertEquals(1, store.get("woldmere").getTier());
	}

	@Test
	void aMergeSurvivesAReload(@TempDir final Path folder) {
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate("hawthorn", "logs", 5);

		store.merge("hawthorn", "woldmere");
		store.flush();

		final VillageWorksStore reloaded = new VillageWorksStore(pluginIn(folder));
		assertEquals(5, reloaded.get("woldmere").getTally().get("logs"));
		assertNull(reloaded.get("hawthorn"));
	}

	@Test
	void mergingKeepsTheSurvivorsInFlightBuild(@TempDir final Path folder) {
		final UUID world = UUID.randomUUID();
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.beginBuild("woldmere", new StoredLocation(world, 1, 2, 3), 1);
		store.beginBuild("hawthorn", new StoredLocation(world, 9, 9, 9), 2);

		store.merge("hawthorn", "woldmere");

		final WorkState state = store.get("woldmere");
		assertEquals(1, state.getSite().x());
		assertEquals(1, state.getRotation());
	}

	@Test
	void mergingCarriesAnAbsorbedPalisadeWithItsGaps(@TempDir final Path folder) {
		final UUID world = UUID.randomUUID();
		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate("woldmere", "logs", 1);
		store.donate("hawthorn", "logs", 1);
		store.completeTier("hawthorn");
		store.beginBuild("hawthorn", new StoredLocation(world, 9, 64, 9), 0);
		store.recordGap("hawthorn", 17);
		store.completeTier("hawthorn");

		store.merge("hawthorn", "woldmere");

		final WorkState state = store.get("woldmere");
		assertNotNull(state.getBuiltSites().get(VillageWork.PALISADE.ordinal()));
		assertEquals(List.of(17), state.getRingGaps(),
			"the palisade taken over must go on being mended");
	}

	@Test
	void mergingCarriesTheWholeStateWhenTheSurvivorNeverBuilt(
		@TempDir final Path folder) {

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate("hawthorn", "logs", 5);

		store.merge("hawthorn", "woldmere");

		assertEquals(5, store.get("woldmere").getTally().get("logs"));
		assertNull(store.get("hawthorn"));
	}

	@Test
	void mergingAVillageIntoItselfLeavesItsWorksIntact(
		@TempDir final Path folder) {

		final VillageWorksStore store = new VillageWorksStore(pluginIn(folder));
		store.donate(ROW, "logs", 12);
		store.completeTier(ROW);

		store.merge(ROW, ROW);

		final WorkState state = store.get(ROW);
		assertEquals(1, state.getTier());
	}
}
