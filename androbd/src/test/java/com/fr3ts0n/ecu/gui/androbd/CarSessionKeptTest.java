package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * A reset in the middle of a trip must not make the app ask again.
 * <p>
 * His review: resetCarFingerprint and takeFingerprint call carSession.reset(),
 * which also clears answeredTripId, so isAnswered is never true after an adapter
 * reset. Only "taken" is cleared there now, and the answer goes when the trip
 * ends or a new one starts. A clearly different car ends the trip instead.
 */
public class CarSessionKeptTest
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
	public void aNewConnectionClearsOnlyTheFingerprint()
	{
		String service = source(PACKAGE + "TripService.java");
		int start = at(service, "private void resetCarFingerprint()");
		String body = service.substring(start, at(service.substring(start), "\n\t}\n") + start);
		assertTrue("the connection forgets its fingerprint", body.contains("carSession.clearTaken()"));
		assertEquals("but not the answer of the running trip", -1,
			body.indexOf("carSession.reset()"));
	}

	@Test
	public void theFingerprintTakeClearsOnlyTheFingerprint()
	{
		String service = source(PACKAGE + "TripService.java");
		int start = at(service, "private void takeFingerprint()");
		String body = service.substring(start, at(service.substring(start), "\n\t}\n") + start);
		// the only reset left is the one for a clearly different car, where the trip
		// ends and the next one starts from nothing
		int different = at(body, "endTripNow(");
		int reset = at(body, "carSession.reset();");
		assertTrue("no reset in the middle of the trip, only after a different car",
			different < reset);
		assertEquals("and only that one", body.lastIndexOf("carSession.reset();"), reset);
		/* his point 4 after b14: the ways out of the recognition go through
		   noFingerprintYet(), which keeps the answer while the wait is not over and asks
		   him after it, so the clear is there and not in this method */
		assertTrue("the answer is kept while the car is tried again",
			body.contains("noFingerprintYet()"));
		String service2 = source(PACKAGE + "TripService.java");
		int helper = at(service2, "private void noFingerprintYet()");
		assertTrue("and cleared by the helper while the wait is not over",
			service2.substring(helper).contains("carSession.clearTaken()"));
	}

	@Test
	public void aNewTripClearsTheAnswer()
	{
		String service = source(PACKAGE + "TripService.java");
		int start = at(service, "private void onTick()");
		String body = service.substring(start, at(service.substring(start), "\n\t}\n") + start);
		int trip = at(body, "long tripNow = recorder.getStore().getTripId();");
		int reset = at(body, "carSession.reset();");
		assertTrue("the new trip clears the answer of the trip before it", trip < reset);
	}

	@Test
	public void aDifferentCarEndsTheTrip()
	{
		String service = source(PACKAGE + "TripService.java");
		assertTrue("the decision is its own", service.contains("CarChange.of(tripCarId"));
		assertTrue("and a different car ends the trip",
			service.contains("endTripNow(System.currentTimeMillis(), TripLogic.REASON_CAR_CHANGED)"));
		String recorder = source(PACKAGE + "TripRecorder.java");
		assertTrue("the recorder can end the trip through its own state machine",
			recorder.contains("public void endTripNow(long timestampMs, String reason)"));
		assertTrue("and it does so only while recording",
			recorder.contains("if (logic.isRecording())"));
	}
}
