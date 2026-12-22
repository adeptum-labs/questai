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

package com.adeptum.questai;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.StringReader;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * Pins down how the model settings are read out of config.yml.
 *
 * <p>The api key is written as a flat "openai.api-key" key rather than
 * inside an "openai:" block, and the settings beside it have to be written
 * the same way: a real block at that path shadows the flat key and reads
 * back as unset, which shuts the plugin down on start with no key.
 */
class PluginConfigTest {

	private static YamlConfiguration read(final String yaml) {
		return YamlConfiguration.loadConfiguration(new StringReader(yaml));
	}

	@Test
	void flatKeysBesideTheApiKeyAllRead() {
		final YamlConfiguration config = read("""
			openai.api-key: "KEY"
			openai.model: "gpt-test"
			openai.reasoning-effort: "high"
			openai.timeout-seconds: 20
			openai.max-retries: 3
			""");

		assertEquals("KEY", config.getString("openai.api-key"));
		assertEquals(new Plugin.ModelSettings("gpt-test",
			"high", Duration.ofSeconds(20), 3, null), Plugin.modelSettings(config));
	}

	@Test
	void settingsLeftOutFallBackToTheirDefaults() {
		final YamlConfiguration config = read("openai.api-key: \"KEY\"\n");

		assertEquals("KEY", config.getString("openai.api-key"));
		assertEquals(new Plugin.ModelSettings("gpt-6-luna",
			"none", Duration.ofSeconds(10), 1, null), Plugin.modelSettings(config));
	}

	/** The trap: a block at "openai" hides the flat key sitting beside it. */
	@Test
	void aBlockAtOpenaiWouldHideTheApiKey() {
		final YamlConfiguration config = read("""
			openai.api-key: "KEY"
			openai:
			  timeout-seconds: 10
			""");

		assertNull(config.getString("openai.api-key"));
	}

	@Test
	void outOfRangeSettingsAreClamped() {
		final YamlConfiguration config = read("""
			openai.timeout-seconds: 0
			openai.max-retries: -2
			""");

		assertEquals(new Plugin.ModelSettings("gpt-6-luna",
			"none", Duration.ofSeconds(1), 0, null), Plugin.modelSettings(config));
	}

	@Test
	void apiKeyComesFromTheConfigFirst() {
		final YamlConfiguration config = read("openai.api-key: \"KEY\"\n");

		assertEquals(Optional.of("KEY"), Plugin.apiKey(config,
			Map.of(Plugin.API_KEY_VARIABLE, "ENV")));
	}

	@Test
	void blankConfigKeyFallsBackToTheEnvironment() {
		final YamlConfiguration config = read("openai.api-key: \" \"\n");

		assertEquals(Optional.of("ENV"), Plugin.apiKey(config,
			Map.of(Plugin.API_KEY_VARIABLE, "ENV")));
	}

	@Test
	void noKeyAnywhereLeavesItUnset() {
		final YamlConfiguration config = read("openai.api-key: \"\"\n");

		assertEquals(Optional.empty(), Plugin.apiKey(config, Map.of()));
	}

	@Test
	void absentKeyAndBlankEnvironmentLeaveItUnset() {
		assertEquals(Optional.empty(), Plugin.apiKey(new YamlConfiguration(),
			Map.of(Plugin.API_KEY_VARIABLE, "  ")));
	}

	@Test
	void surroundingWhitespaceIsStripped() {
		final YamlConfiguration config = read("openai.api-key: \" KEY \"\n");

		assertEquals(Optional.of("KEY"), Plugin.apiKey(config, Map.of()));
		assertEquals(Optional.of("ENV"), Plugin.apiKey(new YamlConfiguration(),
			Map.of(Plugin.API_KEY_VARIABLE, " ENV\n")));
	}

	@Test
	void oldPlaceholderCountsAsNoKey() {
		final YamlConfiguration config =
			read("openai.api-key: \"YOUR_OPENAI_API_KEY_HERE\"\n");

		assertEquals(Optional.of("ENV"), Plugin.apiKey(config,
			Map.of(Plugin.API_KEY_VARIABLE, "ENV")));
	}

	@Test
	void baseUrlIsReadAndStripped() {
		final YamlConfiguration config =
			read("openai.base-url: \" http://localhost:11434/v1 \"\n");

		assertEquals("http://localhost:11434/v1",
			Plugin.modelSettings(config).baseUrl());
	}

	@Test
	void blankBaseUrlMeansTheDefaultEndpoint() {
		final YamlConfiguration config = read("openai.base-url: \" \"\n");

		assertNull(Plugin.modelSettings(config).baseUrl());
	}

	@Test
	void onlyTheDefaultEndpointRequiresAKey() {
		assertAll(
			() -> assertTrue(Plugin.lacksRequiredKey(Optional.empty(), null)),
			() -> assertFalse(Plugin.lacksRequiredKey(Optional.of("KEY"), null)),
			() -> assertFalse(Plugin.lacksRequiredKey(Optional.empty(),
				"http://localhost:11434/v1")));
	}

	/**
	 * Reads the tracked source rather than the built copy, which a local
	 * build may have filled with a real key.
	 */
	@Test
	void trackedDefaultsCarryEveryKeyAndOnlyAKeyPlaceholder() {
		final YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
			new File("src/main/config/config.yml"));

		assertAll(
			() -> assertEquals("${questai.openai.api-key}",
				defaults.getString("openai.api-key")),
			() -> assertEquals("", defaults.getString("openai.base-url")),
			() -> assertEquals("gpt-6-luna", defaults.getString("openai.model")),
			() -> assertEquals("none",
				defaults.getString("openai.reasoning-effort")),
			() -> assertEquals(10L, defaults.getLong("openai.timeout-seconds")),
			() -> assertEquals(1, defaults.getInt("openai.max-retries")),
			() -> assertTrue(defaults.getBoolean("resourcepack.enabled", false)),
			() -> assertEquals(8163, defaults.getInt("resourcepack.port")),
			() -> assertEquals("", defaults.getString("resourcepack.hostname")),
			() -> assertTrue(defaults.getBoolean("rats.enabled", false)),
			() -> assertTrue(
				defaults.getBoolean("villages.nameplate.enabled", false)),
			() -> assertEquals(64.0,
				defaults.getDouble("villages.nameplate.radius")),
			() -> assertTrue(
				defaults.getBoolean("villages.fortify.enabled", false)),
			() -> assertEquals(300L,
				defaults.getLong("villages.fortify.stage-interval-seconds")),
			() -> assertEquals(60L,
				defaults.getLong("villages.fortify.pulse-interval-seconds")),
			() -> assertEquals(96.0,
				defaults.getDouble("villages.fortify.witness-radius")),
			() -> assertTrue(
				defaults.getBoolean("villages.teleport.enabled", false)),
			() -> assertEquals(120,
				defaults.getInt("villages.teleport.cooldown-seconds")),
			() -> assertTrue(
				defaults.getBoolean("villages.commissions.enabled", false)),
			() -> assertEquals(1.0,
				defaults.getDouble("villages.commissions.speed")),
			() -> assertTrue(
				defaults.getBoolean("villages.caravan.enabled", false)),
			() -> assertEquals(2,
				defaults.getInt("villages.caravan.ambushes")),
			() -> assertEquals(150,
				defaults.getInt("villages.caravan.min-distance")),
			() -> assertEquals(800,
				defaults.getInt("villages.caravan.max-distance")));
	}
}
