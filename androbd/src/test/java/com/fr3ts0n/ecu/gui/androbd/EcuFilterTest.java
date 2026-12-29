/*
 * Yaris Monitor - no filter command unless there are two computers on a CAN bus
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * His K5 review, blocker 2: the Yaris and the BMW got ATH0 and ATCRA where b13
 * sent nothing. One computer, or a K-line bus, means no filter command at all.
 */
public class EcuFilterTest
{
	@Test
	public void oneComputerGetsNoCommandWhateverTheBus()
	{
		assertFalse("the Yaris", EcuFilter.maySend(1, false));
		assertFalse("the BMW", EcuFilter.maySend(1, true));
	}

	@Test
	public void aKlineWithTwoComputersGetsNoFilterEither()
	{
		assertFalse(EcuFilter.maySend(2, false));
	}

	@Test
	public void twoComputersOnCanMayBeFiltered()
	{
		assertTrue("the Honda", EcuFilter.maySend(2, true));
		assertTrue(EcuFilter.maySend(3, true));
	}

	@Test
	public void nothingDetectedMeansNothingSent()
	{
		assertFalse(EcuFilter.maySend(0, true));
		assertFalse(EcuFilter.maySend(0, false));
	}
}
