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
	public void aCheckpointOnAPhoneIsAccepted()
	{
		// what he saw on real SQLite: the file is no longer in write ahead logging,
		// so its log is already in the file and there is nothing left to fold in
		assertTrue("0, -1, -1: no log, nothing waiting",
			MigrationGuard.checkpointFolded(new int[]{0, -1, -1}));
		assertTrue("0, 0, 0: the log was folded into the file",
			MigrationGuard.checkpointFolded(new int[]{0, 0, 0}));
	}

	@Test
	public void aBusyFileOrALogWithRowsIsRefused()
	{
		assertFalse("the file was busy", MigrationGuard.checkpointFolded(new int[]{1, 5, 0}));
		assertFalse("rows are still in the log",
			MigrationGuard.checkpointFolded(new int[]{0, 5, 0}));
		assertFalse("the pragma said nothing", MigrationGuard.checkpointFolded(null));
		assertFalse("the answer was cut short", MigrationGuard.checkpointFolded(new int[]{0}));
	}

	@Test
	public void aTableMissingFromTheCopyIsRefused()
	{
		Map<String, Integer> partial = counts(30, 30000);
		partial.remove("reading");
		assertFalse(MigrationGuard.sameCounts(counts(30, 30000), partial));
	}
}
