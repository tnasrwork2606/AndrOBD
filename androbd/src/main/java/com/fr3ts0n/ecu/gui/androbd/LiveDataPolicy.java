package com.fr3ts0n.ecu.gui.androbd;

/**
 * The service numbers the live data decision has to tell apart. The protocol
 * keeps the number of a finished service, so the number alone never says that a
 * service is still reading.
 */
public final class LiveDataPolicy
{
	/** ObdProt.OBD_SVC_NONE */
	public static final int SERVICE_NONE = 0x00;
	/** ObdProt.OBD_SVC_DATA */
	public static final int SERVICE_DATA = 0x01;
	/** ObdProt.OBD_SVC_FREEZEFRAME */
	public static final int SERVICE_FREEZEFRAME = 0x02;
	/** ObdProt.OBD_SVC_READ_CODES */
	public static final int SERVICE_READ_CODES = 0x03;
	/** ObdProt.OBD_SVC_CLEAR_CODES */
	public static final int SERVICE_CLEAR_CODES = 0x04;
	/** ObdProt.OBD_SVC_O2_RESULT */
	public static final int SERVICE_O2_RESULT = 0x05;
	/** ObdProt.OBD_SVC_MON_RESULT */
	public static final int SERVICE_MON_RESULT = 0x06;
	/** ObdProt.OBD_SVC_PENDINGCODES */
	public static final int SERVICE_PENDINGCODES = 0x07;
	/** ObdProt.OBD_SVC_CTRL_MODE, the test control screen */
	public static final int SERVICE_CTRL_MODE = 0x08;
	/** ObdProt.OBD_SVC_VEH_INFO */
	public static final int SERVICE_VEH_INFO = 0x09;
	/** ObdProt.OBD_SVC_PERMACODES */
	public static final int SERVICE_PERMACODES = 0x0A;

	/** another service never holds the live data back longer than this */
	public static final long OTHER_SERVICE_LIMIT_MS = 60_000L;

	private LiveDataPolicy()
	{
		// static use only
	}

	/**
	 * @param service the service the protocol is running now
	 * @return true when that service reads something else than live data
	 */
	public static boolean isReadingService(int service)
	{
		return service != SERVICE_NONE && service != SERVICE_DATA;
	}

	/** how long the live answers may be missing before the screens say so */
	public static final long SILENCE_MS = 5000L;

	/**
	 * A reading which is no longer live: the answers have stopped, it never came,
	 * or it is older than the age its own PID may have. The OBD data list greys
	 * these and says that the answers have stopped, instead of showing the numbers
	 * from before the silence as if they were live.
	 *
	 * @param stalled true while the answers have stopped
	 * @param answeredAtMs when this PID last answered, -1 when never
	 * @param ageLimitMs how old an answer of this PID may be
	 * @param now the moment to measure from
	 * @return true when the reading is not live
	 */
	public static boolean isReadingStale(boolean stalled, long answeredAtMs, long ageLimitMs,
	                                     long now)
	{
		if (stalled || answeredAtMs < 0L)
		{
			return true;
		}
		return now - answeredAtMs > Math.max(1L, ageLimitMs);
	}

	/**
	 * The same rule for a screen which can show more than the live data.
	 * <p>
	 * Freeze frame and vehicle information are not in the live readings at all, so
	 * the rule for a live reading would grey every one of them for ever. Only
	 * service 1 is live, and only its readings are greyed when they stop arriving.
	 *
	 * @param service the service the screen is showing
	 * @param stalled true while the answers have stopped
	 * @param answeredAtMs when the reading arrived, -1 when it never did
	 * @param ageLimitMs how old it may be
	 * @param now the moment
	 * @return true when the reading must be shown as not live
	 */
	public static boolean isReadingStale(int service, boolean stalled, long answeredAtMs,
	                                     long ageLimitMs, long now)
	{
		if (service != SERVICE_DATA)
		{
			// freeze frame, vehicle information and the rest are not live readings
			return false;
		}
		return isReadingStale(stalled, answeredAtMs, ageLimitMs, now);
	}

