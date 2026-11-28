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

import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.TRUNCATE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The YAML file a store keeps its rows in: reads it row by row, and writes
 * it back a moment after it changes rather than on every change.
 *
 * <p>{@link #markDirty} may be called from any thread. The store's writer
 * runs on the server thread, where the store's state lives, and only the
 * finished text goes to disk off it, through a temporary file moved over the
 * old one so a crash mid-write leaves the previous file whole.
 *
 * <p>A row the store cannot read is kept as it was found and written back
 * with the rest, until the store files a row of its own under that key or
 * {@link #forget forgets} the row it lay under, so one corrupt line costs
 * nobody their paid order or donated tally the next time the file is saved.
 */
public final class YamlFile {

	/**
	 * A second: long enough to fold the burst one event makes (a raid
	 * remembered by every villager for every player) into one write, short
	 * enough that a crash loses no more than that second.
	 */
	public static final long FLUSH_DELAY_TICKS = 20L;
	/**
	 * A minute: the longest a save that keeps failing, on a full or
	 * read-only disk, waits before it renders the store and tries again.
	 */
	/* default */ static final long MAX_RETRY_DELAY_TICKS = 60 * 20L;

	private final JavaPlugin plugin;
	private final File file;
	private final Consumer<YamlConfiguration> writer;
	/** Unreadable rows by full path, as plain maps and lists. */
	private final Map<String, Object> keptRows = new LinkedHashMap<>();
	/** Unreadable list items by the full path of their list. */
	private final Map<String, List<Object>> keptItems = new LinkedHashMap<>();

	private final AtomicBoolean dirty = new AtomicBoolean();
	private final AtomicBoolean scheduled = new AtomicBoolean();
	private final AtomicLong generation = new AtomicLong();
	/** Ticks a change waits for its write: doubled by each failed save. */
	private final AtomicLong delay = new AtomicLong(FLUSH_DELAY_TICKS);
	/** The last snapshot given to an async write. */
	private final AtomicReference<Snapshot> handedOff = new AtomicReference<>();
	private final Object writeLock = new Object();
	/** The newest snapshot on disk; guarded by {@link #writeLock}. */
	private long written;

	/**
	 * @param writer fills a fresh configuration with the store's rows; runs
	 *               on the server thread
	 */
	public YamlFile(final JavaPlugin plugin, final String fileName,
		final Consumer<YamlConfiguration> writer) {

		this.plugin = plugin;
		this.file = new File(plugin.getDataFolder(), fileName);
		this.writer = writer;
	}

	/**
	 * The file's contents; empty while the file does not exist yet. A file
	 * that cannot be read as YAML is moved aside and the store starts
	 * empty: the first save would otherwise replace every row in it, while
	 * refusing to save would lose everything done until someone mends it.
	 */
	public YamlConfiguration load() {
		final YamlConfiguration config = new YamlConfiguration();
		if (!file.exists()) {
			return config;
		}
		try {
			config.load(file);
			return config;
		} catch (final IOException | InvalidConfigurationException e) {
			setAside(e);
			return new YamlConfiguration();
		}
	}

	private void setAside(final Exception cause) {
		final Path target = file.toPath();
		final Path aside = target.resolveSibling(target.getFileName()
			+ ".corrupt-" + System.currentTimeMillis());
		try {
			Files.move(target, aside);
			plugin.getLogger().log(Level.SEVERE, "Could not read "
				+ file.getName() + "; moved it to " + aside
				+ " and started empty", cause);
		} catch (final IOException e) {
			cause.addSuppressed(e);
			plugin.getLogger().log(Level.SEVERE, "Could not read "
				+ file.getName() + " nor move it aside; the next save may "
				+ "replace it", cause);
		}
	}

	/**
	 * Hands every row under {@code path} to the reader. A row that is not a
	 * section, or that the reader throws on, is logged and kept whole. The
	 * section may be a row being read itself, to read its parts one by one.
	 */
	public void readRows(final ConfigurationSection config, final String path,
		final BiConsumer<String, ConfigurationSection> reader) {

		final ConfigurationSection root = config.getConfigurationSection(path);
		if (root == null) {
			return;
		}
		final String rootPath = fullPath(config, path);
		for (final String key : root.getKeys(false)) {
			final Object raw = root.get(key);
			final String rowPath = rootPath + "." + key;
			try {
				if (!(raw instanceof ConfigurationSection row)) {
					throw new IllegalArgumentException("not a section");
				}
				reader.accept(key, row);
			} catch (final RuntimeException e) {
				warn(rowPath, e);
				// Kept whole, so nothing kept from inside it may be added twice
				drop(rowPath);
				keptRows.put(rowPath, plain(raw));
			}
		}
	}

	/**
	 * Hands every item of the list at {@code path} to the reader. An item
	 * that is not a map, or that the reader throws on, is logged and kept.
	 */
	public void readItems(final ConfigurationSection config, final String path,
		final Consumer<Map<?, ?>> reader) {

		final List<?> items = config.getList(path);
		if (items == null) {
			return;
		}
		final String listPath = fullPath(config, path);
		for (final Object raw : items) {
			try {
				reader.accept(asMap(raw));
			} catch (final RuntimeException e) {
				warn(listPath + " item " + raw, e);
				keptItems.computeIfAbsent(listPath, key -> new ArrayList<>())
					.add(plain(raw));
			}
		}
	}

	private static String fullPath(final ConfigurationSection config,
		final String path) {

		final String base = config.getCurrentPath();
		return base == null || base.isEmpty() ? path : base + "." + path;
	}

	/**
	 * Drops whatever unreadable rows and list items are kept at or under
	 * {@code path}, for a store that has just removed the row they belong
	 * to: written back, they would bring that row back from the dead. On
	 * the server thread, like the writer that reads what is kept.
	 */
	public void forget(final String path) {
		if (drop(path)) {
			markDirty();
		}
	}

	private boolean drop(final String path) {
		final Predicate<String> doomed = atOrUnder(path);
		final boolean rows = keptRows.keySet().removeIf(doomed);
		return keptItems.keySet().removeIf(doomed) || rows;
	}

	/**
	 * Whether unreadable rows or list items are kept at or under
	 * {@code path}, for a store that would otherwise take the row they
	 * belong to for empty. On the server thread, like {@link #forget}.
	 */
	public boolean keeps(final String path) {
		final Predicate<String> kept = atOrUnder(path);
		return keptRows.keySet().stream().anyMatch(kept)
			|| keptItems.keySet().stream().anyMatch(kept);
	}

	private static Predicate<String> atOrUnder(final String path) {
		final String under = path + ".";
		return kept -> kept.equals(path) || kept.startsWith(under);
	}

	private static Map<?, ?> asMap(final Object raw) {
		if (raw instanceof ConfigurationSection section) {
			return section.getValues(false);
		}
		if (raw instanceof Map<?, ?> map) {
			return map;
		}
		throw new IllegalArgumentException("not a map");
	}

	private void warn(final String what, final RuntimeException e) {
		plugin.getLogger().log(Level.WARNING, "Skipping malformed " + what
			+ " in " + file.getName() + "; it is kept as found", e);
	}

	/**
	 * Notes that the store changed and schedules one write for the whole
	 * burst. Safe from any thread; while the plugin is shutting down nothing
	 * is scheduled and the final {@link #flush} picks the change up.
	 */
	public void markDirty() {
		dirty.set(true);
		if (!plugin.isEnabled() || !scheduled.compareAndSet(false, true)) {
			return;
		}
		try {
			plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
				scheduled.set(false);
				final Snapshot snapshot = snapshot();
				if (snapshot != null) {
					handedOff.set(snapshot);
					plugin.getServer().getScheduler()
						.runTaskAsynchronously(plugin, () -> write(snapshot));
				}
			}, delay.get());
		} catch (final IllegalPluginAccessException e) {
			// Disabled since the check above, from another thread: the
			// shutdown flush writes the change unless it already ran
			scheduled.set(false);
			plugin.getLogger().log(Level.FINE,
				"Left " + file.getName() + " for the shutdown flush", e);
		}
	}

	/**
	 * Writes any pending change now, on the calling server thread; for
	 * shutdown, so nothing is lost on stop. A snapshot already handed off is
	 * written here too unless it has landed, as the scheduler drops async
	 * tasks not yet started once the plugin is disabled; it is written even
	 * when the writer throws on the pending change.
	 */
	public void flush() {
		Snapshot snapshot = handedOff.get();
		try {
			final Snapshot latest = snapshot();
			if (latest != null) {
				snapshot = latest;
			}
		} finally {
			if (snapshot != null && !write(snapshot)) {
				plugin.getLogger().severe("Could not save " + file.getName()
					+ " on stop; the changes since its last save are lost");
			}
		}
	}

	/** The store as text, or null when nothing changed since the last. */
	private Snapshot snapshot() {
		if (!dirty.getAndSet(false)) {
			return null;
		}
		try {
			final String text = render();
			return new Snapshot(generation.incrementAndGet(), text);
		} catch (final RuntimeException e) {
			// Still dirty, or a writer that failed once would drop the change
			// and the shutdown flush would find nothing to write
			dirty.set(true);
			throw e;
		}
	}

	private String render() {
		final YamlConfiguration config = new YamlConfiguration();
		writer.accept(config);
		// A live row filed under a kept row's key has replaced it for good:
		// merging the two would leave the kept fields as unreadable as ever
		keptRows.entrySet().removeIf(kept -> config.contains(kept.getKey()));
		keptRows.forEach((path, raw) -> restore(config, path, raw));
		keptItems.forEach((path, items) -> {
			final List<Object> list =
				new ArrayList<>(config.getList(path, List.of()));
			list.addAll(items);
			config.set(path, list);
		});
		return config.saveToString();
	}

	private static void restore(final YamlConfiguration config,
		final String path, final Object raw) {

		if (raw instanceof Map<?, ?> map) {
			config.createSection(path, map);
		} else {
			config.set(path, raw);
		}
	}

	/**
	 * Writes the snapshot unless it or a newer one is already on disk: the
	 * shutdown flush may overtake a write that was handed off just before.
	 *
	 * @return whether the snapshot, or a newer one, is on disk
	 */
	private boolean write(final Snapshot snapshot) {
		synchronized (writeLock) {
			if (snapshot.generation() > written) {
				save(snapshot);
			}
			final boolean landed = snapshot.generation() <= written;
			if (landed) {
				// On disk, or overtaken by a newer save: the shutdown flush
				// no longer needs this copy of the whole file
				handedOff.compareAndSet(snapshot, null);
			}
			return landed;
		}
	}

	/** Guarded by {@link #writeLock}. */
	private void save(final Snapshot snapshot) {
		final Path target = file.toPath();
		final Path temp = target.resolveSibling(target.getFileName() + ".tmp");
		try {
			Files.createDirectories(target.getParent());
			writeFully(temp, snapshot.text());
			moveOver(temp, target);
			written = snapshot.generation();
			if (delay.getAndSet(FLUSH_DELAY_TICKS) != FLUSH_DELAY_TICKS) {
				plugin.getLogger().info("Saved " + file.getName() + " again");
			}
		} catch (final IOException e) {
			failed(e);
			// Retried a delay later, or by the shutdown flush once stopping
			markDirty();
			deleteQuietly(temp);
		}
	}

	/** Traces the first failure of a streak; the rest only lengthen it. */
	private void failed(final IOException e) {
		final long failedDelay = delay.getAndUpdate(
			current -> Math.min(2 * current, MAX_RETRY_DELAY_TICKS));
		if (failedDelay == FLUSH_DELAY_TICKS) {
			plugin.getLogger().log(Level.SEVERE, "Could not save "
				+ file.getName() + "; trying again until it saves", e);
		} else {
			plugin.getLogger().fine("Still could not save " + file.getName()
				+ ": " + e);
		}
	}

	private static void writeFully(final Path path, final String text)
		throws IOException {

		try (FileChannel channel =
			FileChannel.open(path, CREATE, TRUNCATE_EXISTING, WRITE)) {
			final ByteBuffer bytes =
				ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
			while (bytes.hasRemaining()) {
				channel.write(bytes);
			}
			channel.force(true);
		}
	}

	private static void moveOver(final Path temp, final Path target)
		throws IOException {

		try {
			Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
		} catch (final AtomicMoveNotSupportedException e) {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static void deleteQuietly(final Path path) {
		try {
			Files.deleteIfExists(path);
		} catch (final IOException ignored) {
			// The next write truncates it anyway
		}
	}

	/**
	 * A copy of a loaded value that no longer shares anything with the
	 * configuration it came from, so writing it back never aliases it.
	 */
	private static Object plain(final Object raw) {
		if (raw instanceof ConfigurationSection section) {
			final Map<String, Object> map = new LinkedHashMap<>();
			section.getValues(false).forEach((key, value) ->
				map.put(key, plain(value)));
			return map;
		}
		if (raw instanceof Map<?, ?> source) {
			final Map<Object, Object> map = new LinkedHashMap<>();
			source.forEach((key, value) -> map.put(key, plain(value)));
			return map;
		}
		if (raw instanceof List<?> list) {
			return list.stream().map(YamlFile::plain).toList();
		}
		return raw;
	}

	/**
	 * Reads an integer, refusing a non-numeric value rather than silently
	 * defaulting it to zero, so a corrupt row is skipped as malformed.
	 * Missing reads as zero.
	 */
	public static int readInt(final ConfigurationSection section,
		final String path) {

		return number(section, path).intValue();
	}

	/** As {@link #readInt}, for a long. */
	public static long readLong(final ConfigurationSection section,
		final String path) {

		return number(section, path).longValue();
	}

	/** As {@link #readInt}, for a double. */
	public static double readDouble(final ConfigurationSection section,
		final String path) {

		return number(section, path).doubleValue();
	}

	private static Number number(final ConfigurationSection section,
		final String path) {

		final Object raw = section.get(path);
		if (raw == null) {
			return 0;
		}
		if (!(raw instanceof Number number)) {
			throw new IllegalArgumentException(path + " is not a number");
		}
		return number;
	}

	private record Snapshot(long generation, String text) {
	}
}
