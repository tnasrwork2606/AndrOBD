/*
 * Yaris Monitor - the next trip does not inherit the car of the trip before
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * His point 3 after b14: after a trip in the BMW the next trip started in the Honda under the
 * BMW again, because the recorder keeps the same object across connections and its car was set
 * once and never set back. The state is cleared by the connection now, and an answer for the
 * running trip sets it.
 */
public class TripCarStateTest
{
	private static final long YARIS = 1L;
	private static final long BMW = 2L;

	@Test
	public void theNextConnectionStartsUnderNoCar()
	{
		TripCarState state = new TripCarState();
		state.recognised(BMW);
		assertEquals("the BMW trip is the BMW's", BMW, state.current());

		// the adapter is unplugged and plugged in again, and this car is not recognised
		state.onConnection();
		assertEquals("the next trip belongs to no car until it is known", 0L,
			state.current());

		// he answers the question from the Trips page
		state.recognised(YARIS);
		assertEquals("and then to the car he chose", YARIS, state.current());
	}

	@Test
	public void aCarWhichIsNotRecognisedIsNoCar()
	{
		TripCarState state = new TripCarState();
		state.recognised(BMW);
		state.recognised(0L);
		assertEquals("an answer which names no car is no car, not the car before", 0L,
			state.current());
	}

	@Test
	public void theRecorderAsksThisStateForTheTripItStarts() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripRecorder.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the recorder is there: " + file.getAbsolutePath(), file.exists());
		String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue("the trip starts under the car this state names",
			source.contains("adapterName, tripCar.current()"));
		assertTrue("and a new connection clears it", source.contains("void clearTripCar()"));
	}

	@Test
	public void theServiceClearsItOnANewConnection() throws IOException
	{
		File file = new File("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		if (!file.exists())
		{
			file = new File("androbd/" + file.getPath());
		}
		assertTrue("the service is there: " + file.getAbsolutePath(), file.exists());
		String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue("a new connection clears the car of the trips which start",
			source.contains("recorder.clearTripCar()"));
		assertTrue("the car change clears it too", source.contains("current.clearTripCar()"));
		assertTrue("and his answer sets it for the running trip",
			source.contains("current.setTripCarId(tripCarId(carId))"));
	}
}
