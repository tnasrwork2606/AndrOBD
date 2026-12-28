package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * One fixed form for the address of the computer which sent a line, and the rule
 * which keeps one code from becoming two rows when the address is learned later.
 */
public class EcuAddressTest
{
	@Test
	public void anElevenBitAddressHasOneForm()
	{
		assertEquals("7E8", EcuAddress.canonical("7e8"));
		assertEquals("7E8", EcuAddress.canonical(" 7E8 "));
		assertEquals("7E8", EcuAddress.canonical("7:E8"));
	}

	@Test
	public void aTwentyNineBitAddressHasOneForm()
	{
		assertEquals("18DAF110", EcuAddress.canonical("18 DA F1 10"));
		assertEquals("18DAF110", EcuAddress.canonical("18daf110"));
		assertEquals("18DAF110", EcuAddress.canonical("18-DA-F1-10"));
	}

	@Test
	public void noAddressIsTheEmptyStringNeverNull()
	{
		assertEquals("", EcuAddress.canonical(null));
		assertEquals("", EcuAddress.canonical(""));
		assertEquals("", EcuAddress.canonical("   "));
		assertEquals("", EcuAddress.canonical("NODATA"));
		assertEquals("", EcuAddress.canonical("?"));
		assertFalse(EcuAddress.known(""));
		assertTrue(EcuAddress.known("7E8"));
	}

	@Test
	public void aCodeWithoutAnAddressTakesTheAddressWhenItIsLearned()
	{
		// stored without an address, this reading knows it: the row keeps the address
		assertEquals("7E8", EcuAddress.merge("", "7e8"));
		// stored with an address, a reading without one does not clear it
		assertEquals("7E8", EcuAddress.merge("7E8", ""));
		// and a second computer is another row, not a replacement
		assertEquals("7E8", EcuAddress.merge("7E8", "7E9"));
	}
}
