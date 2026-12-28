package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * The page answers through its own store when the service is not running.
 * <p>
 * His review: answerCarQuestion worked only with TripService.instance, and
 * applyCarAnswer returned without a recorder, so an answer at home did nothing.
 */
public class CarAnswerWiringTest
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
	public void theAnswerCarriesTheStoreOfThePage()
	{
		String dialog = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/CarQuestionDialog.java");
		assertTrue("the page gives its store to the answer",
			dialog.contains("TripService.answerCarQuestion(cars.get(position).id, asked.tripId, store)"));
		String service = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		assertTrue("the answer works without the service",
			service.contains("public static boolean answerCarQuestion(long carId, long tripId, CarAnswerStore store)"));
		assertTrue("through the one function on the store",
			service.contains("CarAnswer.apply(store, tripId, carId)"));
		assertTrue("and the service uses the same one",
			service.contains("result = CarAnswer.apply(store, target, carId);"));
	}
}
