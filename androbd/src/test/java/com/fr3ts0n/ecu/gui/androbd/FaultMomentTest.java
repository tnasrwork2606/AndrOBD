package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * The moments a fault becomes visible: the lamp turning on, the number of codes
 * going up, and the lamp which was already on when the trip began.
 */
public class FaultMomentTest
{
	private static final long START = 1_700_000_000_000L;

	private FaultMomentDetector detector;

	@Before
	public void setUp()
	{
		detector = new FaultMomentDetector();
	}

	@Test
	public void theLampTurningOnIsOneMark()
	{
		assertNull("no lamp at the start", detector.onReading(START, false, 0));
		TripMark mark = detector.onReading(START + 5000L, true, 0);
		assertNotNull("the lamp turned on", mark);
		assertEquals(TripMark.KIND_FAULT, mark.kind);
		assertEquals(START + 5000L, mark.tsMs);
		assertTrue(mark.isLamp());
		assertFalse("the lamp was off before", mark.wasLampOn);
		assertNull("the same lamp state is not a new mark",
			detector.onReading(START + 10000L, true, 0));
	}

	@Test
	public void oneMoreCodeIsAMarkEvenWithTheLampAlreadyOn()
	{
		detector.onReading(START, false, 0);
		assertNotNull(detector.onReading(START + 5000L, true, 1));
		TripMark mark = detector.onReading(START + 10000L, true, 2);
		assertNotNull("the number of codes went up", mark);
		assertEquals(2, mark.numCodes);
		assertEquals(1, mark.wasNumCodes);
		assertNull("an unchanged count is not a new mark",
			detector.onReading(START + 15000L, true, 2));
	}

	@Test
	public void aLampWhichWasOnAtTheStartIsNotANewFault()
	{
		TripMark mark = detector.onReading(START, true, 3);
		assertNotNull("the lamp was on from the start", mark);
		assertEquals(TripMark.KIND_LAMP_AT_START, mark.kind);
		assertEquals(3, mark.numCodes);
		assertNull("it is said once, not on every reading",
			detector.onReading(START + 5000L, true, 3));
	}

	@Test
	public void aLampWhichComesOnAfterTheStartMarkIsANewFault()
	{
		assertNotNull(detector.onReading(START, true, 3));
		// the codes were cleared and the lamp went out, then it came back
		assertNull(detector.onReading(START + 5000L, false, 0));
		TripMark mark = detector.onReading(START + 10000L, true, 1);
		assertNotNull(mark);
		assertEquals(TripMark.KIND_FAULT, mark.kind);
		assertEquals(1, mark.numCodes);
	}

	@Test
	public void theLampAndTheCountAreReadOutOfTheAnswerBytes()
	{
		// 0x83: lamp on, three codes
		int[] data = {0x83, 0x00, 0x00, 0x00};
		assertTrue(FaultMomentDetector.lampOf(data));
		assertEquals(3, FaultMomentDetector.codesOf(data));

		int[] quiet = {0x00, 0x00, 0x00, 0x00};
		assertFalse(FaultMomentDetector.lampOf(quiet));
		assertEquals(0, FaultMomentDetector.codesOf(quiet));
	}

	@Test
	public void aMarkSurvivesTheRoundTripThroughTheEventDetail()
	{
		TripMark mark = new TripMark(START, TripMark.KIND_FAULT, true, 2, false, 1, "بعد المطب");
		String detail = mark.toDetail();
		TripMark read = TripMark.fromDetail(START, mark.kind, detail);
		assertEquals(mark.tsMs, read.tsMs);
		assertEquals(mark.kind, read.kind);
		assertEquals(mark.lampOn, read.lampOn);
		assertEquals(mark.numCodes, read.numCodes);
		assertEquals(mark.wasLampOn, read.wasLampOn);
		assertEquals(mark.wasNumCodes, read.wasNumCodes);
		assertEquals(mark.note, read.note);
	}

	@Test
	public void aManualMarkCarriesNoLampState()
	{
		TripMark mark = TripMark.manual(START).withNote("صوت غريب");
		assertEquals(TripMark.KIND_MANUAL, mark.kind);
		assertFalse(mark.isLamp());
		TripMark read = TripMark.fromDetail(START, mark.kind, mark.toDetail());
		assertEquals("صوت غريب", read.note);
	}
}
