package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The fingerprint which tells the cars apart on one adapter.
 */
public class CarFingerprintTest
{
	/** the Yaris on K-line: no headers, one computer */
	private static final String YARIS_00 = "41 00 BE 1F A8 13";
	private static final String YARIS_20 = "41 20 80 00 00 00";
	private static final String YARIS_40 = "41 40 00 00 00 00";

	/** the BMW on 11 bit CAN, headers on: the engine is 7E8 */
	private static final String BMW_00 = "7E8 06 41 00 BE 3F A8 13\r7E9 06 41 00 80 00 00 00";
	private static final String BMW_20 = "7E8 06 41 20 90 00 00 01\r7E9 06 41 20 00 00 00 00";
	private static final String BMW_40 = "7E8 06 41 40 FE D0 00 00";

	/** the Honda on 11 bit CAN, the transmission computer answering first */
	private static final String HONDA_00 = "7E9 06 41 00 80 00 00 00\r7E8 06 41 00 98 3B A0 13";
	private static final String HONDA_20 = "7E8 06 41 20 80 13 A0 05";
	private static final String HONDA_40 = "7E8 06 41 40 FC D0 00 00";

	@Test
	public void oneComputerIsReadWithoutHeaders()
	{
		String fingerprint = CarFingerprint.of("3", YARIS_00, YARIS_20, YARIS_40);
		assertNotNull(fingerprint);
		assertTrue(fingerprint, fingerprint.contains("00=4100BE1FA813"));
	}

	@Test
	public void onlyTheEngineComputerIsUsedOnCan()
	{
		String first = CarFingerprint.of("6", BMW_00, BMW_20, BMW_40);
		// the same car, with the other computer's answer arriving first
		String second = CarFingerprint.of("6",
			"7E9 06 41 00 80 00 00 00\r7E8 06 41 00 BE 3F A8 13", BMW_20, BMW_40);
		assertEquals(first, second);
		assertTrue(first, first.contains("00=4100BE3FA813"));
	}

	@Test
	public void twoCarsOnOneAdapterDiffer()
	{
		String bmw = CarFingerprint.of("6", BMW_00, BMW_20, BMW_40);
		String honda = CarFingerprint.of("6", HONDA_00, HONDA_20, HONDA_40);
		assertNotNull(bmw);
		assertNotNull(honda);
		assertTrue("the BMW and the Honda must not share a fingerprint", !bmw.equals(honda));
		// and the Honda is the same car whichever computer answers first
		assertEquals(honda, CarFingerprint.of("6",
			"7E8 06 41 00 98 3B A0 13\r7E9 06 41 00 80 00 00 00", HONDA_20, HONDA_40));
	}

	@Test
	public void anIncompleteFirstAnswerStillGivesTheSameFingerprint()
	{
		// the first query came back with only one of the two lines
		String full = CarFingerprint.of("6", BMW_00, BMW_20, BMW_40);
		String partial = CarFingerprint.of("6", "7E8 06 41 00 BE 3F A8 13", BMW_20, BMW_40);
		assertEquals(full, partial);
	}

	@Test
	public void aCarThatNeverAnsweredHasNoFingerprint()
	{
		assertNull(CarFingerprint.of("6", "NO DATA", "?", "UNABLE TO CONNECT"));
		assertNull(CarFingerprint.of("6"));
	}

	@Test
	public void matchingFindsOneCarOrNone()
	{
		List<Integer> ids = Arrays.asList(1, 2, 3);
		String bmw = CarFingerprint.of("6", BMW_00, BMW_20, BMW_40);
		String honda = CarFingerprint.of("6", HONDA_00, HONDA_20, HONDA_40);
		List<String> known = Arrays.asList(null, bmw, honda);
		assertEquals(Collections.singletonList(2),
			CarFingerprint.matches(bmw, ids, known));
		assertEquals(Collections.singletonList(3),
			CarFingerprint.matches(honda, ids, known));
		assertTrue(CarFingerprint.matches("9|00=-|20=-|40=-", ids, known).isEmpty());
		// two cars remembered with the same fingerprint: he is asked, not guessed
		assertEquals(2, CarFingerprint.matches(bmw, ids, Arrays.asList(null, bmw, bmw)).size());
	}

	@Test
	public void theProtocolIsPartOfTheFingerprint()
	{
		String can = CarFingerprint.of("6", BMW_00, BMW_20, BMW_40);
		String other = CarFingerprint.of("7", BMW_00, BMW_20, BMW_40);
		assertTrue("the same answers on another protocol are another car", !can.equals(other));
	}
}
