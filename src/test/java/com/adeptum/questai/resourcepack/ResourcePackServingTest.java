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

package com.adeptum.questai.resourcepack;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;

/** The pack as players meet it: sent on joining, served for download. */
class ResourcePackServingTest {

	private ServerMock server;
	private PluginMock plugin;
	private ResourcePackManager packs;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		plugin.getConfig().set("resourcepack.port", 0);
		plugin.getConfig().set("resourcepack.hostname", "pack.example");
		packs = new ResourcePackManager(plugin);
		server.getPluginManager().registerEvents(packs, plugin);
	}

	@AfterEach
	void tearDown() {
		packs.onDisable();
		MockBukkit.unmock();
	}

	/** Takes the pack it is sent, which the mock player cannot. */
	private static final class PackTaker extends PlayerMock {
		private final List<String> urls = new ArrayList<>();

		private PackTaker(final ServerMock server) {
			super(server, "Taker");
		}

		@Override
		public void setResourcePack(final String url, final byte[] hash,
			final Component prompt, final boolean force) {

			urls.add(url);
		}
	}

	private PackTaker join() {
		final PackTaker player = new PackTaker(server);
		server.addPlayer(player);
		server.getScheduler().performTicks(20);
		return player;
	}

	@Test
	void aDisabledPackListensForNoJoinAndSendsNothing() {
		plugin.getConfig().set("resourcepack.enabled", false);
		packs.onEnable();

		assertTrue(Arrays.stream(
				PlayerJoinEvent.getHandlerList().getRegisteredListeners())
			.noneMatch(listener -> listener.getPlugin() == plugin));
		assertEquals(List.of(), join().urls);
	}

	@Test
	void aJoiningPlayerIsSentThePackItCanDownload() throws IOException,
		InterruptedException {

		packs.onEnable();

		final List<String> urls = join().urls;
		assertEquals(1, urls.size());
		assertTrue(urls.getFirst().startsWith("http://pack.example:"));
		final String local =
			urls.getFirst().replace("pack.example", "127.0.0.1");
		try (HttpClient client = HttpClient.newHttpClient()) {
			final HttpResponse<byte[]> download = client.send(
				HttpRequest.newBuilder(URI.create(local)).build(),
				HttpResponse.BodyHandlers.ofByteArray());
			assertEquals(200, download.statusCode());
			assertArrayEquals(
				ResourcePackManager.zip(ResourcePackManager.packEntries()),
				download.body());
		}
	}
}
