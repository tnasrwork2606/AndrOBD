package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * A trip which he moves by hand has no open question any more.
 * <p>
 * His review: "Move to another car" left the question behind, so it was asked again
 * for a trip which already had its car.
 */
public class TripMoveQuestionTest
{
	private static String source(String path)
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("../" + path);
		}
		try
		{
			return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
	}

	@Test
	public void theHandMoveForgetsTheQuestion()
	{
		String trips = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripsActivity.java");
		int move = trips.indexOf("store.moveTripToCar(tripId, carId);");
		assertTrue("the trip is moved by hand", move >= 0);
		int forget = trips.indexOf("CarAnswer.forget(store, tripId);");
		assertTrue("and its question is forgotten right after", forget > move);
	}
}