	/** nothing is shown: the data is live */
	public static final int MESSAGE_NONE = 0;
	/** the answers have stopped: reconnecting */
	public static final int MESSAGE_RECONNECTING = 1;
	/** the adapter is being set up again, or the data is not back yet */
	public static final int MESSAGE_CONNECTING = 2;

	/**
	 * Which message explains the page, if any.
	 * <p>
	 * After a reset the stalled flag goes off at once and the setup notice only
	 * comes ten seconds later, so the page was empty in between and nothing
	 * explained it. One of the two messages stays on from the moment the answers
	 * stop, or the adapter is set up again, until a new live answer has arrived.
	 *
	 * @param stalled true while the answers have stopped
	 * @param setupSlow true when the setup has taken longer than the notice
	 * @param recovering true when the data was lost and has not come back yet
	 * @return one of the MESSAGE_ constants
	 */
	public static int message(boolean stalled, boolean setupSlow, boolean recovering)
	{
		if (stalled)
		{
			return MESSAGE_RECONNECTING;
		}
		if (setupSlow || recovering)
		{
			return MESSAGE_CONNECTING;
		}
		return MESSAGE_NONE;
	}

	/**
	 * The state behind the message: from the moment the data is lost, or the
	 * adapter is set up again, until a new live answer has arrived.
	 */
	public static final class Recovery
	{
		// written on the service thread and read on the page's thread
		private volatile boolean shown;
		private volatile long fromMs = -1L;

		/**
		 * @param liveAnswerMs the last live answer at the moment it went wrong
		 */
		public void onTrouble(long liveAnswerMs)
		{
			shown = true;
			if (fromMs < 0L)
			{
				fromMs = liveAnswerMs;
			}
		}

		/**
		 * @param liveAnswerMs the last live answer now
		 */
		public void onLiveAnswer(long liveAnswerMs)
		{
			if (shown && liveAnswerMs > fromMs)
			{
				// a new answer: the data is back and the page can explain itself again
				shown = false;
				fromMs = -1L;
			}
		}

		/** @return true while the data has not come back */
		public boolean isShown()
		{
			return shown;
		}

		/** forget it: a new connection starts from nothing */
		public void reset()
		{
			shown = false;
			fromMs = -1L;
		}
	}

	/** how long a connection may take to set the adapter up before the screens say so */
	public static final long SETUP_NOTICE_MS = 10_000L;

	/**
	 * True while the link is up but the adapter has not finished setting itself
	 * up, ten seconds after the connection. The driving screens say that they are
	 * connecting to the car then, instead of showing an empty page with nothing
	 * to explain it.
	 *
	 * @param linkUp the adapter is connected, or the demo is playing
	 * @param adapterReady the setup finished and the ECU was found
	 * @param demo demo mode is playing the answers
	 * @param connectedSinceMs when the connection opened, 0 when it is not open
	 * @param now the moment to measure from
	 * @return true when the setup is taking longer than it should
	 */
	public static boolean isSetupSlow(boolean linkUp, boolean adapterReady, boolean demo,
	                                  long connectedSinceMs, long now)
	{
		if (!linkUp || adapterReady || demo || connectedSinceMs <= 0L)
		{
			return false;
		}
		return now - connectedSinceMs > SETUP_NOTICE_MS;
	}

	/**
	 * True while the link is up and the live answers have stopped. The numbers on the
	 * screens are from before the silence then, and showing them would look live.
	 * <p>
	 * It is never true in demo mode (the demo plays its own answers), never during the
	 * adapter setup (nothing is expected yet), and never while another service such as
	 * the fault codes is reading (live data is not being asked for then).
	 *
	 * @param linkUp the adapter is connected, or the demo is playing
	 * @param adapterReady the setup finished and the ECU was found
	 * @param demo demo mode is playing the answers
	 * @param service the service the protocol is running now
	 * @param lastLiveAnswerMs when the last live answer arrived, 0 when none arrived
	 * @param now the moment to measure from
	 * @return true when the live data has stopped
	 */
	public static boolean isLiveDataStalled(boolean linkUp, boolean adapterReady, boolean demo,
	                                        int service, long lastLiveAnswerMs,
	                                        long setupFinishedMs, long now)
	{
		return isLiveDataStalled(linkUp, adapterReady, demo, service, lastLiveAnswerMs,
			setupFinishedMs, 0L, now);
	}

