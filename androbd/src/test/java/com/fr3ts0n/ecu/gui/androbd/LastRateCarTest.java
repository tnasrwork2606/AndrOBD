/*
 * Yaris Monitor - the car the stall log's last rate names, his point G
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His G after b14: after a trip which was saved under the BMW the stall log said "39.2
 * answers a second, Yaris". The line takes the car of the trip the readings came from. A
 * trip which has just ended has no running trip any more, so its car is kept, and the car
 * which was only chosen last is never named.
 */
public class LastRateCarTest
{
	private static final long YARIS = 1L;
	private static final long BMW = 2L;

	@Test
	public void aBmwTripKeepsItsCarAfterItEnds()
	{
		TripCarMemo memo = new TripCarMemo();
		memo.running(7L, BMW);
		assertEquals("while it runs", BMW, memo.carOf(7L, BMW));
		assertEquals("and after it ended", BMW, memo.carOf(0L, 0L));
		assertFalse("never the Yaris which was chosen last", memo.carOf(0L, 0L) == YARIS);
	}

	@Test
	public void beforeAnyTripThereIsNoCar()
	{
		TripCarMemo memo = new TripCarMemo();
		assertEquals("no car is invented: " + TripStore.CAR_NOT_KNOWN, 0L, memo.carOf(0L, 0L));
	}

	@Test
	public void aNewTripNamesItsOwnCar()
	{
		TripCarMemo memo = new TripCarMemo();
		memo.running(7L, BMW);
		memo.running(8L, YARIS);
		assertEquals("the trip which runs now decides", YARIS, memo.carOf(8L, YARIS));
		assertEquals("and keeps it when it ends", YARIS, memo.carOf(0L, 0L));
	}

	@Test
	public void aTripWhichHasNoCarYetNamesNoCar()
	{
		TripCarMemo memo = new TripCarMemo();
		memo.running(7L, BMW);
		memo.running(9L, 0L);
		assertEquals("a trip under no car yet is not the car of the trip before",
			0L, memo.carOf(9L, 0L));
	}

	/**
	 * The rate asks the memo. Before this change it asked the store for the car of the
	 * running trip, which is no car at all once the trip has ended.
	 */
	@Test
	public void theRateAsksTheCarOfTheTripItCameFrom() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripRecorder.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the recorder is there: " + file.getAbsolutePath(), file.exists());
		String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue("the recorder keeps the car of the trip which just ended",
			source.contains("lastRateCar.running("));
		assertTrue("and asks it for the name it writes",
			source.contains("store.carName(lastRateCar.carOf("));
		assertFalse("it does not name the car of the running trip alone",
			source.contains("store.carName(store.carIdOfTrip("));
	}
}
