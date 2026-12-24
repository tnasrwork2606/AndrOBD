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
	public void resetAdapter()
	{
		adapterSetUp = false;
		adapterSetUpAtMs = 0L;
		// a live answer from the connection before this one is no proof that the
		// adapter is set up now: the setup which is starting has to finish first
		awaitingSetup = true;
	}

	/** true from an adapter reset until a setup has finished again */
	private volatile boolean awaitingSetup;

	/**
	 * The protocol reported that the setup finished and the ECU was found. It is
	 * called from the status change event, which can arrive before the first tick
	 * and before the status has already moved on to CONNECTED.
	 */
	public void noteAdapterSetUp()
	{
		awaitingSetup = false;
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
	                   boolean adapterReady, boolean liveDataSeen, boolean linkUp,
	                   boolean tripOpen, long now)
	{
		if (!linkUp)
		{
			// nothing is connected: the next connection sets the adapter up again
			adapterSetUp = false;
			adapterSetUpAtMs = 0L;
		}
		else if (adapterReady || (liveDataSeen && !awaitingSetup))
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
			if (adapterReady)
			{
				// a setup which finished is what the reset was waiting for
				awaitingSetup = false;
			}
		}
		if (currentService != service)
		{
			// another service: its own time starts here, and a finished reading of
			// the service before it stays finished
			service = currentService;
			sinceMs = now;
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
		boolean finished = isFinished(currentService, queueEmpty, answerComplete, tripOpen, running);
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
	                           boolean tripOpen, long running)
	{
		if (LiveDataPolicy.isCodesService(service))
		{
			// the queue can be empty while the answer to the last command is still
			// on its way, so both have to say the reading is over
			return running >= serviceLimitMs || (queueEmpty && answerComplete);
		}
		// freeze frame, vehicle info and test control: only a running trip may take
		// them away, and only after the limit
		return tripOpen && running >= serviceLimitMs;
	}
}
