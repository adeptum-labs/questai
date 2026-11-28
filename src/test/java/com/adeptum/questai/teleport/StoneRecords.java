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

package com.adeptum.questai.teleport;

import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;

/** Who a village's stone went to, as the store has it written down. */
public final class StoneRecords {

	private StoneRecords() {
	}

	/** Saves the store, then reads the holder back from its file. */
	public static UUID holder(final TeleportStoneStore store,
		final Path dataFolder, final String rowId) {

		store.flush();
		final String raw = YamlConfiguration.loadConfiguration(
			dataFolder.resolve("teleport-stones.yml").toFile())
			.getString("stones." + rowId + ".holder");
		return raw == null ? null : UUID.fromString(raw);
	}
}
