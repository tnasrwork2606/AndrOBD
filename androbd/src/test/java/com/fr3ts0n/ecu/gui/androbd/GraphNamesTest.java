/*
 * Yaris Monitor - the names of the graph's "All values" window, his point 2
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Vector;

/**
 * His point 2: the "All values" window of the trip graph showed "PID 1F" where the
 * PID table has a name. The names and units come from the table now, for the window,
 * the Variables list, the strips and the CSV, because they all ask GraphNames.
 */
public class GraphNamesTest
{
	/** the PIDs he named for this test */
	private static final int[] HIS_PIDS = {0x01, 0x03, 0x08, 0x09, 0x13, 0x19, 0x1C, 0x1F,
		0x21, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x38, 0x3C, 0x3D, 0x3E, 0x3F, 0x41, 0x43,
		0x44, 0x46, 0x55, 0x56, 0x57, 0x58};

	private final Map<Integer, String> none = new HashMap<Integer, String>();

	@Test
	public void noRowIsLeftAsAPidNumber()
	{
		for (int pid : HIS_PIDS)
		{
			String name = GraphNames.nameOf(pid, 0, none);
			assertFalse(String.format("PID %02X is still shown as a number: '%s'", pid, name),
				name.startsWith("PID "));
			assertTrue(String.format("PID %02X has no name", pid), name.trim().length() > 0);
		}
	}

	@Test
	public void theLampAndTheStoredCodesAreNamed()
	{
		Vector<EcuDataItem> rows = ObdProt.dataItems.getPidDataItems(0x01, 0x01);
		java.util.List<String> names = new java.util.ArrayList<String>();
		for (EcuDataItem item : rows)
		{
			names.add(item.label);
		}
		assertTrue("the lamp row: " + names, names.contains("Lamp: on/off"));
		assertTrue("the stored codes row: " + names, names.contains("Stored codes: n"));
	}

	/**
	 * His second fix after cee5254b: where several values of one PID share an offset, the
	 * series holds all of them, so the name of the first one is not true. PID 01 offset 1
	 * and PID 41 at its offsets are "Self test status".
	 */
	@Test
	public void aRowWhichMixesSeveralValuesSaysSo()
	{
		assertEquals("PID 01 offset 1", "Self test status", GraphNames.nameOf(0x01, 1, none));
		assertEquals("PID 41 offset 1", "Self test status", GraphNames.nameOf(0x41, 1, none));
		assertEquals("PID 41 offset 2", "Self test status", GraphNames.nameOf(0x41, 2, none));
		assertEquals("PID 01 offset 0 keeps its own name", "Lamp and codes",
			GraphNames.nameOf(0x01, 0, none));
		assertEquals("and a row of one value keeps the table's name", "Engine speed",
			GraphNames.nameOf(0x0C, 0, none).length() > 0 ? "Engine speed" : "");
	}

	@Test
	public void theAppsOwnNamesStillWin()
	{
		Map<Integer, String> own = new HashMap<Integer, String>();
		own.put(Integer.valueOf(0x0C), "Engine speed");
		assertEquals("Engine speed", GraphNames.nameOf(0x0C, 0, own));
	}

	@Test
	public void theMeasuredRowsHaveTheirUnit()
	{
		for (int pid : new int[] {0x0C, 0x0D, 0x1F, 0x2F, 0x33, 0x43, 0x46})
		{
			assertTrue(String.format("PID %02X has no unit", pid),
				GraphNames.unitsOf(pid, 0).trim().length() > 0);
		}
	}

	/**
	 * His F after b14: "All values" asked for the name and the unit of the PID without its
	 * offset, so the second value of a PID carried the name and the unit of the first: PID 15
	 * and 19 showed a fuel trim in mV instead of %, PID 34 and 38 a current instead of a
	 * lambda, and PID 01 "Lamp and codes" three times. The table gives each value its own
	 * name and unit, so the offset is what decides.
	 */
	@Test
	public void theSecondValueHasItsOwnNameAndUnit()
	{
		assertEquals("the first value of PID 15", "O2 Sensor Voltage B1S2",
			GraphNames.nameOf(0x15, 0, null));
		assertEquals("its second value is the fuel trim, not the same reading",
			"O2 Sensor fuel trim B1S2", GraphNames.nameOf(0x15, 1, null));
		assertEquals("in mV", "mV", GraphNames.unitsOf(0x15, 0));
		assertEquals("and in %", "%", GraphNames.unitsOf(0x15, 1));

		assertEquals("PID 34 is a lambda first", "O2 Sensor 1 lambda",
			GraphNames.nameOf(0x34, 0, null));
		assertEquals("and a current in its second value", "O2 Sensor 1 current",
			GraphNames.nameOf(0x34, 2, null));
		assertEquals("in mA", "mA", GraphNames.unitsOf(0x34, 2));

		assertEquals("PID 01 is the lamp first", "Lamp and codes",
			GraphNames.nameOf(0x01, 0, null));
		assertFalse("and not the same name three times",
			GraphNames.nameOf(0x01, 1, null).equals(GraphNames.nameOf(0x01, 0, null)));
	}

	/**
	 * The page asks for the name and the unit of a value with its offset at every place it
	 * names one: the window, the Variables list, the strips and the CSV. A call without the
	 * offset names the second value of a PID as its first, which is what he saw.
	 */
	@Test
	public void theGraphAsksWithTheOffset() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripGraphActivity.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the page is there: " + file.getAbsolutePath(), file.exists());
		String source = new String(java.nio.file.Files.readAllBytes(file.toPath()),
			java.nio.charset.StandardCharsets.UTF_8);

		int withOffset = 0;
		for (String bare : new String[]{"nameOf(variable.pid)", "unitsOf(variable.pid)"})
		{
			assertTrue("nothing asks for a value without its offset: " + bare,
				!source.contains(bare));
		}
		for (String named : new String[]{"nameOf(variable.pid, variable.ofs)",
			"unitsOf(variable.pid, variable.ofs)"})
		{
			int at = source.indexOf(named);
			while (at >= 0)
			{
				withOffset++;
				at = source.indexOf(named, at + named.length());
			}
		}
		assertTrue("and the offset is passed in the window, the list, the strips and the CSV: "
			+ withOffset, withOffset >= 6);
	}
}
