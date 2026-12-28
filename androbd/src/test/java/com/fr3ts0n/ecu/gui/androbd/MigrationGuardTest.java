package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The copy taken before a schema change has to hold the same rows as the file.
 */
public class MigrationGuardTest
{
	private static Map<String, Integer> counts(int trips, int readings)
	{
		Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
		counts.put("trip", Integer.valueOf(trips));
		counts.put("reading", Integer.valueOf(readings));
		return counts;
	}

	@Test
	public void aCopyWithEveryRowIsAccepted()
	{
		assertTrue(MigrationGuard.sameCounts(counts(30, 30000), counts(30, 30000)));
	}

	@Test
	public void aCopyWhichMissedTheNewestRowsIsRefused()
	{
		// this is what the copy looked like when the checkpoint ran inside the
		// helper's own transaction: the file had the old rows, not the new ones
		assertFalse(MigrationGuard.sameCounts(counts(30, 30000), counts(0, 0)));
	}

	@Test
	public void anUnknownCopyIsRefused()
	{
		assertFalse(MigrationGuard.sameCounts(null, counts(1, 1)));
		assertFalse(MigrationGuard.sameCounts(counts(1, 1), null));
		assertFalse(MigrationGuard.sameCounts(null, null));
	}

	@Test
	public void aTableMissingFromTheCopyIsRefused()
	{
		Map<String, Integer> partial = counts(30, 30000);
		partial.remove("reading");
		assertFalse(MigrationGuard.sameCounts(counts(30, 30000), partial));
	}
}
