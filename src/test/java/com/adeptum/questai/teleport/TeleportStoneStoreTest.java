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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TeleportStoneStoreTest {

	private static final String ROW = "world_100_100";
	private static final UUID FIRST_HOLDER = UUID.randomUUID();
	private static final UUID SECOND_HOLDER = UUID.randomUUID();
	private static final long NOON = 1_700_000_000_000L;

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

	private static TeleportStoneStore store(final Path folder) {
		return new TeleportStoneStore(pluginIn(folder));
	}

	@Test
	void noVillageStartsWithAStoneIssued(@TempDir final Path folder) {
		assertFalse(store(folder).issued(ROW));
	}

	@Test
	void anIssuedStoneSurvivesAReload(@TempDir final Path folder) {
		final TeleportStoneStore store = store(folder);
		store.issue(ROW, FIRST_HOLDER);
		store.flush();

		final TeleportStoneStore reloaded = store(folder);
		assertTrue(reloaded.issued(ROW));
		// The next save writes back the holder the reload read
		reloaded.issue("elsewhere", SECOND_HOLDER);
		assertEquals(FIRST_HOLDER, StoneRecords.holder(reloaded, folder, ROW));
	}

	@Test
	void releasingFreesTheVillageToIssueAnother(@TempDir final Path folder) {
		final TeleportStoneStore store = store(folder);
		store.issue(ROW, FIRST_HOLDER);
		store.release(ROW);

		assertFalse(store.issued(ROW));
		assertEquals(0, store.size());
	}

	@Test
	void anUnreadableRecordStaysGoneOnceItsStoneIsReleased(
		@TempDir final Path folder) throws Exception {

		final Path file = withUnreadableRecord(folder, ROW);
		final TeleportStoneStore store = store(folder);
		store.issue(ROW, FIRST_HOLDER);
		store.release(ROW);
		store.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file.toFile())
			.contains("stones." + ROW));
	}

	@Test
	void anUnreadableRecordGoesWithTheVillageMergedAway(
		@TempDir final Path folder) throws Exception {

		final Path file = withUnreadableRecord(folder, "hawthorn");
		final TeleportStoneStore store = store(folder);
		store.merge("hawthorn", ROW);
		store.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file.toFile())
			.contains("stones.hawthorn"));
	}

	@Test
	void anUnreadableRecordStillHasItsStoneOut(@TempDir final Path folder)
		throws Exception {

		withUnreadableRecord(folder, ROW);

		assertTrue(store(folder).issued(ROW),
			"a record that cannot be read must not let a second stone out");
	}

	@Test
	void anUnreadableRecordMergedAwayCountsAgainstTheSurvivor(
		@TempDir final Path folder) throws Exception {

		withUnreadableRecord(folder, "hawthorn");
		final TeleportStoneStore store = store(folder);

		store.merge("hawthorn", ROW);

		assertTrue(store.issued(ROW));
	}

	private static Path withUnreadableRecord(final Path folder,
		final String rowId) throws Exception {

		final Path file = folder.resolve("teleport-stones.yml");
		Files.writeString(file, "stones:\n  " + rowId + ": scorched\n");
		return file;
	}

	@Test
	void mergingKeepsTheEarlierStone(@TempDir final Path folder) {
		final TeleportStoneStore store = store(folder);
		store.issueAt("woldmere", FIRST_HOLDER, NOON);
		store.issueAt("hawthorn", SECOND_HOLDER, NOON + 1_000);

		store.merge("hawthorn", "woldmere");

		assertEquals(FIRST_HOLDER, StoneRecords.holder(store, folder, "woldmere"));
		assertFalse(store.issued("hawthorn"));
		assertEquals(1, store.size());
	}

	@Test
	void mergingReplacesTheSurvivorsStoneWhenTheAbsorbedIsEarlier(
		@TempDir final Path folder) {

		final TeleportStoneStore store = store(folder);
		store.issueAt("woldmere", SECOND_HOLDER, NOON + 1_000);
		store.issueAt("hawthorn", FIRST_HOLDER, NOON);

		store.merge("hawthorn", "woldmere");

		assertEquals(FIRST_HOLDER, StoneRecords.holder(store, folder, "woldmere"));
	}

	@Test
	void mergingCarriesAStoneTheSurvivorNeverIssued(
		@TempDir final Path folder) {

		final TeleportStoneStore store = store(folder);
		store.issue("hawthorn", SECOND_HOLDER);

		store.merge("hawthorn", "woldmere");

		assertEquals(SECOND_HOLDER, StoneRecords.holder(store, folder, "woldmere"));
	}

	@Test
	void aMergeSurvivesAReload(@TempDir final Path folder) {
		final TeleportStoneStore store = store(folder);
		store.issue("hawthorn", SECOND_HOLDER);

		store.merge("hawthorn", "woldmere");
		store.flush();

		final TeleportStoneStore reloaded = store(folder);
		assertEquals(SECOND_HOLDER,
			StoneRecords.holder(reloaded, folder, "woldmere"));
		assertFalse(reloaded.issued("hawthorn"));
	}

	@Test
	void mergingAVillageIntoItselfLeavesItsStoneIntact(
		@TempDir final Path folder) {

		final TeleportStoneStore store = store(folder);
		store.issue(ROW, FIRST_HOLDER);

		store.merge(ROW, ROW);

		assertTrue(store.issued(ROW));
		assertEquals(FIRST_HOLDER, StoneRecords.holder(store, folder, ROW));
		assertEquals(1, store.size());
	}
}
