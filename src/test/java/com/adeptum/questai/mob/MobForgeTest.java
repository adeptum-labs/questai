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

package com.adeptum.questai.mob;

import java.util.Map;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import static org.junit.jupiter.api.Assertions.*;

class MobForgeTest {

	private MobForge forge;

	@BeforeEach
	void setUp() {
		MockBukkit.mock();
		forge = new MobForge(MockBukkit.createMockPlugin());
	}

	@AfterEach
	void tearDown() {
		MockBukkit.unmock();
	}

	/** One left out would throw only once the gear was rolled. */
	@Test
	void everyEnchantmentGearCanRollIsPutOnIt() {
		for (final GearEnchant enchant : GearEnchant.values()) {
			final ItemStack gear = forge.buildGear(new MobDrops.GearRoll(
				GearItem.IRON_SWORD, Map.of(enchant, 1)));

			assertEquals(1, gear.getEnchantments().size(), enchant::name);
		}
	}
}
