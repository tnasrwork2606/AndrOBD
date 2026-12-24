package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A gauge whose answers have stopped shows nothing, and never a zero the car did
 * not send. Zero is a reading; "--" is the absence of one.
 */
public class GaugeDisplayTest
{
	@Test
	public void aStalledGaugeWritesNoValue()
	{
		assertEquals("--", GaugeDisplay.textFor(true, "87").toString());
		assertEquals("and a live one writes its reading", "87",
			GaugeDisplay.textFor(false, "87").toString());
	}

	@Test
	public void aStalledGaugeNeverShowsZero()
	{
		// the old dashboard drove every gauge to zero, which reads as "the car says 0"
		assertEquals("--", GaugeDisplay.textFor(true, "0").toString());
		assertTrue("the needle is not moved", Float.isNaN(GaugeDisplay.needleFor(true, 0f)));
		assertTrue("not even to its last reading", Float.isNaN(GaugeDisplay.needleFor(true, 87f)));
	}

	@Test
	public void aLiveGaugeShowsItsReadingAndTheNeedleFollows()
	{
		assertEquals(87f, GaugeDisplay.needleFor(false, 87f), 0.001f);
		assertFalse("a live reading is not NaN", Float.isNaN(GaugeDisplay.needleFor(false, 0f)));
		assertEquals("a real zero is shown as zero", "0",
			GaugeDisplay.textFor(false, "0").toString());
	}

	@Test
	public void aStalledGaugeIsDimmed()
	{
		assertTrue("greyed out", GaugeDisplay.alphaFor(true) < 1f);
		assertTrue("but still visible", GaugeDisplay.alphaFor(true) > 0f);
		assertEquals("and a live one is drawn fully", 1f, GaugeDisplay.alphaFor(false), 0f);
	}

	@Test
	public void aStalledGaugeHasNoNeedleAtAll()
	{
		// a dimmed needle still points at an old speed and can be read as a real one
		assertFalse("no needle while the answers have stopped",
			GaugeDisplay.needleVisible(true));
		assertTrue("and it comes back with a live answer",
			GaugeDisplay.needleVisible(false));
	}

	/**
	 * After the answers come back, each gauge waits for its own PID: one flag for
	 * the whole page showed every number and every needle at once, with the values
	 * from before the silence.
	 */
	@Test
	public void eachGaugeWaitsForItsOwnAnswer()
	{
		long freshSince = 1_000_000L;
		// the stall is over, and this gauge's PID has not answered since
		assertTrue("an old answer is not shown again",
			GaugeDisplay.stalledFor(false, freshSince - 30_000L, freshSince));
		assertTrue("and neither is one which never came",
			GaugeDisplay.stalledFor(false, -1L, freshSince));
		// its own answer arrived after the stall
		assertFalse("its own answer makes it live again",
			GaugeDisplay.stalledFor(false, freshSince + 250L, freshSince));
		// and while the stall is on, even a fresh answer shows nothing
		assertTrue("nothing is live during the stall",
			GaugeDisplay.stalledFor(true, freshSince + 250L, freshSince));
	}

	@Test
	public void aStalledGaugeIsDimmedWithoutValueAndWithoutNeedle()
	{
		// the three together: what a stalled gauge shows is nothing at all
		assertEquals("--", GaugeDisplay.textFor(true, "87").toString());
		assertFalse(GaugeDisplay.needleVisible(true));
		assertTrue(GaugeDisplay.alphaFor(true) < 1f);
	}
}
