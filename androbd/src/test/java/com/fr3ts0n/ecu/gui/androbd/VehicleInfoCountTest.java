/*
 * Yaris Monitor - the item count is only where the table expects it
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 8 after b14: "CVN and counters are wrong on CAN. You keep the item count for every
 * service 09 answer. Only the rows of 0902 and 0904 in pids.csv expect it. 0906 and 0908 start
 * at offset 0. My BMW sends 49060111223344 and the page shows 17900083 (0x01112233) instead of
 * 0x11223344. In 0908 all counters move by one byte."
 * <p>
 * The rows which expect the count, from pids.csv: 0x09/0x02 offset 0 (vin_numitems, the count)
 * with the VIN at offset 1, and 0x09/0x04 offset 0 (calid_numitems) with the CAL-ID at offset 1
 * and the second CAL-ID at offset 17. Every other 09 PID - 0x06 (calibration_verification at
 * offset 0), 0x08 (the counters from offset 0), 0x0A, 0x0B - starts at offset 0.
 */
public class VehicleInfoCountTest
{
	@Test
	public void theCountStaysOnlyWhereTheTableExpectsIt()
	{
		assertTrue("0902 keeps its count row", ObdProt.countIsPartOfTheRow(0x02));
		assertTrue("0904 keeps its count row", ObdProt.countIsPartOfTheRow(0x04));
		for (int pid : new int[]{0x06, 0x08, 0x0A, 0x0B})
		{
			assertFalse("0" + Integer.toHexString(pid) + " starts at offset 0",
				ObdProt.countIsPartOfTheRow(pid));
		}
	}

	@Test
	public void theCvnOfHisBmwIsReadWithoutTheCount()
	{
		assertEquals("the CVN is 0x11223344, not 0x01112233", "11223344",
			ObdProt.payloadWithoutTheCount(0x06, "0111223344", true));
	}

	@Test
	public void theVinKeepsItsCount()
	{
		assertEquals("the count stays in front of the VIN, as the table expects",
			"01314A54444252",
			ObdProt.payloadWithoutTheCount(0x02, "01314A54444252", true));
	}

	@Test
	public void theKLineIsNotTouched()
	{
		assertEquals("a K-line answer has no count, so nothing is taken off",
			"0111223344", ObdProt.payloadWithoutTheCount(0x06, "0111223344", false));
	}

	@Test
	public void everyOtherCounterOf0908StartsAtZero()
	{
		assertEquals("the counters keep their own bytes",
			"001200340056",
			ObdProt.payloadWithoutTheCount(0x08, "01001200340056", true));
	}

	/** the rows themselves, so the list in the report can be checked against the table */
	@Test
	public void theTableSaysWhichRowsExpectTheCount() throws IOException
	{
		File file = new File("../library/src/main/java/com/fr3ts0n/ecu/prot/obd/res/pids.csv");
		if (!file.exists())
		{
			file = new File("library/src/main/java/com/fr3ts0n/ecu/prot/obd/res/pids.csv");
		}
		assertTrue("the table is there: " + file.getAbsolutePath(), file.exists());
		String csv = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue("0902 has a count row at offset 0", csv.contains("vin_numitems"));
		assertTrue("and the VIN at offset 1",
			csv.contains("0x09\t0x02\t1\t17\t"));
		assertTrue("0904 has a count row", csv.contains("calid_numitems"));
		assertTrue("0906 starts at offset 0 with the value itself",
			csv.contains("0x09\t0x06\t0\t4\t"));
		assertTrue("and 0908's first counter at offset 0",
			csv.contains("0x09\t0x08\t0\t2\t"));
	}
}
