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


package com.adeptum.questai.fortify;

import com.adeptum.questai.mob.MobForge;
import com.adeptum.questai.village.VillageRegistry;
import com.adeptum.questai.villager.VillagerProfileStore;
import java.nio.file.Files;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Donations go only toward works whose drawings were found writable at the
 * start. MockBukkit knows no hanging lantern, so here every drawing reads
 * as unwritable and each tier is set aside as the works start.
 */
class WorkDonationTest {

	private static final String ROW = "village";

	private ServerMock server;
	private PluginMock plugin;
	private VillageFortification fortification;
	private PlayerMock donor;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
		plugin = MockBukkit.createMockPlugin();
		fortification = new VillageFortification(plugin,
			mock(VillageRegistry.class), new VillageWorksStore(plugin),
			new VillagerProfileStore(plugin), mock(MobForge.class));
		donor = server.addPlayer();
		donor.getInventory().addItem(new ItemStack(Material.COBBLESTONE, 16));
	}

	@AfterEach
	void tearDown() {
		fortification.onDisable();
		MockBukkit.unmock();
	}

	private int carried() {
		return donor.getInventory().all(Material.COBBLESTONE).values().stream()
			.mapToInt(ItemStack::getAmount).sum();
	}

	@Test
	void aDonationToWorksNobodyCanReadTakesNothing() throws Exception {
		Files.createDirectories(plugin.getDataFolder().toPath());
		Files.writeString(plugin.getDataFolder().toPath()
			.resolve("village-works.yml"), "works:\n  " + ROW
			+ ":\n    tier: 3\n    site:\n      world: nowhere\n");
		fortification = new VillageFortification(plugin,
			mock(VillageRegistry.class), new VillageWorksStore(plugin),
			new VillagerProfileStore(plugin), mock(MobForge.class));
		fortification.onEnable();

		fortification.donate(donor, ROW);

		assertEquals(16, carried());
		assertEquals("§7Nobody can make out how far the works have got, so "
			+ "nothing is taken toward them.", donor.nextMessage());
	}

	@Test
	void aDonorIsToldTheWorksAreSetAsideAndKeepsTheirMaterial() {
		fortification.onEnable();
		assertFalse(fortification.canBuild(VillageWork.WATCHTOWER));

		fortification.donate(donor, ROW);

		assertEquals(16, carried());
		assertEquals("§7The plans for a watchtower cannot be built, so "
			+ "nothing is taken toward it.", donor.nextMessage());
	}
}
