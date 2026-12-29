package com.fr3ts0n.ecu.gui.androbd;

/**
 * Decides tick by tick whether the recorder keeps the live data running and
 * whether the trip is paused for another service.
 * <p>
 * The protocol keeps the number of a finished service, so the number alone says
 * nothing. Reading fault codes ends when the command queue is empty and the
 * answer to the last command has arrived. Freeze frame, vehicle info and test
 * control never fill that queue, so they are never ended while the user is on
 * that screen; only a running trip may take them away, and only after the limit.
 * <p>
 * Live data is never asked for before the adapter has finished its setup and
 * found the ECU, which is what makes a reconnect wait instead of cutting in.
 */
public final class ServiceSupervisor
{
	/** what the caller has to do now */
	public static final class Step
	{
		/** another service is reading: the trip waits, it does not end */
		public final boolean pause;
		/** the adapter may be asked for live data now */
		public final boolean startLiveData;

		Step(boolean pause, boolean startLiveData)
		{
			this.pause = pause;
			this.startLiveData = startLiveData;
		}
	}

	private static final Step IDLE = new Step(false, false);

	/**
	 * His K8 follow-up: a page which reads values goes back to live data as soon as
	 * it has read all of them once, and never later than this after the last new
	 * value, so a page which answers nothing does not hold the live data for a
	 * minute.
	 */
	public static final long PAGE_QUIET_MS = 10_000L;

	/** the page has read all its values once, and when its last new value came */
	private volatile boolean pageValuesRead;
	private volatile long pageValueAtMs;

	private int service = LiveDataPolicy.SERVICE_NONE;
	private long sinceMs = -1L;
	/** a service whose reading is over: it never pauses the trip a second time */
	private int settledService = -1;
	/** the adapter setup finished and found the ECU during this connection */
	private volatile boolean adapterSetUp;
	/** when that happened, 0 while it has not */
	private volatile long adapterSetUpAtMs;
	/** how long another service may hold the live data back */
	private volatile long serviceLimitMs = LiveDataPolicy.OTHER_SERVICE_LIMIT_MS;

	/**
	 * Forget the adapter setup, for a disconnect or a new connection. The status
	 * of the protocol is momentary, so the setup is remembered until here.
	 */
	public void resetAdapter(long now)
	{
		adapterSetUp = false;
		adapterSetUpAtMs = 0L;
		// a live answer from before this moment is no proof that the adapter is set
		// up now: the setup which starts here has to finish first
		resetAtMs = now;
	}

	/** when the adapter was last set up again, so an older live answer cannot count */
	private volatile long resetAtMs;

	/**
	 * The protocol reported that the setup finished and the ECU was found. It is
	 * called from the status change event, which can arrive before the first tick
	 * and before the status has already moved on to CONNECTED.
	 */
	public void noteAdapterSetUp()
	{
		adapterSetUp = true;
	}

	/**
	 * @param limitMs how long another service may hold the live data back
	 */
	public void setServiceLimitMs(long limitMs)
	{
		serviceLimitMs = Math.max(1000L, limitMs);
	}

	/** @return how long another service may hold the live data back */
	public long getServiceLimitMs()
	{
		return serviceLimitMs;
	}

	/** @return true while this connection's setup has finished */
	public boolean isAdapterSetUp()
	{
		return adapterSetUp;
	}

	/** @return when the setup finished, 0 while it has not */
	public long adapterSetUpAtMs()
	{
		return adapterSetUpAtMs;
	}

	/**
	 * The page which is open has read all its values once, or has just received a
	 * new one. Freeze frame and vehicle information end on this instead of waiting
	 * for the limit, so the live data comes back as soon as the page is done.
	 *
	 * @param valuesReadOnce true when every value of the page has arrived once
	 * @param lastNewValueMs when the last new value arrived, 0 when none did
	 */
	public void notePageProgress(boolean valuesReadOnce, long lastNewValueMs)
	{
		pageValuesRead = valuesReadOnce;
		pageValueAtMs = lastNewValueMs;
	}

	/**
	 * @param currentService the service the protocol is running now
	 * @param queueEmpty the protocol has no request left to send
	 * @param answerComplete the answer to the last sent command has arrived
	 * @param adapterReady the adapter setup is done and the ECU was found
	 * @param linkUp the adapter is connected, or demo data is being played
	 * @param tripOpen a trip is being recorded
	 * @param now current time
	 * @return what to do now
	 */
	public Step update(int currentService, boolean queueEmpty, boolean answerComplete,
	                   boolean adapterReady, long lastLiveAnswerMs, boolean linkUp,
	                   boolean tripOpen, long now)
	{
		if (!linkUp)
		{
			// nothing is connected: the next connection sets the adapter up again
			adapterSetUp = false;
			adapterSetUpAtMs = 0L;
		}
		else if (adapterReady || lastLiveAnswerMs > resetAtMs)
		{
			// the status event, the momentary status, or a live answer: any of them
			// proves the adapter is set up and reading. The moment is kept, because
			// the status moves on from ECU detected to connected and the setup is
			// still done then.
			if (!adapterSetUp)
			{
				adapterSetUpAtMs = now;
			}
			adapterSetUp = true;
		}
		if (currentService != service)
		{
			// another service: its own time starts here, and a finished reading of
			// the service before it stays finished
			service = currentService;
			sinceMs = now;
			// a page starts from nothing: the progress of the page before it is not
			// this page's progress
			pageValuesRead = false;
			pageValueAtMs = 0L;
			if (currentService != settledService)
			{
				settledService = -1;
			}
		}
		if (!LiveDataPolicy.isReadingService(currentService))
		{
			// nothing is reading: no pause, and live data starts as soon as the
			// adapter is ready for it
			boolean start = adapterSetUp && linkUp
				&& currentService != LiveDataPolicy.SERVICE_DATA;
			return start ? new Step(false, true) : IDLE;
		}

		long running = Math.max(0L, now - sinceMs);
		boolean finished = isFinished(currentService, queueEmpty, answerComplete, tripOpen, running, now);
		if (finished)
		{
			settledService = currentService;
		}
		// a pause is never open ended, and a reading which is over never pauses again
		boolean pause = !finished
			&& currentService != settledService
			&& running < serviceLimitMs;
		boolean start = finished && adapterSetUp && linkUp;
		if (!pause && !start)
		{
			return IDLE;
		}
		return new Step(pause, start);
	}

	/**
	 * @return true when that service has stopped reading
	 */
	private boolean isFinished(int service, boolean queueEmpty, boolean answerComplete,
	                           boolean tripOpen, long running, long now)
	{
		if (LiveDataPolicy.isCodesService(service))
		{
			// the queue can be empty while the answer to the last command is still
			// on its way, so both have to say the reading is over
			return running >= serviceLimitMs || (queueEmpty && answerComplete);
		}
		if (LiveDataPolicy.isPageService(service))
		{
			/* His K8 follow-up: a page which reads values gives the live data back as
			   soon as it has read all its values once, and in any case ten seconds
			   after the last new value - or ten seconds after the page opened when
			   nothing came at all, so a page which answers nothing cannot hold the
			   live data for the old minute. A slow car, or a car with two computers,
			   keeps the page open because every new value moves the moment on. */
			if (pageValuesRead)
			{
				return true;
			}
			long quietSince = pageValueAtMs > 0L ? pageValueAtMs : sinceMs;
			return quietSince > 0L && now - quietSince >= PAGE_QUIET_MS;
		}
		// the test control page keeps its own rule: only a running trip may take it
		// away, and only after the limit
		return tripOpen && running >= serviceLimitMs;
	}
}
