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

package com.adeptum.questai.utility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class YamlFileTest {

	private static final String NAME = "rows.yml";

	@TempDir
	private Path folder;

	private ServerMock server;
	private JavaPlugin plugin;
	/** What the store would write: one value per key. */
	private final Map<String, Object> rows = new LinkedHashMap<>();
	private final AtomicInteger writes = new AtomicInteger();

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = mock(JavaPlugin.class);
		when(plugin.getDataFolder()).thenReturn(folder.toFile());
		when(plugin.getServer()).thenReturn(server);
		when(plugin.isEnabled()).thenReturn(true);
		when(plugin.getName()).thenReturn("QuestAI");
		final Logger quiet = Logger.getAnonymousLogger();
		quiet.setUseParentHandlers(false);
		when(plugin.getLogger()).thenReturn(quiet);
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private YamlFile file() {
		return new YamlFile(plugin, NAME, config -> {
			writes.incrementAndGet();
			rows.forEach((key, value) -> config.set("rows." + key, value));
		});
	}

	private File onDisk() {
		return folder.resolve(NAME).toFile();
	}

	private YamlConfiguration reread() {
		return YamlConfiguration.loadConfiguration(onDisk());
	}

	/** The scheduler hands an async task to its pool on the tick after. */
	private void letTheFlushRun() {
		server.getScheduler().performTicks(YamlFile.FLUSH_DELAY_TICKS + 1);
	}

	/** Waits out the write handed off the server thread. */
	private void awaitOnDisk(final Predicate<YamlConfiguration> landed)
		throws InterruptedException {

		final long deadline = System.nanoTime() + 5_000_000_000L;
		while (!(onDisk().exists() && landed.test(reread()))) {
			assertTrue(System.nanoTime() < deadline, "the write never landed");
			Thread.sleep(10);
		}
	}

	private void seed(final String yaml) throws IOException {
		Files.writeString(folder.resolve(NAME), yaml);
	}

	@Test
	void aBurstOfChangesIsWrittenOnceAfterTheDelay()
		throws InterruptedException {

		final YamlFile file = file();
		for (int i = 0; i < 40; i++) {
			rows.put("row" + i, i);
			file.markDirty();
		}

		server.getScheduler().performTicks(YamlFile.FLUSH_DELAY_TICKS - 1);
		assertFalse(onDisk().exists(), "nothing may be written before the delay");

		letTheFlushRun();
		awaitOnDisk(saved -> saved.getInt("rows.row39") == 39);
		assertEquals(1, writes.get());
	}

	@Test
	void aChangeAfterTheFlushSchedulesAnother() throws InterruptedException {
		final YamlFile file = file();
		rows.put("a", 1);
		file.markDirty();
		letTheFlushRun();
		awaitOnDisk(saved -> saved.getInt("rows.a") == 1);

		rows.put("a", 2);
		file.markDirty();
		letTheFlushRun();

		awaitOnDisk(saved -> saved.getInt("rows.a") == 2);
		assertEquals(2, writes.get());
	}

	@Test
	void flushWritesAtOnceAndLeavesNoTemporaryFile() {
		final YamlFile file = file();
		rows.put("a", 1);
		file.markDirty();

		file.flush();

		assertEquals(1, reread().getInt("rows.a"));
		assertFalse(folder.resolve(NAME + ".tmp").toFile().exists());
		letTheFlushRun();
		assertEquals(1, writes.get(), "the scheduled flush finds nothing left");
	}

	@Test
	void flushWritesASnapshotStillWaitingForItsWriter() {
		final YamlFile file = file();
		rows.put("a", 1);
		file.markDirty();
		// The snapshot is taken, but its async write is not yet dispatched
		server.getScheduler().performTicks(YamlFile.FLUSH_DELAY_TICKS);

		file.flush();

		assertEquals(1, reread().getInt("rows.a"));
		assertEquals(1, writes.get());
	}

	@Test
	void flushWithNothingChangedWritesNothing() {
		file().flush();

		assertFalse(onDisk().exists());
		assertEquals(0, writes.get());
	}

	@Test
	void whileShuttingDownNothingIsScheduledAndFlushStillWrites() {
		when(plugin.isEnabled()).thenReturn(false);
		final YamlFile file = file();
		rows.put("a", 1);
		file.markDirty();

		letTheFlushRun();
		assertFalse(onDisk().exists());

		file.flush();
		assertEquals(1, reread().getInt("rows.a"));
	}

	@Test
	void aFailedWriteLeavesThePreviousFileWholeAndIsRetried()
		throws IOException {

		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews()
			.contains("posix"));
		seed("rows:\n  a: 1\n");
		final YamlFile file = file();
		rows.put("a", 2);
		file.markDirty();

		// A folder nothing can be created in makes the write fail
		final Set<PosixFilePermission> writable =
			Files.getPosixFilePermissions(folder);
		Files.setPosixFilePermissions(folder,
			PosixFilePermissions.fromString("r-x------"));
		try {
			file.flush();
		} finally {
			Files.setPosixFilePermissions(folder, writable);
		}
		assertEquals(1, reread().getInt("rows.a"));

		file.flush();
		assertEquals(2, reread().getInt("rows.a"));
	}

	@Test
	void aChangeIsStillPendingAfterItsWriterThrew() {
		final AtomicInteger calls = new AtomicInteger();
		final YamlFile file = new YamlFile(plugin, NAME, config -> {
			if (calls.incrementAndGet() == 1) {
				throw new IllegalStateException("half-built row");
			}
			config.set("rows.a", 1);
		});
		file.markDirty();

		assertThrows(IllegalStateException.class, file::flush);
		file.flush();

		assertEquals(1, reread().getInt("rows.a"));
	}

	@Test
	void aMalformedRowIsKeptAndWrittenBack() throws IOException {
		seed("""
			rows:
			  good:
			    value: 1
			  bad:
			    value: lots
			    note: paid
			  scalar: 7
			""");
		final YamlFile file = file();
		final List<String> read = new ArrayList<>();
		file.readRows(file.load(), "rows", (key, row) -> {
			YamlFile.readInt(row, "value");
			read.add(key);
		});
		assertEquals(List.of("good"), read);

		rows.put("good", Map.of("value", 5));
		file.markDirty();
		file.flush();

		final YamlConfiguration saved = reread();
		assertEquals(5, saved.getInt("rows.good.value"));
		assertEquals("lots", saved.getString("rows.bad.value"));
		assertEquals("paid", saved.getString("rows.bad.note"));
		assertEquals(7, saved.getInt("rows.scalar"));
	}

	@Test
	void aLiveRowUnderAKeptKeyReplacesItWhole() throws IOException {
		seed("rows:\n  bad:\n    value: lots\n    note: paid\n");
		final YamlFile file = file();
		file.readRows(file.load(), "rows",
			(key, row) -> YamlFile.readInt(row, "value"));

		rows.put("bad.value", 3);
		file.markDirty();
		file.flush();

		final YamlConfiguration saved = reread();
		assertEquals(3, saved.getInt("rows.bad.value"));
		assertFalse(saved.contains("rows.bad.note"));
	}

	@Test
	void aKeptRowOnceReplacedStaysGoneWhenTheLiveRowIsRemoved()
		throws IOException {

		seed("rows:\n  bad:\n    value: lots\n");
		final YamlFile file = file();
		file.readRows(file.load(), "rows",
			(key, row) -> YamlFile.readInt(row, "value"));
		rows.put("bad.value", 3);
		file.markDirty();
		file.flush();

		rows.remove("bad.value");
		file.markDirty();
		file.flush();

		assertFalse(reread().contains("rows.bad"));
	}

	@Test
	void aMalformedListItemIsKeptAfterTheLiveOnes() throws IOException {
		seed("""
			items:
			- x: 1
			- x: oops
			- loose
			""");
		final YamlFile file = new YamlFile(plugin, NAME,
			config -> config.set("items", List.of(Map.of("x", 2))));
		file.readItems(file.load(), "items",
			item -> ((Number) item.get("x")).intValue());

		file.markDirty();
		file.flush();

		final List<?> items = reread().getList("items");
		assertEquals(3, items.size());
		assertEquals(2, ((Map<?, ?>) items.get(0)).get("x"));
		assertEquals("oops", ((Map<?, ?>) items.get(1)).get("x"));
		assertEquals("loose", items.get(2));
	}

	@Test
	void strictReadersRefuseTextAndReadMissingAsZero() {
		final YamlConfiguration row = new YamlConfiguration();
		row.set("n", 12);
		row.set("d", 1.5);
		row.set("bad", "twelve");

		assertEquals(12, YamlFile.readInt(row, "n"));
		assertEquals(12L, YamlFile.readLong(row, "n"));
		assertEquals(1.5, YamlFile.readDouble(row, "d"));
		assertEquals(0, YamlFile.readInt(row, "missing"));
		assertEquals(0.0, YamlFile.readDouble(row, "missing"));
		assertThrows(IllegalArgumentException.class,
			() -> YamlFile.readLong(row, "bad"));
	}

	@Test
	void aMissingFileLoadsEmpty() {
		assertTrue(file().load().getKeys(false).isEmpty());
	}
}
