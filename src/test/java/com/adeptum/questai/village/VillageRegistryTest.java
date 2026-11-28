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

package com.adeptum.questai.village;

import com.adeptum.questai.event.VillageKey;
import com.adeptum.questai.villager.StoredLocation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VillageRegistryTest {

	private static final double RADIUS = 48.0;
	private static final UUID WORLD_ID =
		UUID.fromString("00000000-0000-0000-0000-0000000000aa");

	@Mock private JavaPlugin plugin;
	@Mock private World world;

	@TempDir
	private Path tempDir;
	private AutoCloseable mocks;
	private final List<LogRecord> logged = new ArrayList<>();

	@BeforeEach
	void setUp() {
		mocks = MockitoAnnotations.openMocks(this);
		when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
		// Silenced: the malformed-row test rightly triggers the registry's
		// skip-and-warn path, and its stack trace would read as a failure
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);
		logged.clear();
		quiet.addHandler(new Handler() {
			@Override
			public void publish(final LogRecord record) {
				logged.add(record);
			}

			@Override
			public void flush() {
			}

			@Override
			public void close() {
			}
		});
		when(plugin.getLogger()).thenReturn(quiet);
		when(world.getUID()).thenReturn(WORLD_ID);
	}

	@AfterEach
	void tearDown() throws Exception {
		mocks.close();
	}

	/** Whether anything was logged at this level or worse. */
	private boolean loggedAtLeast(final Level level) {
		return logged.stream().anyMatch(
			record -> record.getLevel().intValue() >= level.intValue());
	}

	private Location at(final double x, final double z) {
		return new Location(world, x, 64, z);
	}

	private VillageRegistry registry() {
		return new VillageRegistry(plugin, RADIUS);
	}

	@Test
	void anUnknownLocationHasNoVillage() {
		assertNull(registry().find(at(0, 0)));
		assertNull(registry().find(null));
	}

	@Test
	void aClaimedVillageIsFoundWithinItsRadius() {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 100, 100), at(100, 100),
			"Ravenhollow");

		assertEquals("Ravenhollow", registry.find(at(100, 100)).name());
		assertEquals("Ravenhollow", registry.find(at(140, 100)).name());
	}

	@Test
	void aLocationBeyondTheRadiusIsOutside() {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");

		assertNull(registry.find(at(RADIUS + 5, 0)));
	}

	@Test
	void oneVillageKeepsItsNameAcrossACellBoundary() {
		// The centre sits just inside cell 0; 64 blocks east is cell 1, which
		// would be a different key but is the same village on the ground
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 40, 40), at(40, 40), "Ravenhollow");

		assertEquals(0, Math.floorDiv(40, 64));
		assertEquals(1, Math.floorDiv(80, 64));
		assertEquals("Ravenhollow", registry.find(at(80, 40)).name());
	}

	@Test
	void theNearestVillageWinsWhenClaimsOverlap() {
		// 80 apart, so both radii cover x=35 and the tie has to be broken
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.claim(VillageKey.from(WORLD_ID, 80, 0), at(80, 0), "Frostmere");

		assertEquals("Ravenhollow", registry.find(at(35, 0)).name());
		assertEquals("Frostmere", registry.find(at(45, 0)).name());
	}

	@Test
	void twoVillagesSharingACellBothKeepTheirNames() {
		// Both centres bucket to cell 0, so a cell-keyed store would drop one
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.claim(VillageKey.from(WORLD_ID, 60, 0), at(60, 0), "Frostmere");

		assertEquals(2, registry.size());
		assertEquals("Ravenhollow", registry.find(at(0, 0)).name());
		assertEquals("Frostmere", registry.find(at(60, 0)).name());
	}

	@Test
	void aClaimSurvivesAcrossInstances() {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, -300, 250), at(-300, 250),
			"Elder Mere");
		registry.flush();

		final NamedVillage reloaded = registry().find(at(-300, 250));
		assertNotNull(reloaded);
		assertEquals("Elder Mere", reloaded.name());
		assertEquals(WORLD_ID, reloaded.centre().worldId());
		assertEquals(-300, reloaded.centre().x());
	}

	@Test
	void otherWorldsAreNeverMatched() {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");

		final World other = mock(World.class);
		when(other.getUID()).thenReturn(UUID.randomUUID());
		assertNull(registry.find(new Location(other, 0, 64, 0)));
	}

	@Test
	void aMalformedRowDoesNotCostTheOthersTheirNames() throws Exception {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.flush();

		// A world that is not a UUID throws inside the per-row parse
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file, Files.readString(file)
			+ "  not_a_key:\n    name: Broken\n    world: nonsense\n");

		assertEquals("Ravenhollow", registry().find(at(0, 0)).name());
	}

	@Test
	void aMalformedRowIsKeptThroughASave() throws Exception {
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file,
			"villages:\n  not_a_key:\n    name: Broken\n    world: nonsense\n");

		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.flush();

		final YamlConfiguration saved =
			YamlConfiguration.loadConfiguration(file.toFile());
		assertEquals("Broken", saved.getString("villages.not_a_key.name"));
		assertEquals("Ravenhollow", registry().find(at(0, 0)).name());
	}

	@Test
	void anUnreadableRowGoesWithTheVillageAbsorbedUnderItsId()
		throws Exception {

		final String id = WORLD_ID + "_0_0";
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file,
			"villages:\n  " + id + ":\n    name: Broken\n    world: nonsense\n");
		final VillageRegistry registry = registry();
		final NamedVillage gone = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		final NamedVillage keep = registry.claim(
			VillageKey.from(WORLD_ID, 10, 10), at(10, 10), "Woldmere");
		assertEquals(id, gone.id());

		registry.absorb(gone.id(), keep.id());
		registry.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file.toFile())
			.contains("villages." + id));
	}

	@Test
	void aVillageKeepsItsIdWhenItsCentreMoves() {
		final VillageRegistry registry = registry();
		final NamedVillage claimed = registry.claim(
			VillageKey.from(WORLD_ID, 100, 100), at(100, 100), "Ravenhollow");

		final NamedVillage moved = registry.recentre(claimed,
			new StoredLocation(WORLD_ID, 160, 64, 160));

		assertEquals(claimed.id(), moved.id());
		assertEquals(claimed.id(),
			registry.rowIdAt(at(moved.centre().x(), moved.centre().z())));
	}

	@Test
	void noVillageHasARowIdOutsideEveryVillage() {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 100, 100), at(100, 100),
			"Ravenhollow");

		assertNull(registry.rowIdAt(at(5000, 5000)));
	}

	@Test
	void aRowWrittenBeforeStampingLoadsAsAgeless() throws Exception {
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file, "villages:\n  " + WORLD_ID + "_140_135:\n"
			+ "    name: Woldmere Hamlets\n    world: " + WORLD_ID + "\n"
			+ "    x: 140.0\n    y: 66.0\n    z: 135.0\n");

		assertEquals(0L, registry().find(at(140, 135)).discoveredAt());
	}

	@Test
	void aRowOnDiskAdoptsItsKeyAsItsId() {
		final VillageRegistry registry = registry();
		registry.claim(VillageKey.from(WORLD_ID, 140, 135), at(140, 135),
			"Woldmere Hamlets");
		registry.flush();

		final NamedVillage reloaded = registry().find(at(140, 135));
		assertEquals(WORLD_ID + "_140_135", reloaded.id());
	}

	@Test
	void anAbsorbedIdResolvesToItsSurvivor() {
		final VillageRegistry registry = registry();
		final NamedVillage keep = registry.claim(VillageKey.from(WORLD_ID, 0, 0),
			at(0, 0), "Ravenhollow");
		final NamedVillage gone = registry.claim(
			VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere");

		registry.absorb(gone.id(), keep.id());

		assertEquals(keep.id(), registry.resolve(gone.id()));
		assertEquals(keep.id(), registry.byRowId(gone.id()).id());
		assertEquals(1, registry.size());
	}

	@Test
	void anAbsorbedIdStillAnswersButIsNoLongerALivingRow() {
		final VillageRegistry registry = registry();
		final NamedVillage keep = registry.claim(VillageKey.from(WORLD_ID, 0, 0),
			at(0, 0), "Ravenhollow");
		final NamedVillage gone = registry.claim(
			VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere");

		registry.absorb(gone.id(), keep.id());

		assertTrue(registry.isLive(keep.id()));
		assertFalse(registry.isLive(gone.id()));
		assertFalse(registry.isLive("nobody"));
		assertFalse(registry.isLive(null));
	}

	@Test
	void anAliasChainResolvesToTheLastSurvivor() {
		final VillageRegistry registry = registry();
		final NamedVillage keep = registry.claim(VillageKey.from(WORLD_ID, 0, 0),
			at(0, 0), "Ravenhollow");
		final NamedVillage first = registry.claim(
			VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere");
		final NamedVillage second = registry.claim(
			VillageKey.from(WORLD_ID, 400, 0), at(400, 0), "Elder Mere");

		registry.absorb(second.id(), first.id());
		registry.absorb(first.id(), keep.id());

		assertEquals(keep.id(), registry.resolve(second.id()));
	}

	@Test
	void aliasesSurviveAcrossInstances() {
		final VillageRegistry registry = registry();
		final NamedVillage keep = registry.claim(VillageKey.from(WORLD_ID, 0, 0),
			at(0, 0), "Ravenhollow");
		final NamedVillage gone = registry.claim(
			VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere");
		registry.absorb(gone.id(), keep.id());
		registry.flush();

		assertEquals(keep.id(), registry().resolve(gone.id()));
	}

	@Test
	void anUnknownIdResolvesToItself() {
		assertEquals("nobody", registry().resolve("nobody"));
		assertNull(registry().resolve(null));
	}

	@Test
	void aRetiredIdIsNeverReissuedToANewVillage() {
		final VillageRegistry registry = registry();
		final NamedVillage original = registry.claim(
			VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere");
		final NamedVillage keep = registry.claim(VillageKey.from(WORLD_ID, 0, 0),
			at(0, 0), "Ravenhollow");
		registry.absorb(original.id(), keep.id());

		final NamedVillage rebuilt = registry.claim(
			VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere Reborn");

		assertNotEquals(original.id(), rebuilt.id());
		assertEquals(rebuilt.id(), registry.byRowId(rebuilt.id()).id());
	}

	@Test
	void absorbIgnoresNullOrEqualIds() {
		final VillageRegistry registry = registry();
		final NamedVillage village = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");

		registry.absorb(null, village.id());
		registry.absorb(village.id(), null);
		registry.absorb(village.id(), village.id());

		assertEquals(1, registry.size());
		assertEquals(village.id(), registry.resolve(village.id()));
	}

	@Test
	void resolveTerminatesOnACyclicAliasTable() throws Exception {
		// Unreachable through absorb, which never links an id to itself or
		// back onto a survivor already in its own chain; written by hand to
		// prove the hop bound holds even if that ever stopped being true.
		// Preemptive, not just elapsed-time: an unbounded walk must be
		// killed rather than let the test thread spin forever
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file, "aliases:\n  a: b\n  b: a\n");

		final VillageRegistry registry = registry();
		assertTimeoutPreemptively(Duration.ofSeconds(2),
			() -> assertNotNull(registry.resolve("a")));
	}

	@Test
	void anAliasChainThatNeverSettlesIsComplainedAbout() throws Exception {
		// Giving up quietly leaves every lookup through this id answering for
		// the wrong village with nothing in the log to say why
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file, "aliases:\n  a: b\n  b: a\n");

		final VillageRegistry registry = registry();
		logged.clear();
		registry.resolve("a");

		assertTrue(loggedAtLeast(Level.WARNING),
			"a chain that runs out of hops has to say so");
	}

	@Test
	void anOrdinaryLookupSaysNothing() {
		final VillageRegistry registry = registry();
		final NamedVillage village = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		logged.clear();

		registry.resolve(village.id());
		registry.resolve("nobody");

		assertFalse(loggedAtLeast(Level.WARNING));
	}

	@Test
	void resolveTerminatesOnASelfAlias() throws Exception {
		final Path file = tempDir.resolve("village-names.yml");
		Files.writeString(file, "aliases:\n  a: a\n");

		final VillageRegistry registry = registry();
		assertTimeoutPreemptively(Duration.ofSeconds(2),
			() -> assertEquals("a", registry.resolve("a")));
	}

	@Test
	void aSmallDriftLeavesTheCentreWhereItIs() {
		final VillageRegistry registry = registry();
		final NamedVillage village = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");

		assertNull(registry.recentre(village,
			new StoredLocation(WORLD_ID, 10, 64, 0)));
	}

	@Test
	void aLargeDriftMovesTheCentreHalfway() {
		final VillageRegistry registry = registry();
		final NamedVillage village = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");

		final NamedVillage moved = registry.recentre(village,
			new StoredLocation(WORLD_ID, 100, 64, 0));

		assertNotNull(moved);
		assertEquals(50, moved.centre().x(), 0.001);
		assertEquals(village.id(), moved.id());
		assertEquals(village.key(), moved.key());
		assertEquals(village.discoveredAt(), moved.discoveredAt());
		assertEquals("Ravenhollow", moved.name());
	}

	@Test
	void aMovedCentreSurvivesAcrossInstances() {
		final VillageRegistry registry = registry();
		final NamedVillage village = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.recentre(village, new StoredLocation(WORLD_ID, 100, 64, 0));
		registry.flush();

		assertEquals(50, registry().byRowId(village.id()).centre().x(), 0.001);
	}

	@Test
	void rowsInsideTheRadiusAreSeenAsOneVillage() {
		final VillageRegistry registry = registry();
		final NamedVillage first = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.claim(VillageKey.from(WORLD_ID, 30, 0), at(30, 0), "Frostmere");

		assertEquals(1, registry.overlapping(first).size());
		assertEquals("Frostmere", registry.overlapping(first).get(0).name());
	}

	@Test
	void rowsBeyondTheRadiusStayApart() {
		final VillageRegistry registry = registry();
		final NamedVillage first = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");
		registry.claim(VillageKey.from(WORLD_ID, 200, 0), at(200, 0), "Frostmere");

		assertTrue(registry.overlapping(first).isEmpty());
	}

	@Test
	void rowsInAnotherWorldNeverOverlapEvenWhenClose() {
		final VillageRegistry registry = registry();
		final NamedVillage first = registry.claim(
			VillageKey.from(WORLD_ID, 0, 0), at(0, 0), "Ravenhollow");

		final World other = mock(World.class);
		final UUID otherWorldId = UUID.randomUUID();
		when(other.getUID()).thenReturn(otherWorldId);
		registry.claim(VillageKey.from(otherWorldId, 0, 0),
			new Location(other, 0, 64, 0), "Frostmere");

		assertTrue(registry.overlapping(first).isEmpty());
	}
}
