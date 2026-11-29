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

package com.adeptum.questai.villager;

import com.adeptum.questai.utility.ManualScheduler;
import com.adeptum.questai.utility.YamlFile;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

class VillagerProfileStoreTest {

	private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;
	private static final long FORTY_DAYS_MILLIS = 40 * DAY_MILLIS;

	@Mock private JavaPlugin plugin;

	@TempDir
	private Path tempDir;
	private AutoCloseable mocks;
	private File dataFolder;
	private final UUID worldId = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		mocks = MockitoAnnotations.openMocks(this);
		dataFolder = tempDir.toFile();
		when(plugin.getDataFolder()).thenReturn(dataFolder);
		// Anonymous and detached so the malformed-row warnings this suite
		// deliberately provokes do not land in the build log
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);
		when(plugin.getLogger()).thenReturn(quiet);
	}

	@AfterEach
	void tearDown() throws Exception {
		mocks.close();
	}

	/** A spot in one and the same world on every call. */
	private Location at(final double x, final double z) {
		final World world = mock(World.class);
		when(world.getUID()).thenReturn(worldId);
		return new Location(world, x, 64, z);
	}

	private static VillagerPersona persona(final String name) {
		return new VillagerPersona(name,
			List.of("gruff", "kind"), "Back again, traveler?");
	}

	@Test
	void registerRoundTripsAcrossInstances() {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore first = new VillagerProfileStore(plugin);
		final String name = first.register(villagerId,
			persona("Edric Stone"), "FARMER");
		assertEquals("Edric Stone", name);
		first.flush();

		final VillagerProfileStore second = new VillagerProfileStore(plugin);
		final VillagerProfile profile = second.get(villagerId);
		assertNotNull(profile);
		assertEquals("Edric Stone", profile.getName());
		assertEquals("FARMER", profile.getProfession());
		assertEquals(List.of("gruff", "kind"), profile.getTraits());
		assertEquals("Back again, traveler?", profile.getGreeting());
	}

	@Test
	void registerAppendsSuffixWhenNameTaken() {
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(UUID.randomUUID(), persona("Edric Stone"), "FARMER");

		final String second = store.register(UUID.randomUUID(),
			persona("Edric Stone"), "CLERIC");
		assertNotEquals("Edric Stone", second);
		assertTrue(second.startsWith("Edric Stone_"));
	}

	@Test
	void registerKeepsAnExistingProfileAndReturnsItsName() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.recordConversation(villagerId, playerId);

		final String name = store.register(villagerId,
			persona("Mira Bloom"), "LIBRARIAN");

		assertEquals("Edric Stone", name);
		final VillagerProfile profile = store.get(villagerId);
		assertEquals("Edric Stone", profile.getName());
		assertEquals("FARMER", profile.getProfession());
		assertEquals(1, profile.getPlayers().get(playerId).getConversations());
	}

	@Test
	void aNewProfessionIsSavedWithTheProfile() {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "NONE");

		store.updateProfession(villagerId, "FARMER");
		store.flush();

		assertEquals("FARMER", new VillagerProfileStore(plugin).get(villagerId)
			.getProfession());
	}

	@Test
	void recordConversationIncrementsCountAndLastSeen() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Mira Bloom"), "LIBRARIAN");

		final long before = System.currentTimeMillis();
		store.recordConversation(villagerId, playerId);
		store.recordConversation(villagerId, playerId);

		final PlayerMemory memory = store.get(villagerId).getPlayers().get(playerId);
		assertEquals(2, memory.getConversations());
		assertTrue(memory.getLastSeen() >= before);
	}

	@Test
	void recordEventRoundTripsAndCapsAtEight() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Mira Bloom"), "LIBRARIAN");

		for (int i = 0; i < 12; i++) {
			store.recordEvent(villagerId, playerId,
				MemoryEvent.Type.QUEST_COMPLETED, "Quest " + i);
		}
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final List<MemoryEvent> events =
			reloaded.get(villagerId).getPlayers().get(playerId).getEvents();
		assertEquals(8, events.size());
		assertEquals("Quest 4", events.get(0).questTitle());
		assertEquals("Quest 11", events.get(7).questTitle());
		assertEquals(MemoryEvent.Type.QUEST_COMPLETED, events.get(0).type());
	}

	@Test
	void recordWitnessedHasEveryVillagerRememberEveryPlayer() {
		final UUID firstId = UUID.randomUUID();
		final UUID secondId = UUID.randomUUID();
		final UUID unprofiledId = UUID.randomUUID();
		final UUID oneId = UUID.randomUUID();
		final UUID otherId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(firstId, persona("Edric Stone"), "FARMER");
		store.register(secondId, persona("Mira Bloom"), "LIBRARIAN");

		store.recordWitnessed(List.of(firstId, secondId, unprofiledId),
			List.of(oneId, otherId), MemoryEvent.Type.DEFENDED_VILLAGE,
			"Broke a raid");

		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		for (final UUID villagerId : List.of(firstId, secondId)) {
			for (final UUID playerId : List.of(oneId, otherId)) {
				final List<MemoryEvent> events = reloaded.get(villagerId)
					.getPlayers().get(playerId).getEvents();
				assertEquals(1, events.size());
				assertEquals(MemoryEvent.Type.DEFENDED_VILLAGE,
					events.get(0).type());
				assertEquals("Broke a raid", events.get(0).questTitle());
			}
		}
		assertFalse(reloaded.hasProfile(unprofiledId));
	}

	@Test
	void recordsAreIgnoredForUnknownVillagers() {
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		final UUID unknown = UUID.randomUUID();

		store.recordConversation(unknown, UUID.randomUUID());
		store.recordEvent(unknown, UUID.randomUUID(),
			MemoryEvent.Type.QUEST_ACCEPTED, "Quest");

		assertNull(store.get(unknown));
	}

	@Test
	void malformedProfileEntriesAreSkippedAndKeptOnDisk() throws Exception {
		final UUID validId = UUID.randomUUID();
		final UUID namelessId = UUID.randomUUID();
		final String yaml = """
			villagers:
			  not-a-uuid:
			    name: Broken
			  %s:
			    profession: FARMER
			  %s:
			    name: Valid Name
			    location:
			      world: %s
			""".formatted(namelessId, validId, UUID.randomUUID());
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), yaml);

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		assertEquals("Valid Name", store.getName(validId));
		assertFalse(store.hasProfile(namelessId));
		store.register(UUID.randomUUID(), persona("Edric Stone"), "FARMER");
		store.flush();

		final YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
		assertEquals("Broken", saved.getString("villagers.not-a-uuid.name"));
		assertEquals("FARMER",
			saved.getString("villagers." + namelessId + ".profession"));
		assertEquals("Valid Name",
			saved.getString("villagers." + validId + ".name"));
	}

	private String savedName(final UUID villagerId) {
		final File file = new File(dataFolder, "villager-profiles.yml");
		return file.exists() ? YamlConfiguration.loadConfiguration(file)
			.getString("villagers." + villagerId + ".name") : null;
	}

	@Test
	void aRegisteredProfileIsSavedByTheScheduledFlush() {
		final ManualScheduler scheduler = new ManualScheduler();
		when(plugin.getServer()).thenReturn(scheduler.server());
		when(plugin.isEnabled()).thenReturn(true);
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		final UUID villagerId = UUID.randomUUID();
		store.register(villagerId, persona("Edric Stone"), "FARMER");

		scheduler.tick(YamlFile.FLUSH_DELAY_TICKS);
		scheduler.runBackground();

		assertEquals("Edric Stone", savedName(villagerId));
	}

	@Test
	void locationRoundTripsAcrossInstances() {
		final UUID villagerId = UUID.randomUUID();
		final UUID worldId = UUID.randomUUID();
		final org.bukkit.World world = mock(org.bukkit.World.class);
		when(world.getUID()).thenReturn(worldId);

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Mira Bloom"), "LIBRARIAN");
		store.updateLocation(villagerId,
			new org.bukkit.Location(world, 100.5, 70, -200.5));
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final StoredLocation location = reloaded.get(villagerId).getLocation();
		assertNotNull(location);
		assertEquals(worldId, location.worldId());
		assertEquals(100.5, location.x());
		assertEquals(-200.5, location.z());
	}

	@Test
	void removeForgetsTheVillagerAndEveryTieToIt() {
		final UUID deadId = UUID.randomUUID();
		final UUID kinId = UUID.randomUUID();
		final UUID rivalId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(deadId, persona("Edric Dusk"), "FARMER");
		store.register(kinId, persona("Mira Dusk"), "LIBRARIAN");
		store.register(rivalId, persona("Goran Ashe"), "CLERIC");
		store.addTie(deadId, kinId, Relationship.Type.KIN);
		store.addTie(rivalId, deadId, Relationship.Type.RIVAL);

		store.remove(deadId);
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertFalse(reloaded.hasProfile(deadId));
		assertTrue(reloaded.tieTargets(kinId).isEmpty());
		assertTrue(reloaded.tieTargets(rivalId).isEmpty());
	}

	@Test
	void removeForgetsAnUnreadableProfileOfTheDeadVillager() throws Exception {
		final UUID deadId = UUID.randomUUID();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(),
			"villagers:\n  " + deadId + ":\n    profession: FARMER\n");
		final VillagerProfileStore store = new VillagerProfileStore(plugin);

		store.remove(deadId);
		store.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file)
			.contains("villagers." + deadId));
	}

	@Test
	void profilesWithoutLocationLoadAsNull() {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Mira Bloom"), "LIBRARIAN");
		store.recordConversation(villagerId, UUID.randomUUID());
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertNull(reloaded.get(villagerId).getLocation());
	}

	private static HearsayEvent hearsay(final String title, final String source) {
		return new HearsayEvent(MemoryEvent.Type.QUEST_COMPLETED,
			title, source, System.currentTimeMillis());
	}

	@Test
	void hearsayRoundTripsAcrossInstances() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Goran Dusk"), "CLERIC");

		assertTrue(store.addHearsay(villagerId, playerId,
			hearsay("Turnip Trouble", "Edric Stone")));
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final HearsayEvent loaded = reloaded.get(villagerId)
			.getPlayers().get(playerId).getHearsay().get(0);
		assertEquals(MemoryEvent.Type.QUEST_COMPLETED, loaded.type());
		assertEquals("Turnip Trouble", loaded.questTitle());
		assertEquals("Edric Stone", loaded.sourceName());
	}

	@Test
	void hearsayCapsAtFourDroppingTheOldest() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Goran Dusk"), "CLERIC");

		for (int i = 0; i < 6; i++) {
			store.addHearsay(villagerId, playerId,
				hearsay("Quest " + i, "Edric Stone"));
		}

		final List<HearsayEvent> stored = store.get(villagerId)
			.getPlayers().get(playerId).getHearsay();
		assertEquals(4, stored.size());
		assertEquals("Quest 2", stored.get(0).questTitle());
		assertEquals("Quest 5", stored.get(3).questTitle());
	}

	/** A deed past the retention window would be forgotten next round. */
	@Test
	void hearsayOfADeedAlreadyForgottenIsIgnored() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Goran Dusk"), "CLERIC");

		assertFalse(store.addHearsay(villagerId, playerId,
			new HearsayEvent(MemoryEvent.Type.QUEST_COMPLETED, "Old News",
				"Edric Stone",
				System.currentTimeMillis() - FORTY_DAYS_MILLIS)));
		assertTrue(store.get(villagerId).getPlayers().isEmpty());
	}

	@Test
	void duplicateHearsayIsIgnored() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Goran Dusk"), "CLERIC");

		assertTrue(store.addHearsay(villagerId, playerId,
			hearsay("Turnip Trouble", "Edric Stone")));
		assertFalse(store.addHearsay(villagerId, playerId,
			hearsay("Turnip Trouble", "Edric Stone")));
		assertEquals(1, store.get(villagerId)
			.getPlayers().get(playerId).getHearsay().size());
	}

	@Test
	void hearsayAboutOwnDeedsIsIgnored() {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Goran Dusk"), "CLERIC");

		assertFalse(store.addHearsay(villagerId, UUID.randomUUID(),
			hearsay("Turnip Trouble", "Goran Dusk")));
	}

	@Test
	void hearsayOnlyMemorySurvivesReload() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Goran Dusk"), "CLERIC");
		store.addHearsay(villagerId, playerId,
			hearsay("Turnip Trouble", "Edric Stone"));
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final PlayerMemory memory =
			reloaded.get(villagerId).getPlayers().get(playerId);
		assertNotNull(memory);
		assertEquals(0, memory.getConversations());
		assertEquals(1, memory.getHearsay().size());
	}

	@Test
	void staleHearsayIsPrunedOnLoad() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		Files.writeString(new File(dataFolder, "villager-profiles.yml").toPath(), """
			villagers:
			  %s:
			    name: Goran Dusk
			    seen: %d
			    players:
			      %s:
			        hearsay:
			        - type: QUEST_COMPLETED
			          title: Old News
			          at: %d
			          source: Edric Stone
			""".formatted(villagerId, System.currentTimeMillis(), playerId,
				System.currentTimeMillis() - FORTY_DAYS_MILLIS));

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertNotNull(reloaded.get(villagerId));
		assertNull(reloaded.get(villagerId).getPlayers().get(playerId));
	}

	@Test
	void tiesAreSymmetricAndRoundTrip() {
		final UUID firstId = UUID.randomUUID();
		final UUID secondId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(firstId, persona("Edric Dusk"), "FARMER");
		store.register(secondId, persona("Mira Dusk"), "LIBRARIAN");

		assertTrue(store.addTie(firstId, secondId, Relationship.Type.KIN));
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final Relationship forward = reloaded.tieBetween(firstId, secondId);
		final Relationship backward = reloaded.tieBetween(secondId, firstId);
		assertEquals(Relationship.Type.KIN, forward.type());
		assertEquals("Mira Dusk", forward.otherName());
		assertEquals("Edric Dusk", backward.otherName());
		assertEquals(Set.of(secondId),
			reloaded.tieTargets(firstId));
	}

	@Test
	void aMovedProfileKeepsItsTiesUnderItsNewId() {
		final UUID firstId = UUID.randomUUID();
		final UUID secondId = UUID.randomUUID();
		final UUID movedId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(firstId, persona("Edric Dusk"), "FARMER");
		store.register(secondId, persona("Mira Dusk"), "LIBRARIAN");
		store.addTie(firstId, secondId, Relationship.Type.KIN);

		store.move(firstId, movedId);
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertFalse(reloaded.hasProfile(firstId));
		assertEquals("Edric Dusk", reloaded.getName(movedId));
		assertEquals(Set.of(secondId), reloaded.tieTargets(movedId));
		assertEquals(Set.of(movedId), reloaded.tieTargets(secondId));
	}

	@Test
	void tiesRespectCapAndDedupe() {
		final UUID firstId = UUID.randomUUID();
		final UUID secondId = UUID.randomUUID();
		final UUID thirdId = UUID.randomUUID();
		final UUID fourthId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(firstId, persona("Edric Dusk"), "FARMER");
		store.register(secondId, persona("Mira Bloom"), "LIBRARIAN");
		store.register(thirdId, persona("Goran Ashe"), "CLERIC");
		store.register(fourthId, persona("Sela Reed"), "FISHERMAN");

		assertTrue(store.addTie(firstId, secondId,
			Relationship.Type.OLD_FRIEND));
		assertFalse(store.addTie(secondId, firstId, Relationship.Type.RIVAL));
		assertTrue(store.addTie(firstId, thirdId, Relationship.Type.RIVAL));
		assertFalse(store.addTie(firstId, fourthId, Relationship.Type.KIN));
		assertFalse(store.addTie(UUID.randomUUID(), secondId,
			Relationship.Type.KIN));
	}

	@Test
	void malformedRelationshipRowsAreSkipped() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Dusk"), "FARMER");
		store.flush();

		final File file = new File(dataFolder, "villager-profiles.yml");
		final YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
		cfg.set("villagers." + villagerId + ".relationships", List.of(
			Map.of("type", "NOT_A_TYPE", "other", "x", "name", "y")));
		cfg.save(file);

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertTrue(reloaded.get(villagerId).getRelationships().isEmpty());
	}

	@Test
	void malformedTiesEventsAndHearsayAreKeptOnDisk() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		final UUID kinId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final long now = System.currentTimeMillis();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Dusk
			    location:
			      world: %s
			    relationships:
			    - {type: KIN, other: %s, name: Mira Dusk}
			    - {type: SWORN_FOE, other: x, name: y}
			    players:
			      %s:
			        lastSeen: %d
			        events:
			        - {type: QUEST_COMPLETED, title: Turnips, at: %d}
			        - {type: QUEST_COMPLETED, title: Beets, at: soon}
			        hearsay:
			        - scrawl
			""".formatted(villagerId, UUID.randomUUID(), kinId, playerId, now,
			now));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		final VillagerProfile profile = store.get(villagerId);
		assertEquals(1, profile.getRelationships().size());
		assertEquals(1, profile.getPlayers().get(playerId).getEvents().size());
		assertTrue(profile.getPlayers().get(playerId).getHearsay().isEmpty());
		store.recordEvent(villagerId, playerId,
			MemoryEvent.Type.QUEST_ACCEPTED, "Carrots");
		store.flush();

		final YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
		final String base = "villagers." + villagerId;
		final String player = base + ".players." + playerId;
		assertEquals(2, saved.getList(base + ".relationships").size());
		assertEquals(3, saved.getList(player + ".events").size());
		assertEquals(List.of("scrawl"), saved.getList(player + ".hearsay"));
		assertEquals(2, new VillagerProfileStore(plugin).get(villagerId)
			.getPlayers().get(playerId).getEvents().size());
	}

	@Test
	void aMalformedPlayerMemoryIsKeptAndTheProfileReadAround()
		throws Exception {

		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final UUID scalarId = UUID.randomUUID();
		final long now = System.currentTimeMillis();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Dusk
			    seen: %d
			    players:
			      not-a-uuid:
			        lastSeen: %d
			      %s: 5
			      %s:
			        lastSeen: %d
			""".formatted(villagerId, now, now, scalarId, playerId, now));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		assertEquals("Edric Dusk", store.getName(villagerId));
		assertEquals(Set.of(playerId), store.get(villagerId).getPlayers().keySet());
		store.recordConversation(villagerId, playerId);
		store.flush();

		final YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
		final String players = "villagers." + villagerId + ".players.";
		assertEquals(now, saved.getLong(players + "not-a-uuid.lastSeen"));
		assertEquals(5, saved.getInt(players + scalarId));
		assertEquals(1, saved.getInt(players + playerId + ".conversations"));
	}

	@Test
	void malformedEventsGoWithTheStalePlayerMemoryTheyBelongTo()
		throws Exception {

		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Dusk
			    location:
			      world: %s
			    players:
			      %s:
			        lastSeen: 1
			        events:
			        - {type: QUEST_COMPLETED, title: Beets, at: soon}
			""".formatted(villagerId, UUID.randomUUID(), playerId));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		assertTrue(store.get(villagerId).getPlayers().isEmpty());
		store.flush();

		assertFalse(YamlConfiguration.loadConfiguration(file)
			.contains("villagers." + villagerId + ".players"));
	}

	@Test
	void aMemoryOfHearsayAloneIsKeptWhileItsHearsayIsUnreadable()
		throws Exception {

		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Dusk
			    players:
			      %s:
			        hearsay:
			        - scrawl
			""".formatted(villagerId, playerId));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.flush();

		assertEquals(List.of("scrawl"), YamlConfiguration.loadConfiguration(file)
			.getList("villagers." + villagerId + ".players." + playerId
				+ ".hearsay"));
	}

	@Test
	void aVillagerLongVanishedIsForgottenThoughItKeepsUnreadableHearsay()
		throws Exception {

		final UUID villagerId = UUID.randomUUID();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Dusk
			    seen: %d
			    players:
			      %s:
			        hearsay:
			        - scrawl
			""".formatted(villagerId,
				System.currentTimeMillis() - FORTY_DAYS_MILLIS, UUID.randomUUID()));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.flush();

		assertFalse(store.hasProfile(villagerId));
		assertFalse(YamlConfiguration.loadConfiguration(file)
			.contains("villagers." + villagerId));
	}

	@Test
	void gossipRoundFormsKinBetweenNearbyNamesakes() {
		final UUID firstId = UUID.randomUUID();
		final UUID secondId = UUID.randomUUID();
		final org.bukkit.World world = mock(org.bukkit.World.class);
		when(world.getUID()).thenReturn(UUID.randomUUID());
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(firstId, persona("Edric Dusk"), "FARMER");
		store.register(secondId, persona("Mira Dusk"), "LIBRARIAN");
		store.updateLocation(firstId, new org.bukkit.Location(world, 0, 64, 0));
		store.updateLocation(secondId,
			new org.bukkit.Location(world, 10, 64, 0));

		// Only one pair exists and kinship needs no roll — deterministic
		store.spreadGossip();

		assertEquals(Relationship.Type.KIN,
			store.tieBetween(firstId, secondId).type());
		assertEquals(Relationship.Type.KIN,
			store.tieBetween(secondId, firstId).type());
	}

	@Test
	void openChainRoundTripsAcrossInstances() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.recordConversation(villagerId, playerId);

		assertTrue(store.openChain(villagerId, playerId, 3, "The Lost Ledger"));
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final ChainState chain = reloaded.chainState(villagerId, playerId);
		assertNotNull(chain);
		assertEquals(2, chain.step());
		assertEquals(3, chain.length());
		assertEquals("The Lost Ledger", chain.lastTitle());
	}

	@Test
	void openChainRefusedWhilePendingOrUnknown() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");

		assertFalse(store.openChain(UUID.randomUUID(), playerId, 2, "X"));
		assertTrue(store.openChain(villagerId, playerId, 2, "First"));
		assertFalse(store.openChain(villagerId, playerId, 3, "Second"));
		assertEquals("First",
			store.chainState(villagerId, playerId).lastTitle());
	}

	@Test
	void advanceChainBumpsStepAndTitle() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.recordConversation(villagerId, playerId);
		store.openChain(villagerId, playerId, 3, "Step One");

		store.advanceChain(villagerId, playerId, "Step Two");
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		final ChainState chain = reloaded.chainState(villagerId, playerId);
		assertEquals(3, chain.step());
		assertEquals("Step Two", chain.lastTitle());
	}

	@Test
	void clearChainForgetsTheChain() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.recordConversation(villagerId, playerId);
		store.openChain(villagerId, playerId, 2, "Step One");

		store.clearChain(villagerId, playerId);
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertNull(reloaded.chainState(villagerId, playerId));
	}

	@Test
	void malformedChainStateIsSkippedOnLoad() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.recordConversation(villagerId, playerId);
		store.flush();

		final File file = new File(dataFolder, "villager-profiles.yml");
		final YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
		final String base = "villagers." + villagerId + ".players." + playerId;
		cfg.set(base + ".chain.step", 9);
		cfg.set(base + ".chain.length", 2);
		cfg.set(base + ".chain.lastTitle", "Broken");
		cfg.save(file);

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertNull(reloaded.chainState(villagerId, playerId));
	}

	@Test
	void gossipRoundForgetsStaleMemoryButKeepsFreshHearsay() {
		final UUID villagerId = UUID.randomUUID();
		final UUID gonePlayer = UUID.randomUUID();
		final UUID talkedOfPlayer = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Mira Bloom"), "LIBRARIAN");
		store.recordConversation(villagerId, gonePlayer);
		store.recordConversation(villagerId, talkedOfPlayer);
		store.addHearsay(villagerId, talkedOfPlayer,
			hearsay("Turnip Trouble", "Edric Stone"));
		final long longAgo = System.currentTimeMillis() - FORTY_DAYS_MILLIS;
		store.get(villagerId).getPlayers().values()
			.forEach(memory -> memory.setLastSeen(longAgo));

		store.spreadGossip();

		final Map<UUID, PlayerMemory> players =
			store.get(villagerId).getPlayers();
		assertEquals(Set.of(talkedOfPlayer), players.keySet());
		assertEquals(0, players.get(talkedOfPlayer).getConversations());
		assertEquals(1, players.get(talkedOfPlayer).getHearsay().size());
	}

	@Test
	void onlyProfilesUnseenAndRememberingNoOneArePrunedOnLoad() {
		final UUID vanishedId = UUID.randomUUID();
		final UUID seenId = UUID.randomUUID();
		final UUID rememberedId = UUID.randomUUID();
		final long longAgo = System.currentTimeMillis() - FORTY_DAYS_MILLIS;
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(vanishedId, persona("Edric Dusk"), "FARMER");
		store.register(seenId, persona("Mira Dusk"), "LIBRARIAN");
		store.register(rememberedId, persona("Goran Ashe"), "CLERIC");
		store.updateLocation(vanishedId, at(0, 0));
		store.recordConversation(rememberedId, UUID.randomUUID());
		store.recordConversation(vanishedId, UUID.randomUUID());
		store.get(vanishedId).getPlayers().values()
			.forEach(memory -> memory.setLastSeen(longAgo));
		store.get(vanishedId).setSeen(longAgo);
		store.get(rememberedId).setSeen(longAgo);
		store.addTie(seenId, vanishedId, Relationship.Type.KIN);
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertFalse(reloaded.hasProfile(vanishedId),
			"a stored location is no sign of life once it is that old");
		assertTrue(reloaded.hasProfile(seenId));
		assertTrue(reloaded.hasProfile(rememberedId));
		assertTrue(reloaded.tieTargets(seenId).isEmpty());
	}

	@Test
	void aSightingRefreshesASeenTimeAboutToRunOut() {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.updateLocation(villagerId, at(0, 0));
		store.get(villagerId).setSeen(
			System.currentTimeMillis() - FORTY_DAYS_MILLIS);
		store.flush();

		store.updateLocation(villagerId, at(0, 0));
		store.flush();

		assertTrue(new VillagerProfileStore(plugin).hasProfile(villagerId));
	}

	@Test
	void aSightingSoonAfterTheLastLeavesTheFileAlone() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Edric Stone"), "FARMER");
		store.updateLocation(villagerId, at(0, 0));
		store.flush();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.delete(file.toPath());

		store.updateLocation(villagerId, at(5, 5));
		store.flush();

		assertFalse(file.exists(), "a chunk load must not rewrite the file");
	}

	/** Saved before sightings were stamped: no location, no seen, no memory. */
	@Test
	void aProfileFromBeforeSightingsWereStampedSurvivesTheFirstLoad()
		throws Exception {

		final UUID villagerId = UUID.randomUUID();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Stone
			    profession: FARMER
			""".formatted(villagerId));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.flush();

		assertTrue(store.hasProfile(villagerId));
		final long seen = YamlConfiguration.loadConfiguration(file)
			.getLong("villagers." + villagerId + ".seen");
		assertTrue(seen > System.currentTimeMillis() - DAY_MILLIS,
			"its clock has to start on the first load, and stay started");
	}

	@Test
	void aProfileSeenRecentlyWithoutALocationSurvivesLoad() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		Files.writeString(new File(dataFolder, "villager-profiles.yml").toPath(),
			"""
			villagers:
			  %s:
			    name: Edric Stone
			    seen: %d
			""".formatted(villagerId, System.currentTimeMillis() - DAY_MILLIS));

		assertTrue(new VillagerProfileStore(plugin).hasProfile(villagerId));
	}

	/** Time the server stood still is time nobody could be seen in. */
	@Test
	void aServerSwitchedOffForLongForgetsNobodyOnItsNextStart()
		throws Exception {

		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final long longAgo = System.currentTimeMillis() - FORTY_DAYS_MILLIS;
		Files.writeString(new File(dataFolder, "villager-profiles.yml").toPath(),
			"""
			saved-at: %d
			villagers:
			  %s:
			    name: Edric Stone
			    seen: %d
			    players:
			      %s:
			        conversations: 3
			        lastSeen: %d
			        events:
			        - {type: QUEST_COMPLETED, title: Turnips, at: %d}
			""".formatted(longAgo, villagerId, longAgo, playerId, longAgo,
				longAgo));

		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		assertTrue(store.hasProfile(villagerId));
		store.spreadGossip();

		final PlayerMemory memory = store.get(villagerId).getPlayers().get(playerId);
		assertNotNull(memory, "nor on its first gossip round");
		assertEquals(3, memory.getConversations());
	}

	@Test
	void aSaveIsStampedWithTheTimeTheStoreHadReached() {
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(UUID.randomUUID(), persona("Edric Stone"), "FARMER");
		final long before = System.currentTimeMillis();
		store.flush();

		final long savedAt = YamlConfiguration.loadConfiguration(
			new File(dataFolder, "villager-profiles.yml")).getLong("saved-at");
		assertTrue(savedAt >= before && savedAt <= System.currentTimeMillis());
	}

	@Test
	void aMemoryPrunedOnLoadIsGoneFromTheFileOnTheNextFlush() throws Exception {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final File file = new File(dataFolder, "villager-profiles.yml");
		Files.writeString(file.toPath(), """
			villagers:
			  %s:
			    name: Edric Stone
			    seen: %d
			    players:
			      %s:
			        lastSeen: %d
			""".formatted(villagerId, System.currentTimeMillis(), playerId,
				System.currentTimeMillis() - FORTY_DAYS_MILLIS));

		new VillagerProfileStore(plugin).flush();

		assertFalse(YamlConfiguration.loadConfiguration(file)
			.contains("villagers." + villagerId + ".players." + playerId));
	}

	@Test
	void oldPlayerMemoryIsPrunedOnLoad() {
		final UUID villagerId = UUID.randomUUID();
		final UUID playerId = UUID.randomUUID();
		final VillagerProfileStore store = new VillagerProfileStore(plugin);
		store.register(villagerId, persona("Mira Bloom"), "LIBRARIAN");
		store.recordConversation(villagerId, playerId);

		// Age the memory beyond the retention window and persist it
		store.get(villagerId).getPlayers().get(playerId)
			.setLastSeen(System.currentTimeMillis() - FORTY_DAYS_MILLIS);
		store.flush();

		final VillagerProfileStore reloaded = new VillagerProfileStore(plugin);
		assertTrue(reloaded.get(villagerId).getPlayers().isEmpty());
	}
}
