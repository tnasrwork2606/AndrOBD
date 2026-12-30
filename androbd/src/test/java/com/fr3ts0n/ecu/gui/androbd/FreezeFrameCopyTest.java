/*
 * Yaris Monitor - the copy of the frame does not follow the live answers
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.prot.obd.FreezeFrameCopy;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * His review of 0d802bba, point 1: the copy is what the page shows while the live data
 * runs, so it has to stand on its own. This is the small proof the matrix rests on: the
 * copy is taken, the live answer then rewrites the very same rows, and the copy still
 * says what the frame said.
 */
public class FreezeFrameCopyTest
{
	@Before
	public void setUp()
	{
		ObdProt.PidPvs.clear();
	}

	@After
	public void tearDown()
	{
		ObdProt.PidPvs.clear();
	}

	private EcuDataPv row(int pid, String name, double value, String units)
	{
		EcuDataPv pv = new EcuDataPv();
		pv.put(Integer.valueOf(EcuDataPv.FID_PID), Integer.valueOf(pid));
		pv.put(Integer.valueOf(EcuDataPv.FID_OFS), Integer.valueOf(0));
		pv.put(Integer.valueOf(EcuDataPv.FID_DESCRIPT), name);
		pv.put(Integer.valueOf(EcuDataPv.FID_VALUE), Double.valueOf(value));
		pv.put(Integer.valueOf(EcuDataPv.FID_UNITS), units);
		return pv;
	}

	private EcuDataPv only(FreezeFrameCopy copy)
	{
		return (EcuDataPv) copy.values().values().iterator().next();
	}

	@Test
	public void theCopyKeepsItsValuesWhenTheLiveAnswerRewritesTheRow()
	{
		EcuDataPv live = row(0x0C, "Engine RPM", 1726.0, "1/min");
		ObdProt.PidPvs.put(Integer.valueOf(0), live);

		FreezeFrameCopy copy = FreezeFrameCopy.take(ObdProt.PidPvs, true);
		EcuDataPv kept = only(copy);
		assertNotSame("the copy is a row of its own", live, kept);

		// the live data answers the same PID and the row is written again
		live.put(Integer.valueOf(EcuDataPv.FID_VALUE), Double.valueOf(5120.0));
		live.put(Integer.valueOf(EcuDataPv.FID_UNITS), "1/min live");

		assertEquals("the copy keeps the frame's value", "1726.0",
			String.valueOf(kept.get(Integer.valueOf(EcuDataPv.FID_VALUE))));
		assertEquals("and the frame's unit", "1/min",
			String.valueOf(kept.get(Integer.valueOf(EcuDataPv.FID_UNITS))));
		assertEquals("and the frame's name", "Engine RPM",
			String.valueOf(kept.get(Integer.valueOf(EcuDataPv.FID_DESCRIPT))));
	}

	@Test
	public void aRowWhichIsRewrittenInPlaceIsNotFollowedByTheCopy()
	{
		EcuDataPv live = row(0x0D, "Vehicle Speed", 1000.0, "km/h");
		ObdProt.PidPvs.put(Integer.valueOf(0), live);

		FreezeFrameCopy copy = FreezeFrameCopy.take(ObdProt.PidPvs, true);

		// the protocol rewrites the row it already has instead of replacing it
		EcuDataPv again = row(0x0D, "Vehicle Speed", 160.0, "km/h");
		ObdProt.PidPvs.put(Integer.valueOf(0), again);

		assertEquals("the copy keeps the value it took", "1000.0",
			String.valueOf(only(copy).get(Integer.valueOf(EcuDataPv.FID_VALUE))));
	}
}