	/**
	 * The first seconds after live data is asked for again are not a stall.
	 */
	public static final long RETURN_GRACE_MS = 6000L;

	/**
	 * The same rule for the moment he comes back to the driving screens.
	 * <p>
	 * On 27 Dec the log said "no live answer for 61926 ms" and then "live data
	 * back after 64864 ms", while he was on another screen for that minute. The
	 * other screen reads its own service, so live data is not asked for while it
	 * is open and nothing is missing; the silence was counted from the last answer
	 * of the car instead of from the moment live data was asked for again, so the
	 * return itself looked like a stall of a minute. The silence of a return is
	 * counted from the return, and its first six seconds are never a stall. A
	 * silence which goes on after them is still found.
	 *
	 * @param linkUp the adapter is connected, or the demo is playing
	 * @param adapterReady the setup finished and the ECU was found
	 * @param demo demo mode is playing the answers
	 * @param service the service the protocol is running now
	 * @param lastLiveAnswerMs when the last live answer arrived, 0 when none arrived
	 * @param setupFinishedMs when the setup finished, 0 when it has not
	 * @param liveAskedAgainMs when live data was asked for again after another
	 *                         service, 0 when it was not asked for again since the
	 *                         last answer
	 * @param now the moment to measure from
	 * @return true when the live data has stopped
	 */
	public static boolean isLiveDataStalled(boolean linkUp, boolean adapterReady, boolean demo,
	                                        int service, long lastLiveAnswerMs,
	                                        long setupFinishedMs, long liveAskedAgainMs,
	                                        long now)
	{
		if (!linkUp || !adapterReady || demo || service != SERVICE_DATA)
		{
			return false;
		}
		// a return to live data starts the silence again: what came before it was
		// another screen's reading, not a missing answer
		boolean askedAgain = liveAskedAgainMs > 0L && liveAskedAgainMs >= lastLiveAnswerMs;
		// the silence is counted from the last answer; a connection which never got
		// one at all counts from the moment its setup finished, or a link that dies
		// right after the setup would show nothing for ever
		long since = askedAgain ? liveAskedAgainMs
			: (lastLiveAnswerMs > 0L ? lastLiveAnswerMs : setupFinishedMs);
		if (since <= 0L)
		{
			return false;
		}
		return now - since > (askedAgain ? RETURN_GRACE_MS : SILENCE_MS);
	}

	/**
	 * Fault codes are requested through the command queue: stored, pending and
	 * permanent codes, and clearing them.
	 *
	 * @param service the service the protocol is running now
	 * @return true when that service works through the command queue
	 */
	public static boolean isCodesService(int service)
	{
		return service == SERVICE_READ_CODES
			|| service == SERVICE_PENDINGCODES
			|| service == SERVICE_PERMACODES
			|| service == SERVICE_CLEAR_CODES;
	}

	/**
	 * His K8 follow-up: the two pages which read a set of values once - freeze frame
	 * and vehicle information - give the live data back when they are done, instead
	 * of waiting for the limit of another service. Test control is not one of them:
	 * it keeps asking as long as it is open.
	 *
	 * @param service the service the protocol is running now
	 * @return true when that service is a page which reads its values once
	 */
	public static boolean isPageService(int service)
	{
		return service == SERVICE_FREEZEFRAME || service == SERVICE_VEH_INFO;
	}

	/**
	 * Freeze frame, vehicle info and test control keep asking on their own and
	 * never fill the command queue, so the queue cannot say when they are done.
	 *
	 * @param service the service the protocol is running now
	 * @return true when that service is one of the screens which read values
	 */
	public static boolean isUserScreenService(int service)
	{
		return service == SERVICE_FREEZEFRAME
			|| service == SERVICE_VEH_INFO
			|| service == SERVICE_CTRL_MODE;
	}
}
