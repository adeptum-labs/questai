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

import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.mockbukkit.mockbukkit.ServerMock;

/**
 * A mock server that can write every drawing of the works. MockBukkit
 * knows no hanging lantern, so a lantern's state is written without
 * whether it hangs.
 */
class LanternServerMock extends ServerMock {

	@Override
	public BlockData createBlockData(final String data) {
		return super.createBlockData(withoutHanging(data));
	}

	@Override
	public BlockData createBlockData(final Material material,
		final String data) {

		return super.createBlockData(material, withoutHanging(data));
	}

	private static String withoutHanging(final String data) {
		return data == null ? null : data.replaceAll("hanging=(true|false),?", "")
			.replace(",]", "]").replace("[]", "");
	}
}
