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

package com.adeptum.questai.quest;

import com.adeptum.questai.model.world.quest.Quest;
import com.adeptum.questai.model.world.quest.QuestObjective;
import com.adeptum.questai.utility.GuiItems;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryPackageTest {

	private ServerMock server;

	@BeforeEach
	void setUp() {
		server = MockBukkit.mock();
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	private static Quest deliveryTo(final String recipientName) {
		final QuestObjective objective = new QuestObjective();
		objective.setType(QuestObjective.Type.DELIVERY);
		objective.setTarget(recipientName);
		final Quest quest = new Quest();
		quest.setObjective(objective);
		return quest;
	}

	@Test
	void aPackageIsForItsOwnQuestOnly() {
		final Quest quest = deliveryTo("Mira Bloom");
		final ItemStack parcel = DeliveryPackage.create(quest);

		assertTrue(DeliveryPackage.isFor(parcel, quest));
		assertFalse(DeliveryPackage.isFor(parcel, deliveryTo("Mira Bloom")));
		assertFalse(DeliveryPackage.isFor(null, quest));
	}

	@Test
	void aBundleNamedLikeAPackageIsNone() {
		final Quest quest = deliveryTo("Mira Bloom");
		final ItemStack named = GuiItems.item(Material.BUNDLE,
			"§6Sealed Package for Mira Bloom");

		assertFalse(DeliveryPackage.isFor(named, quest));
	}

	@Test
	void anInventoryCarriesThePackageWhereverItLies() {
		final Quest quest = deliveryTo("Mira Bloom");
		final Inventory inventory = server.createInventory(null, 27);
		assertFalse(DeliveryPackage.carried(inventory, quest));

		inventory.setItem(20, DeliveryPackage.create(quest));

		assertTrue(DeliveryPackage.carried(inventory, quest));
	}
}
