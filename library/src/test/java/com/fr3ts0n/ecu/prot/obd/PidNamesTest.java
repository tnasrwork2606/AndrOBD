/*
 * Yaris Monitor - the names and units of the rows, his point 8
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fr3ts0n.ecu.EcuDataItem;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

/**
 * His point 8: every row of "All values" has a name, the PIDs with two values have
 * two different names, and PID 01 says "Lamp: on/off" and "Stored codes: n" instead
 * of three rows called "Lamp and codes". Display only.
 */
public class PidNamesTest
{
	/** the PIDs he named as having no name */
	private static final int[] UNNAMED = {0x03, 0x1C, 0x1F, 0x21, 0x2E, 0x2F, 0x30, 0x31,
		0x33, 0x3C, 0x43, 0x46};

	/** the PIDs which carry two values and need two names */
	private static final int[] TWO_VALUES = {0x34, 0x38, 0x19};

	/**
	 * the PIDs he named which carry a measured value, so they need a unit; 03, 1C,
	 * 2E and 30 are states and have no unit by nature
	 */
	private static final int[] WITH_UNIT = {0x1F, 0x21, 0x2F, 0x31, 0x33, 0x3C, 0x43, 0x46};

	private Vector<EcuDataItem> items(int pid)
	{
		return ObdProt.dataItems.getPidDataItems(0x01, pid);
	}

	@Test
	void everyRowHeNamedHasAName()
	{
		for (int pid : UNNAMED)
		{
			Vector<EcuDataItem> found = items(pid);
			assertFalse(found == null || found.isEmpty(),
				String.format("PID %02X has no row at all", pid));
			for (EcuDataItem item : found)
			{
				String name = item.label;
				assertTrue(name != null && name.trim().length() > 0,
					String.format("PID %02X has no name", pid));
			}
		}
	}

	@Test
	void theTwoValuePidsHaveTwoDifferentNames()
	{
		for (int pid : TWO_VALUES)
		{
			Vector<EcuDataItem> found = items(pid);
			assertTrue(found != null && found.size() >= 2,
				String.format("PID %02X has two rows", pid));
			String first = found.get(0).label;
			String second = found.get(1).label;
			assertFalse(first == null || first.equals(second),
				String.format("PID %02X: both rows are called '%s'", pid, first));
		}
	}

	@Test
	void pid01SaysLampAndStoredCodes()
	{
		Vector<EcuDataItem> found = items(0x01);
		assertTrue(found != null && !found.isEmpty(), "PID 01 has its rows");
		List<String> names = new ArrayList<String>();
		for (EcuDataItem item : found)
		{
			names.add(item.label);
		}
		assertTrue(names.contains("Lamp: on/off"), "a row for the lamp: " + names);
		assertTrue(names.contains("Stored codes: n"), "a row for the stored codes: " + names);
	}

	/**
	 * His point 8, the fork the parent asked to settle: the page shows the name from
	 * the data item's own table, not from a saved customisation, because the process
	 * variable which the page binds is filled with that label when the item is built.
	 */
	@Test
	void thePageGetsTheNameFromTheTable()
	{
		for (int pid : UNNAMED)
		{
			for (EcuDataItem item : items(pid))
			{
				Object shown = item.pv.get(com.fr3ts0n.ecu.EcuDataPv.FID_DESCRIPT);
				assertTrue(shown != null && shown.toString().trim().length() > 0,
					String.format("PID %02X: the page has no name to show", pid));
			}
		}
	}

	/**
	 * His point 8 also asks for the units. They do not come from the PID table but
	 * from the conversion the row uses, so a row without a unit is a missing
	 * conversion, not a missing label.
	 */
	@Test
	void everyRowHeNamedHasAUnit()
	{
		for (int pid : WITH_UNIT)
		{
			for (EcuDataItem item : items(pid))
			{
				Object unit = item.pv.get(com.fr3ts0n.ecu.EcuDataPv.FID_UNITS);
				assertTrue(unit != null && unit.toString().trim().length() > 0,
					String.format("PID %02X (%s) has no unit", pid, item.label));
			}
		}
	}

	@Test
	void noRowIsCalledLampAndCodes()
	{
		Vector<EcuDataItem> found = items(0x01);
		for (EcuDataItem item : found)
		{
			assertEquals(false, "Lamp and codes".equals(item.label),
				"PID 01 still shows the old name");
		}
	}
}
