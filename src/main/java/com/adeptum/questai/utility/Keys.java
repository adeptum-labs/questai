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

import org.bukkit.NamespacedKey;

/**
 * The one place the plugin's persistent data keys are made, so every key
 * shares the namespace items and entities already carry in saved worlds.
 */
public final class Keys {

	private static final String NAMESPACE = "questai";

	private Keys() {
	}

	public static NamespacedKey of(final String name) {
		return new NamespacedKey(NAMESPACE, name);
	}
}
