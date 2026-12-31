package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * The question is kept in the database, and the answer moves its own trip.
 * <p>
 * His review: stopConnection calls resetCarFingerprint, which cleared the
 * question; drive, switch off, open the app at home and nothing asks, so the trip
 * stays on the wrong car. The question is in meta now and outlives the
 * disconnect, and the answer moves the trip it was asked for.
 */
public class CarQuestionSavedTest
{
	private static final String PACKAGE = "androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/";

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

	private static int at(String text, String what)
	{
		int index = text.indexOf(what);
		assertTrue("not found: " + what, index >= 0);
		return index;
	}

	@Test
	public void theQuestionIsKeptInTheDatabase()
	{
		String store = source(PACKAGE + "TripStore.java");
		assertTrue("there is a key for it", store.contains("META_CAR_QUESTION"));
		assertTrue("and it is written", store.contains("saveCarQuestions("));
		assertTrue("and read", store.contains("openCarQuestions("));
	}

	@Test
	public void theDisconnectDoesNotForgetIt()
	{
		String service = source(PACKAGE + "TripService.java");
		int start = at(service, "private void resetCarFingerprint()");
		String body = service.substring(start, at(service.substring(start), "\n\t}\n") + start);
		assertEquals("a new connection must not clear the question", -1,
			body.indexOf("carQuestionPending = false"));
		assertTrue("the question is written when it is asked",
			service.contains("rememberQuestion(store, tripId, fingerprint)"));
	}

	@Test
	public void theAnswerMovesTheTripItWasAskedFor()
	{
		String service = source(PACKAGE + "TripService.java");
		assertTrue("the answer carries the trip",
			service.contains("public static boolean answerCarQuestion(long carId, long tripId, CarAnswerStore store)"));
		assertTrue("and moves that trip",
			service.contains("long target = tripId > 0L ? tripId : store.getTripId();"));
		assertTrue("and clears it from the open questions",
			service.contains("CarAnswer.apply(store, target, carId)"));
		String dialog = source(PACKAGE + "CarQuestionDialog.java");
		assertTrue("the dialog asks for the trip it read",
			dialog.contains("TripService.answerCarQuestion(cars.get(position).id, asked.tripId, store)"));
		assertTrue("and shows which trip it is",
			dialog.contains("R.string.yaris_car_which_trip"));
	}

	@Test
	public void aSavedQuestionIsAskedAfterARestart()
	{
		String dialog = source(PACKAGE + "CarQuestionDialog.java");
		assertTrue("the dialog reads the question from the store",
			dialog.contains("store.openCarQuestions()"));
		int read = at(dialog, "store.openCarQuestions()");
		int build = at(dialog, "new AlertDialog.Builder(activity)");
		assertTrue("before it builds anything", read < build);
	}

	/**
	 * His point 2 after b14: "The question is lost." A question asked for a car which could
	 * not be recognised has an empty fingerprint, and split() drops the empty last part, so
	 * the saved row had two parts and parse() threw it away: one question saved, none after
	 * loading.
	 */
	@Test
	public void aQuestionWithNoFingerprintSurvivesBeingSaved()
	{
		CarQuestion question = new CarQuestion();
		question.add(41L, 1_700_000_000_000L, "");
		String kept = question.format();
		assertEquals("the empty fingerprint is kept as an empty part: " + kept,
			1, CarQuestion.parse(kept).size());
		CarQuestion back = CarQuestion.parse(kept);
		assertEquals("the trip it belongs to", 41L, back.first().tripId);
		assertEquals("and its empty fingerprint", "", back.first().fingerprint);
	}

	/** and a question with a fingerprint still reads back as it did */
	@Test
	public void aQuestionWithAFingerprintSurvivesBeingSaved()
	{
		CarQuestion question = new CarQuestion();
		question.add(42L, 1_700_000_001_000L, "7E8064100BE3FA813");
		CarQuestion back = CarQuestion.parse(question.format());
		assertEquals("one question", 1, back.size());
		assertEquals("with its fingerprint", "7E8064100BE3FA813",
			back.first().fingerprint);
	}
}
