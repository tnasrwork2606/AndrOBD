package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.Before;
import org.junit.Test;

/**
 * Reading fault codes with the real protocol class, the way the adapter behaves
 * on the car: the protocol keeps the service number after the last code has
 * arrived, so only an empty command queue shows that the reading is over.
 * <p>
 * Without that, a trip stayed paused until the next connection change.
 */
public class FaultCodeReadTest
{
	private ElmProt prot;

	@Before
	public void freshProtocol()
	{
		prot = new ElmProt();
		prot.reset();
		assertFalse("no request is queued before the reading starts", ObdProt.isBusy());
	}

	/**
	 * The adapter answers the three queued requests in the order they are sent:
	 * permanent codes 0A first, then pending 07, then stored 03.
	 */
	private void answerTheQueuedRequests()
	{
		answer("4A000000000000");
		answer("47000000000000");
		answer("43013300000000");
	}

	/** the adapter sends the answer line first, then the prompt */
	private void answer(String dataLine)
	{
		prot.handleTelegram(dataLine.toCharArray());
		prot.handleTelegram(">".toCharArray());
	}

	@Test
	public void theProtocolKeepsTheServiceNumberAfterTheCodes()
	{
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		assertTrue("the requests are queued", ObdProt.isBusy());

		answerTheQueuedRequests();

		assertFalse("nothing is left to send", ObdProt.isBusy());
		assertEquals("the service number stays set", ObdProt.OBD_SVC_READ_CODES, prot.getService());
	}

	@Test
	public void theFinishedReadingIsSeenAsFinished()
	{
		long start = 1000L;
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		assertFalse(LiveDataPolicy.isOtherServiceFinished(prot.getService(), ObdProt.isBusy(),
			start, start + 500L));

		answerTheQueuedRequests();

		assertTrue(LiveDataPolicy.isOtherServiceFinished(prot.getService(), ObdProt.isBusy(),
			start, start + 500L));
	}

	@Test
	public void theTripGoesOnAfterTheCodesAreRead()
	{
		TripLogic logic = new TripLogic();
		final boolean[] ended = {false};
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
			}

			@Override
			public void onTripEnded(long timestampMs, String reason)
			{
				ended[0] = true;
			}
		});

		logic.onRpm(820.0, 1000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		logic.setPaused(true, 2000L);

		answerTheQueuedRequests();

		boolean finished = LiveDataPolicy.isOtherServiceFinished(prot.getService(),
			ObdProt.isBusy(), 2000L, 3000L);
		assertTrue(finished);
		logic.setPaused(false, 3000L);
		logic.tick(4000L);

		assertTrue(logic.isRecording());
		assertFalse(ended[0]);
	}

	@Test
	public void theTripEndsWhenTheAdapterIsLostDuringTheReading()
	{
		TripLogic logic = new TripLogic();
		final String[] reason = {null};
		logic.setListener(new TripLogic.Listener()
		{
			@Override
			public void onTripStarted(long timestampMs)
			{
			}

			@Override
			public void onTripEnded(long timestampMs, String endedReason)
			{
				reason[0] = endedReason;
			}
		});

		logic.onRpm(820.0, 1000L);
		prot.setService(ObdProt.OBD_SVC_READ_CODES, true);
		logic.setPaused(true, 2000L);
		logic.onConnection(false, 2500L);

		logic.tick(2500L + TripLogic.END_GRACE_MS + 1L);

		assertFalse(logic.isRecording());
		assertEquals(TripLogic.REASON_CONNECTION_LOST, reason[0]);
	}
}
