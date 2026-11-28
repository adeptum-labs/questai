package com.adeptum.questai.fortify;

import java.util.EnumMap;
import java.util.Map;

/** The drawing of every works tier that has one, read from the jar once. */
public final class WorkSchematics {

	private static final Map<VillageWork, WorkSchematic> BY_WORK = load();

	private WorkSchematics() {
	}

	/** The tier's drawing, or null for one raised without a drawing. */
	public static WorkSchematic of(final VillageWork work) {
		return work == null ? null : BY_WORK.get(work);
	}

	private static Map<VillageWork, WorkSchematic> load() {
		final Map<VillageWork, WorkSchematic> map =
			new EnumMap<>(VillageWork.class);
		for (final VillageWork work : VillageWork.values()) {
			if (work.getSchematicResource() != null) {
				map.put(work, WorkSchematic.load(work.getSchematicResource()));
			}
		}
		return map;
	}
}
