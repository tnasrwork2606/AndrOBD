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

	/**
	 * His A after b14: his Honda's engine is 18DAF111 and the second computer 18DAF11D. The
	 * old rule knew 7E8 and 18DAF110 only, so that car had no engine address, no
	 * fingerprint and no question, and its trip was saved under the BMW.
	 */
	@Test
	public void theEngineAddressIsOneRuleEverywhere()
	{
		java.util.List<String> honda = java.util.Arrays.asList("18DAF11D", "18DAF111");
		assertEquals("the Honda's engine is the lowest of the two", "18DAF111",
			EcuAddress.engine(honda));
		assertEquals("and TripService asks the same rule", "18DAF111",
			TripService.engineAddress(honda));

		java.util.List<String> bmw = java.util.Arrays.asList("18DAF11D", "18DAF110");
		assertEquals("the BMW's engine is the known 29 bit address", "18DAF110",
			EcuAddress.engine(bmw));

		java.util.List<String> yaris = java.util.Arrays.asList("7E8", "7E9");
		assertEquals("the Yaris keeps 7E8", "7E8", EcuAddress.engine(yaris));

		assertEquals("a car with one computer gives that one", "18DAF11D",
			EcuAddress.engine(java.util.Arrays.asList("18DAF11D")));
		assertEquals("and no address at all gives none", "",
			EcuAddress.engine(java.util.Collections.<String>emptyList()));
		assertEquals("also through TripService", "",
			TripService.engineAddress(java.util.Collections.<String>emptyList()));
	}
}
