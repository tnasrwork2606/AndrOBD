/*
 * (C) Copyright 2015 by fr3ts0n <erwin.scheuch-heilig@gmx.at>
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation; either version 2 of
 * the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place, Suite 330, Boston,
 * MA 02111-1307 USA
 */

package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.prot.TelegramListener;
import com.fr3ts0n.prot.TelegramWriter;

import java.beans.PropertyChangeEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.Vector;


/**
 * Communication protocol to talk to a ELM327 OBD interface
 *
 * @author erwin
 */
public class ElmProt
	extends ObdProt
	implements TelegramListener, TelegramWriter, Runnable
{
	/**
	 * virtual OBD service for CAN monitoring
	 */
	public static final int OBD_SVC_CAN_MONITOR = 256;
	
	/**
	 * property name for ECU addresses
	 */
	public static final String PROP_ECU_ADDRESS = "ecuaddr";
	/**
	 * property name for protocol status
	 */
	public static final String PROP_STATUS = "status";
	
	/**
	 * CAN protocol handler
	 */
	public static final CanProtFord canProt = new CanProtFord();
	/**
	 * Adaptive timing handler
	 */
	public final AdaptiveTiming mAdaptiveTiming = new AdaptiveTiming();

	/** the command which asks the adapter for the protocol it is speaking */
	private static final String PROTOCOL_QUERY = CMD.CMD_HEADER + "DP";

	/** protocol name as reported by the adapter (ATDP), null until known */
	private volatile String adapterProtocol = null;

	/** the expected number of answers a live request may ask for on CAN */
	private final AnswerCount answerCount = new AnswerCount();
	/** a normal request for the same PID is on the line, judging the count */
	private boolean probePending;
	/**
	 * His K8 follow-up: true once the page which is open has been asked for all its
	 * values once. Freeze frame and vehicle information give the live data back on
	 * this, instead of holding it for a minute.
	 */
	private volatile boolean pageValuesRead;

	/** @return true when the open page has read all its values once */
	public boolean hasPageValuesRead()
	{
		return pageValuesRead;
	}

	/**
	 * His point after b14: a computer which was asked in this opening and gave no answer
	 * keeps "No answer" while the page is on screen, even after the live data starts and
	 * the page's "reading" flag is cleared again.
	 */
	private final java.util.Set<String> pageComputersAsked =
		new java.util.HashSet<String>();

	/**
	 * @param address the computer, as the page names it
	 * @return true when this opening has already asked that computer
	 */
	public boolean hasPageComputerBeenAsked(String address)
	{
		return address != null && !address.isEmpty()
			&& pageComputersAsked.contains(address.toUpperCase(java.util.Locale.US));
	}

	/** @param address the computer this opening is asking now */
	private void noteComputerAsked(int address)
	{
		String text = addressText(address);
		if (text != null)
		{
			pageComputersAsked.add(text.toUpperCase(java.util.Locale.US));
		}
	}

	/**
	 * His review of 0d802bba, point 1: the page's own copy of the frame, taken when the
	 * service leaves the freeze frames. It is null while the page is still reading.
	 */
	private volatile FreezeFrameCopy freezeFrameCopy;

	/** @return the copy of the frame the page shows once live data is back, or null */
	public FreezeFrameCopy getFreezeFrameCopy()
	{
		return freezeFrameCopy;
	}

	/** a new look at the page starts from the live list again */
	public void clearFreezeFrameCopy()
	{
		freezeFrameCopy = null;
	}

	/** when the not-ready state last asked 0100, 0 when it has not asked yet */
	private long notReadyAskedMs;

	/**
	 * His point 1 after the push: the car did not answer the search on this link. The
	 * setup is still the setup, but its commands are not exempt from the pacing any
	 * more: one complete setup goes out once, and after the first NO DATA, UNABLE TO
	 * CONNECT or silence the waiting of the battery rule decides the pace again.
	 */
	private boolean carDidNotAnswer;

	/** when a request to the car was last created, for the pace of a car which never answered */
	private long lastCarRequestMs;

	/** the shortest space between two requests to a car which has not answered on this
	 *  connection at all: sixty a minute, which is what b14 asked a sleeping car */
	private static final long CAR_REQUEST_SPACING_MS = 1000L;

	/**
	 * His rule for a car which never answered on this connection: a new request to the car
	 * is not created more often than sixty times a minute. A car which answered keeps
	 * b14's own pace untouched, so a real stall while driving recovers as fast as there.
	 *
	 * @param nowMs the moment
	 * @return true when a new request to the car may be created now
	 */
	private boolean carRequestAllowed(long nowMs)
	{
		/* the search is what counts, not any good answer: the detection answers of a
		   second computer made this look answered while the search got nothing */
		if (!carDidNotAnswer)
		{
			return true;
		}
		/* sixty a minute in the two minutes of b14's recovery, which is b14's own rate
		   there, and one every ten seconds after them, which is the pace of the waiting */
		long spacing = ObdProt.readiness().recoveryAsInB13(nowMs)
			? CAR_REQUEST_SPACING_MS : CarReadiness.SLOW_ASK_MS;
		if (nowMs - lastCarRequestMs < spacing)
		{
			return false;
		}
		lastCarRequestMs = nowMs;
		return true;
	}

	/**
	 * His point 2 after the push: the setup of the app itself must not be starved by the
	 * live request. The headers and the search of the ECUs are queued by queryEcus(), and
	 * that only runs once the queue is empty - a live request pushed at every answer kept
	 * the queue full, so the headers never went out and the status never reached
	 * "ECU detected". And a car which never answered this connection is asked at most
	 * sixty times a minute, wherever the request comes from.
	 */
	private void pushLiveRequest()
	{
		if (detectionAfterWaiting)
		{
			/* his review of 7428e4e4: the detection does not wait in tick for a line which
			   is not busy - with live data the line never is. It takes the place of the
			   next live request, in the request stream where the app asks for one. */
			detectionAfterWaiting = false;
			queryEcus();
			sendQueuedTelegram();
			return;
		}
		if (isSetupPhase() || isCommandOutstanding())
		{
			return;
		}
		if (!carRequestAllowed(ObdProt.now()))
		{
			return;
		}
		pushTelegram(nextRequestTelegram());
	}

	/**
	 * His point 1 after b14: a car which is not ready is asked one thing only, the
	 * supported-PID request, once every two seconds, and nothing else goes out at all.
	 * Both the poll and the requests the pages and the service build pass through here,
	 * so one place decides.
	 *
	 * @param type the service of the request
	 * @param id the PID of the request
	 * @return true when this request may go out
	 */
	private boolean notReadyAllows(int type, Object id)
	{
		CarReadiness readiness = ObdProt.readiness();
		long nowMs = ObdProt.now();
		if (readiness.isReady() || readiness.recoveryAsInB13(nowMs))
		{
			/* his case 1 and 3: for the first two minutes a car which says nothing keeps
			   b13's recovery untouched, so a real stall while driving comes back as fast
			   as it did in b13 */
			return true;
		}
		if (setupStillFresh())
		{
			// his point 1 after the eight: the setup's own questions are not paced,
			// as long as the car has not failed to answer them
			return true;
		}
		if (readiness.hasGivenUp(nowMs))
		{
			noteGaveUp();
			return false;
		}
		if (readiness.isRefused())
		{
			// his case 2: only the supported-PID request, at the pace of the waiting
			boolean maskRequest = type == OBD_SVC_DATA
				&& id instanceof Integer && ((Integer) id).intValue() == 0;
			if (!maskRequest || nowMs - notReadyAskedMs < readiness.askIntervalMs(nowMs))
			{
				return false;
			}
			notReadyAskedMs = nowMs;
			return true;
		}
		// his case 1 after the first two minutes: one attempt every ten seconds
		if (nowMs - lastSilentAttemptMs < CarReadiness.SLOW_ASK_MS)
		{
			return false;
		}
		lastSilentAttemptMs = nowMs;
		return true;
	}

	/** when the waiting last sent one attempt of its own */
	private long lastSilentAttemptMs;

	/**
	 * The same decision for the queued commands, which do not know their PID any more.
	 *
	 * @param command the command which is about to go out
	 * @return true when it may go out
	 */
	/** @return true when the next queued command is one of the adapter's own */
	private boolean setupCommandWaiting()
	{
		if (cmdStack.isEmpty())
		{
			return false;
		}
		String next = cmdStack.peek();
		return next != null && next.toUpperCase(java.util.Locale.US).startsWith("AT");
	}

	private boolean notReadyAllowsQueued(String command)
	{
		CarReadiness readiness = ObdProt.readiness();
		long nowMs = ObdProt.now();
		if (readiness.hasGivenUp(nowMs))
		{
			// after ten minutes nothing goes out, not even the adapter's own setup
			noteGaveUp();
			return false;
		}
		if (readiness.isReady() || readiness.recoveryAsInB13(nowMs))
		{
			return true;
		}
		if (isSetupPhase())
		{
			/* his point 1 after the eight: the setup after a new link goes out completely
			   and in b13's order, whatever the car does. The waiting for the car begins
			   once the setup is over; until then its own questions are part of it.
			   His point 1 after the push: the queue keeps b14's shape here, and the
			   fresh 0100 of the fallback is the one the pacing holds back. */
			return true;
		}
		if (command != null && command.toUpperCase(java.util.Locale.US).startsWith("AT"))
		{
			/* his point 1 after the eight: the adapter's own commands stay inside the
			   adapter and never wake the car, so they are not paced with the requests to
			   the car. After a new link the setup has to go out completely, or a
			   reconnected adapter keeps no echo, no headers and no protocol. */
			return true;
		}
		if (command != null && command.equals(searchCommand))
		{
			// the recovery's own attempt is paced by its own timer
			return true;
		}
		if (readiness.isRefused())
		{
			if (!"0100".equals(command)
				|| nowMs - notReadyAskedMs < readiness.askIntervalMs(nowMs))
			{
				return false;
			}
			notReadyAskedMs = nowMs;
			return true;
		}
		if (nowMs - lastSilentAttemptMs < CarReadiness.SLOW_ASK_MS)
		{
			return false;
		}
		lastSilentAttemptMs = nowMs;
		return true;
	}

	/**
	 * His battery rule: a link which is lost, or a car which says nothing, is the same
	 * waiting as a refusal. Only a good answer of the car sets the ten minutes back.
	 *
	 * @param nowMs the moment
	 */
	public void noteNoAnswer(long nowMs)
	{
		if (ObdProt.readiness().onNoAnswer(nowMs))
		{
			firePropertyChange(new java.beans.PropertyChangeEvent(this,
				ObdProt.PROP_CAR_READY, Boolean.TRUE, Boolean.FALSE));
		}
	}

	/** true once the give-up was told to the app for this waiting */
	private boolean gaveUpNotified;

	/** tell the app that the waiting is over, once */
	private void noteGaveUp()
	{
		if (gaveUpNotified)
		{
			return;
		}
		gaveUpNotified = true;
		firePropertyChange(new java.beans.PropertyChangeEvent(this,
			ObdProt.PROP_CAR_GIVEN_UP, Boolean.FALSE, Boolean.TRUE));
	}

	/** the frame number the page is reading now, -1 while none is chosen */
	private volatile int freezeFrameReading = -1;

	/**
	 * His fix after 0d802bba: choosing a frame always starts the page again. The frame
	 * number comes first, then the supported PIDs of that frame are asked, so the page
	 * never mixes the values of two frames. The same service would otherwise send
	 * nothing, because a change of service is what sends the request.
	 */
	@Override
	public void setFreezeFrame_Id(int freezeFrame_Id)
	{
		boolean sameFrame = service == OBD_SVC_FREEZEFRAME
			&& freezeFrame_Id == freezeFrameReading;
		/* the frame number first; when the live data had taken the page this also
		   switches the service back to the freeze frames */
		super.setFreezeFrame_Id(freezeFrame_Id);
		if (sameFrame)
		{
			// the selector reported the frame it is already reading: no second reading
			return;
		}
		freezeFrameReading = freezeFrame_Id;
		freezeFrameCopy = null;
		ObdProt.noteFreezeFrameAnswer(false);
		pageValuesRead = false;
		ObdProt.PidPvs.clear();
		askTheFrame();
	}

	/** asks the supported PIDs of the chosen frame, with its number in the request */
	private void askTheFrame()
	{
		char[] command = createTelegram(emptyBuffer, OBD_SVC_FREEZEFRAME, Integer.valueOf(0));
		pushTelegram(answerCount.apply(String.valueOf(command), OBD_SVC_FREEZEFRAME, 0));
		sendQueuedTelegram();
	}

	/** the telegram of that probe, built when the NO DATA arrived */
	private String probeTelegram;
	/** the PID of the last live request, so a probe can ask the same one */
	private int lastRequestedPid = -1;

	/**
	 * @return the protocol name the adapter reported, or null if it is not known yet
	 */
	public String getAdapterProtocol()
	{
		return adapterProtocol;
	}

	/**
	 * @param text an answer as the adapter sent it
	 * @return true when it is nothing but the prompt character
	 */
	public static boolean isOnlyPrompt(String text)
	{
		if (text == null || text.length() == 0)
		{
			return true;
		}
		for (int i = 0; i < text.length(); i++)
		{
			char c = text.charAt(i);
			if (c != '>' && c != '\r' && c != '\n' && c != ' ')
			{
				return false;
			}
		}
		return true;
	}

	/**
	 * forget the protocol name reported by the adapter
	 */
	public void clearAdapterProtocol()
	{
		adapterProtocol = null;
		answerCount.reset();
	}
	
	/**
	 * number of bytes expected from opponent
	 */
	private int charsExpected = 0;
	/**
	 * remember last command which was sent
	 */
	private char[] lastCommand;
	
	/**
	 * preferred ELM protocol to be selected
	 */
	static private PROT preferredProtocol = PROT.ELM_PROT_AUTO;
	
	/**
	 * list of identified ECU addresses
	 */
	final TreeSet<Integer> ecuAddresses = new TreeSet<Integer>();
	/**
	 * selected ECU address
	 */
	private int selectedEcuAddress = 0;

	/** His K5: the receive filter is on the engine computer, the other one is not heard */
	private boolean engineFilterSet;

	/**
	 * His K5: the adapter said OK to the filter. Only then is one computer heard, and
	 * only then may the counted request be used: a filter which is merely queued
	 * hides nothing yet.
	 */
	private boolean filterAccepted;

	/** His K5: the adapter refused the filter command ("?"), so the filter is not used */
	private boolean filterRefused;

	/**
	 * His review after b14: the last 0100 went out while no filter was on the line, so
	 * every computer on the bus answered it and the last answer is the one the list of
	 * supported PIDs was built from. The flag says the list may be another computer's,
	 * and it is asked again once the filter is on. Every 0100 which goes out sets it
	 * afresh, so the 0100 asked with the filter on clears it again.
	 */
	private boolean masksWithoutFilter;
	/**
	 * custom ELM initialisation commands
	 */
	private final Vector<String> customInitCommands = new Vector<String>();
	/**
	 * last detected message counter ID
	 */
	private int lastMsgId = 0;

	/**
	 * ELM protocol ID's
	 */
	public enum PROT
	{
		ELM_PROT_AUTO("Automatic"),
		ELM_PROT_J1850PWM("SAE J1850 PWM (41.6 KBaud)"),
		ELM_PROT_J1850VPW("SAE J1850 VPW (10.4 KBaud)"),
		ELM_PROT_9141_2("ISO 9141-2 (5 Baud Init)"),
		ELM_PROT_14230_4("ISO 14230-4 KWP (5 Baud Init)"),
		ELM_PROT_14230_4F("ISO 14230-4 KWP (fast Init)"),
		ELM_PROT_15765_11_F("ISO 15765-4 CAN (11 Bit ID, 500 KBit)"),
		ELM_PROT_15765_29_F("ISO 15765-4 CAN (29 Bit ID, 500 KBit)"),
		ELM_PROT_15765_11_S("ISO 15765-4 CAN (11 Bit ID, 250 KBit)"),
		ELM_PROT_15765_29_S("ISO 15765-4 CAN (29 Bit ID, 250 KBit)"),
		ELM_PROT_J1939_29_S("SAE J1939 CAN (29 bit ID, 250* kbaud)"),
		ELM_PROT_USER1_CAN_11_S("User1 CAN (11* bit ID, 125* kbaud)"),
		ELM_PROT_USER2_CAN_11_S("User2 CAN (11* bit ID, 50* kbaud)");
		private final String description;
		
		PROT(String _description)
		{
			description = _description;
		}
		
		@Override
		public String toString()
		{
			return description;
		}
	}
	
	/**
	 * possible ELM responses and ID's
	 */
	enum RSP_ID
	{
		PROMPT(">"),
		OK("OK"),
		MODEL("ELM"),
		NODATA("NODATA"),
		SEARCH("SEARCHING"),
		ERROR("ERROR"),
		NOCONN("UNABLE"),
		NOCONN2("NABLETO"),
		CANERROR("CANERROR"),
		BUSBUSY("BUSBUSY"),
		BUSERROR("BUSERROR"),
		BUSINIERR("BUSINIT:ERR"),
		BUSINIERR2("BUSINIT:BUS"),
		BUSINIERR3("BUSINIT:...ERR"),
		FBERROR("FBERROR"),
		DATAERROR("DATAERROR"),
		BUFFERFULL("BUFFERFULL"),
		STOPPED("STOPPED"),
		RXERROR("<"),
		QMARK("?"),
		UNKNOWN("");
		private final String response;
		
		RSP_ID(String response)
		{
			this.response = response;
		}
		
		@Override
		public String toString()
		{
			return response;
		}
	}
	
	/**
	 * possible communication states
	 */
	public enum STAT
	{
		UNDEFINED("Undefined"),
		INITIALIZING("Initializing"),
		INITIALIZED("Initialized"),
		ECU_DETECT("ECU detect"),
		ECU_DETECTED("ECU detected"),
		CONNECTING("Connecting"),
		CONNECTED("Connected"),
		NODATA("No data"),
		STOPPED("Stopped"),
		DISCONNECTED("Disconnected"),
		BUSERROR("BUS error"),
		DATAERROR("DATA error"),
		RXERROR("RX error"),
		ERROR("Error");
		private final String elmState;
		
		STAT(String state)
		{
			elmState = state;
		}
		
		@Override
		public String toString()
		{
			return elmState;
		}
	}
	
	/**
	 * numeric IDs for commands
	 */
	public enum CMD
	{
		RESET("Z", 0, true), ///< reset adapter
		WARMSTART("WS", 0, true), ///< warm start
		PROTOCLOSE("PC", 0, true), ///< protocol close
		DEFAULTS("D", 0, true), ///< set all to defaults
		INFO("I", 0, true), ///< request adapter info
		LOWPOWER("LP", 0, true), ///< switch to low power mode
		ECHO("E", 1, true), ///< enable/disable echo
		SETLINEFEED("L", 1, true), ///< enable/disable line feeds
		SETSPACES("S", 1, true), ///< enable/disable spaces
		SETHEADER("H", 1, true), ///< enable/disable header response
		GETPROT("DP", 0, true), ///< get protocol
		SETPROT("SP", 1, true), ///< set protocol
		CANMONITOR("MA", 0, true), ///< monitor CAN messages
		SETPROTAUTO("SPA", 1, true), ///< set protocol auto
		ADAPTTIMING("AT", 1, true), ///< Set ELM internal adaptive timing (0-2)
		SETTIMEOUT("ST", 2, true), ///< set timeout (x*4ms)
		SETTXHDR("SH", 3, true), ///< set TX header
		SETCANRXFLT("CRA", 3, true), ///< set CAN RX filter
		CLRCANRXFLT("CRA", 0, true); ///< clear CAN RX filter
		
		static final String CMD_HEADER = "AT";
		private final String command;
		final int paramDigits;
		private final boolean disablingAllowed;
		private boolean enabled = true;
		
		CMD(String cmd, int numDigitsParameter, @SuppressWarnings("SameParameterValue") boolean allowAdaption)
		{
			command = cmd;
			paramDigits = numDigitsParameter;
			disablingAllowed = allowAdaption;
		}
		
		@Override
		public String toString()
		{
			return CMD_HEADER + command;
		}
		
		public boolean isEnabled()
		{
			return enabled;
		}
		
		void setEnabled(boolean enabled)
		{
			if (disablingAllowed)
			{
				this.enabled = enabled;
			}
			// log current state
			log.fine(String.format("ELM command '%s' -> %s",
				toString(),
				this.enabled ? "enabled" : "disabled"));
		}
		
		public boolean isDisablingAllowed()
		{
			return disablingAllowed;
		}
	}
	
	/**
	 * Adaptive timing mode
	 */
	public enum AdaptTimingMode
	{
		OFF,
		ELM_AT1,
		ELM_AT2,
		SOFTWARE
	}
	
	/**
	 * Adaptive ELM timing handler
	 * * optimizes ELM message timeout at runtime
	 */
	public class AdaptiveTiming
	{
		/**
		 * for ELM message timeout handling
		 */
		/**
		 * max. ELM Message Timeout [ms]
		 */
		private static final int ELM_TIMEOUT_MAX = 1000;
		/**
		 * default ELM message timeout
		 */
		private static final int ELM_TIMEOUT_DEFAULT = 200;
		/**
		 * Learning resolution of ELM Message Timeout [ms]
		 */
		private static final int ELM_TIMEOUT_RES = 4;
		/**
		 * minimum ELM timeout
		 */
		int ELM_TIMEOUT_MIN = 12;
		/**
		 * minimum ELM timeout (learned from vehicle)
		 */
		int ELM_TIMEOUT_LRN_LOW = 12;
		/**
		 * ELM message timeout: defaults to approx 200 [ms]
		 */
		int elmMsgTimeout = ELM_TIMEOUT_MAX;
		
		/**
		 * adaptive timing handling enabled?
		 */
		private AdaptTimingMode mode = AdaptTimingMode.OFF;
		
		public AdaptTimingMode getMode()
		{
			return mode;
		}
		
		public void setMode(AdaptTimingMode mode)
		{
			
			log.info(String.format("AdaptiveTiming mode: %s -> %s",
				this.mode.toString(),
				mode.toString()));
			this.mode = mode;
			// initialize with new mode
			initialize();
		}
		
		/**
		 * min. (configured) ELM Message Timeout
		 *
		 * @return minimum (configured) ELM timeout value [ms]
		 */
		public int getElmTimeoutMin()
		{
			return ELM_TIMEOUT_MIN;
		}
		
		/**
		 * Set min. (configured) ELM Message Timeout
		 *
		 * @param elmTimeoutMin minimum (configured) ELM timeout value [ms]
		 */
		public void setElmTimeoutMin(int elmTimeoutMin)
		{
			log.info(String.format("ELM min timeout: %d -> %d",
				ELM_TIMEOUT_MIN, elmTimeoutMin));
			ELM_TIMEOUT_MIN = elmTimeoutMin;
		}
		
		/**
		 * Initialize timing hadler
		 */
		void initialize()
		{
			if (mode == AdaptTimingMode.SOFTWARE)
			{
				// ... reset learned minimum timeout ...
				setElmTimeoutLrnLow(getElmTimeoutMin());
				// set default timeout
				setElmMsgTimeout(ELM_TIMEOUT_DEFAULT);
				// switch OFF ELM internal adaptive timing
				pushCommand(CMD.ADAPTTIMING, 0);
			}
			else
			{
				pushCommand(CMD.ADAPTTIMING, mode.ordinal());
			}
		}
		
		/**
		 * Adapt ELM message timeout
		 *
		 * @param increaseTimeout increase/decrease timeout
		 */
		void adapt(boolean increaseTimeout)
		{
			if (mode != AdaptTimingMode.SOFTWARE) { return; }
			if (increaseTimeout)
			{
				// increase OBD timeout since we may expect answers too fast
				if ((elmMsgTimeout + ELM_TIMEOUT_RES) < ELM_TIMEOUT_MAX)
				{
					// increase timeout, since we have just timed out
					setElmMsgTimeout(elmMsgTimeout + ELM_TIMEOUT_RES);
					// ... and limit MIN timeout for this session
					setElmTimeoutLrnLow(elmMsgTimeout);
				}
			}
			else
			{
				// reduce OBD timeout towards minimum limit
				if ((elmMsgTimeout - ELM_TIMEOUT_RES) >= getElmTimeoutLrnLow())
				{
					setElmMsgTimeout(elmMsgTimeout - ELM_TIMEOUT_RES);
				}
				
			}
		}
		
		/**
		 * LOW Learn value ELM Message Timeout
		 *
		 * @return currently learned timout value [ms]
		 */
		private int getElmTimeoutLrnLow()
		{
			return ELM_TIMEOUT_LRN_LOW;
		}
		
		/**
		 * set LOW Learn value ELM Message Timeout
		 *
		 * @param elmTimeoutLrnLow new learn value [ms]
		 */
		private void setElmTimeoutLrnLow(int elmTimeoutLrnLow)
		{
			log.info(String.format("ELM learn timeout: %d -> %d",
				ELM_TIMEOUT_LRN_LOW, elmTimeoutLrnLow));
			ELM_TIMEOUT_LRN_LOW = elmTimeoutLrnLow;
		}
		
		/**
		 * Set message timeout to ELM adapter to wait for valid response from vehicle
		 * If this timeout expires before a valid response is received from the
		 * vehicle, the ELM adapter will respond with "NO DATA"
		 *
		 * @param newTimeout desired timeout in milliseconds
		 */
		private void setElmMsgTimeout(int newTimeout)
		{
			if (newTimeout > 0 && newTimeout != elmMsgTimeout)
			{
				log.info("ELM Timeout: " + elmMsgTimeout + " -> " + newTimeout);
				// set the timeout variable
				elmMsgTimeout = newTimeout;
				// queue the new timeout message
				pushCommand(CMD.SETTIMEOUT, newTimeout / 4);
			}
		}
	}
	
	/**
	 * Creates a new instance of ElmProtocol
	 */
	public ElmProt()
	{
	}
	
	/**
	 * set preferred ELM protocol to be used
	 *
	 * @param protoIndex preferred ELM protocol index
	 */
	public static void setPreferredProtocol(int protoIndex)
	{
		preferredProtocol = PROT.values()[protoIndex];
		log.info("Preferred protocol: " + preferredProtocol);
	}
	
	/**
	 * set ECU address to be received
	 *
	 * @param ecuAddress ECU address to be filtered / 0 = clear address filter
	 */
	/**
	 * His K5: with two computers on a CAN bus and none chosen by the user, the filter
	 * is set to the engine computer once the detection is done. Only the engine is
	 * heard then, the counted live request is safe again and no header command is
	 * needed. With one computer no filter command is sent at all, as before.
	 */
	private void applyEngineFilter()
	{
		if (!ObdProt.isCanProtocol() || filterRefused || engineFilterSet
			|| selectedEcuAddress != 0 || ecuAddresses.size() < 2)
		{
			return;
		}
		Integer engine = engineAddress();
		if (engine == null)
		{
			return;
		}
		log.info(String.format("two computers: the filter goes to the engine 0x%x", engine));
		// his K5 review, item 10: the answers which come now belong to this computer,
		// so the filter which goes out is the address they are stored under
		filterAddress = engine.intValue();
		// the filter alone hides the other computer: no header command is needed
		pushCommand(CMD.SETCANRXFLT, engine.intValue());
		engineFilterSet = true;
		// the filter must be on before the next request goes out
		sendQueuedTelegram();
	}

	/**
	 * His K5 review, item 5: after the sweep the filter was left on the last computer
	 * asked, so the live data was answered by the transmission and the engine's
	 * requests came back NO DATA. Before the live data starts the filter goes back to
	 * the engine, or to his own choice, and the adapter says OK to it first.
	 */
	private void returnTheFilterToTheEngine()
	{
		if (filterRefused || !ObdProt.isCanProtocol())
		{
			return;
		}
		if (filterAddress == 0 && !engineFilterSet)
		{
			// no filter is on the line: a car with one computer never gets one, and
			// b13 sent none there either
			return;
		}
		int wanted = selectedEcuAddress;
		if (wanted == 0)
		{
			Integer engine = engineAddress();
			wanted = engine == null ? 0 : engine.intValue();
		}
		if (wanted == 0 || wanted == groupComputer)
		{
			return;
		}
		groupComputer = wanted;
		engineFilterSet = false;
		filterAccepted = false;
		/* his B after b14: the filter which goes out is the address the answers are
		   stored under, as it is everywhere else. Without this the app kept filing
		   every answer under the last computer of the sweep, so the second computer's
		   row of the page showed the engine's data on the next opening. */
		filterAddress = wanted;
		log.info(String.format("the filter goes back to 0x%x before the live data", wanted));
		pushCommand(CMD.SETCANRXFLT, wanted);
		sendQueuedTelegram();
	}

	/**
	 * @return the address of the engine computer among the ones the detection found
	 */
	private Integer engineAddress()
	{
		for (Integer one : ecuAddresses)
		{
			if (ObdProt.isEngineAddress(String.format("%X", one)))
			{
				return one;
			}
		}
		// no known engine address: the first one the detection found carries it
		return ecuAddresses.isEmpty() ? null : ecuAddresses.first();
	}

	/**
	 * @return true when the adapter said OK to the filter, so only one computer is
	 *         heard and the counted request may be used
	 */
	public boolean isEngineFiltered()
	{
		return filterAccepted && !filterRefused;
	}

	/**
	 * @return true when the adapter refused the filter command on this connection
	 */
	public boolean isFilterRefused()
	{
		return filterRefused;
	}

	/** the computer whose answers the running service group collects, 0 = none yet */
	private int groupComputer;

	/** a request of the group is waiting for the adapter's OK to the filter */
	private boolean groupRequestDue;

	/** the computers to ask, engine first; his own choice leaves only that one in it */
	private final java.util.List<Integer> sweep = new java.util.ArrayList<Integer>();

	/** which of them is being asked now */
	private int sweepAt;

	/** the service the sweep was built for */
	private int sweepService = -1;

	/**
	 * His B after b14: the sweep of the last group has been through every computer, so
	 * the next group of the same page starts at the engine again. Without this the page
	 * asked the engine only and left the other computer's row as the last opening left
	 * it, which is the wrong data he saw on a second opening.
	 */
	private boolean sweepFinished;

	/**
	 * His K5: the same group of questions goes to each computer in turn, the engine
	 * first. His own choice of a computer wins: then only that one is in the sweep.
	 */
	private void buildSweep()
	{
		sweep.clear();
		sweepAt = 0;
		sweepService = service;
		sweepFinished = false;
		if (selectedEcuAddress != 0)
		{
			sweep.add(Integer.valueOf(selectedEcuAddress));
			return;
		}
		java.util.List<Integer> found = new java.util.ArrayList<Integer>(ecuAddresses);
		Integer engine = engineAddress();
		if (engine != null)
		{
			found.remove(engine);
			sweep.add(engine);
		}
		sweep.addAll(found);
	}

	/**
	 * His K5: the group of this computer is answered; the next computer is asked the
	 * same questions, and the filter moves to it before its first request.
	 *
	 * @return true when there is another computer to ask
	 */
	private boolean advanceToNextComputer()
	{
		if (filterRefused)
		{
			/* His review point 2: the adapter refused the filter, so there is no way
			   to hear one computer alone. The questions of a page go out one time,
			   as they did in b13, and not once per computer. */
			return false;
		}
		if (sweepService != service)
		{
			// the group which just ended is this service's: its list of computers is
			// built now if no request of it had to wait for a filter
			buildSweep();
		}
		if (sweep.isEmpty())
		{
			sweepFinished = true;
			return false;
		}
		if (sweepAt + 1 >= sweep.size())
		{
			// every computer has been asked: the group is done, and the next group
			// of this page asks the engine first again
			sweepFinished = true;
			return false;
		}
		sweepAt++;
		groupComputer = sweep.get(sweepAt).intValue();
		filterAccepted = false;
		engineFilterSet = false;
		ObdProt.restartPidRunForComputer();
		log.info(String.format("the same questions go to the next computer 0x%x", groupComputer));
		return true;
	}

	/**
	 * @return true when this service asks each computer in turn: the vehicle info,
	 *         the codes and the freeze frames
	 */
	private boolean perComputerService()
	{
		return service == ObdProt.OBD_SVC_VEH_INFO || service == ObdProt.OBD_SVC_READ_CODES
			|| service == ObdProt.OBD_SVC_PENDINGCODES || service == ObdProt.OBD_SVC_PERMACODES
			|| service == ObdProt.OBD_SVC_FREEZEFRAME;
	}

	/**
	 * His review of 1383992a, point 5: the question which waited for the filter's OK. A
	 * page of codes asks three questions of each computer, the other pages ask for the
	 * next PID.
	 */
	private void queueTheWaitingRequest()
	{
		if (service == OBD_SVC_READ_CODES || service == OBD_SVC_PENDINGCODES
			|| service == OBD_SVC_PERMACODES)
		{
			queueCodeRequests();
			sendQueuedTelegram();
			return;
		}
		pushLiveRequest();
	}

	/**
	 * His review of 1383992a, point 5: the three code requests of one computer, in the
	 * order the page asks them. They are pushed, so they come out stored, pending,
	 * permanent.
	 */
	@Override
	protected void queueCodeRequests()
	{
		pushTelegram(String.format(java.util.Locale.US, "%02X", Integer.valueOf(OBD_SVC_PERMACODES)));
		pushTelegram(String.format(java.util.Locale.US, "%02X", Integer.valueOf(OBD_SVC_PENDINGCODES)));
		pushTelegram(String.format(java.util.Locale.US, "%02X", Integer.valueOf(OBD_SVC_READ_CODES)));
	}

	/**
	 * His K5: the requests of a group go out only once the filter for that computer is
	 * in place and the adapter has said OK to it. Until then the filter command is on
	 * its way and the request waits, so no answer of the other computer can be taken
	 * for this one's.
	 *
	 * @return true when the group's requests may go out now
	 */
	private boolean filterReadyForGroup()
	{
		if (!ObdProt.isCanProtocol() || !perComputerService())
		{
			// the K-line, or a service which does not ask per computer
			return true;
		}
		if (filterRefused)
		{
			/* His review point 2: the adapter said "?" to the filter once, so it is
			   not tried again on this connection. The questions go out without it,
			   one time each, and no answer is filed under a computer the app did not
			   hear from. */
			return true;
		}
		if (ecuAddresses.size() < 2 && groupComputer == 0)
		{
			// one computer: no filter command at all, as before
			return true;
		}
		if (sweepService != service || sweepFinished)
		{
			/* a new page, or the next group of the same page: the engine is asked
			   first again, so no computer keeps the answers of the group before */
			buildSweep();
			groupComputer = sweep.isEmpty() ? 0 : sweep.get(0).intValue();
		}
		if (filterAccepted && !filterRefused)
		{
			return true;
		}
		if (groupComputer != 0)
		{
			groupRequestDue = true;
			// his K5 review, item 10: the answers of this computer belong to it, so
			// the filter which is going out now is the address they are stored under
			filterAddress = groupComputer;
			noteComputerAsked(groupComputer);
			pushCommand(CMD.SETCANRXFLT, groupComputer);
			// the filter must be on the line now, or the request waits for ever
			sendQueuedTelegram();
		}
		return false;
	}

	/**
	 * His K5: the next request of the running service, queued behind the filter of the
	 * computer whose answers this group collects.
	 */
	private void queueNextRequest()
	{
		if (!filterReadyForGroup())
		{
			return;
		}
		if (setupStillFresh())
		{
			/* his point 3 after the push: the first 0100 of the setup is the search for the
			   car, and it is asked again while the setup is still fresh, even when the
			   adapter has said nothing yet. pushLiveRequest() holds every request back
			   during the setup, so an adapter which went quiet for twenty seconds and then
			   worked again had nothing to ask and stayed dead where b14 had live data in a
			   second. */
			pushTelegram(nextRequestTelegram());
			return;
		}
		pushLiveRequest();
	}

	/**
	 * @return true when only one computer is heard, so the counted request is safe
	 */
	private boolean oneComputerHeard()
	{
		// his rule: only after the adapter said OK to the filter, never while the
		// command is still only queued
		return filterAccepted && !filterRefused;
	}

	/**
	 * @return the computer whose answers the running group collects, 0 when none
	 */
	/**
	 * @return the computers this car's detection found, as a copy
	 */
	public java.util.Set<Integer> getEcuAddresses()
	{
		return new TreeSet<Integer>(ecuAddresses);
	}

	public int getGroupComputer()
	{
		return groupComputer;
	}

	/**
	 * His own choice of computer. It is remembered as his, so the sweep asks only that
	 * one and the engine filter stands aside.
	 *
	 * @param ecuAddress the address he chose, 0 to clear the filter
	 */
	public void setEcuAddress(int ecuAddress)
	{
		selectedEcuAddress = ecuAddress;
		applyFilter(ecuAddress);
	}

	/**
	 * His K5 review, item 3: the engine the app picks by itself is not his choice.
	 * The filter is applied the same way, but the address is not remembered as his,
	 * so the sweep still asks every computer and the engine filter keeps its own way.
	 *
	 * @param ecuAddress the address the app picked
	 */
	public void setEcuAddressAutomatic(int ecuAddress)
	{
		applyFilter(ecuAddress);
	}

	/** @return the address he chose himself, 0 when the app chose it */
	public int getOwnChoiceAddress()
	{
		return selectedEcuAddress;
	}

	/**
	 * @param ecuAddress the address to filter to, 0 to clear the filter
	 */
	private void applyFilter(int ecuAddress)
	{
		if (filterRefused)
		{
			/* His review point 2: this adapter refused the filter, so no filter command
			   goes out again on this connection, not even for his own choice. An answer
			   which carries no computer keeps no computer name rather than a guessed
			   one. */
			log.info("the adapter refused the filter: the choice is not filtered");
			filterAddress = 0;
			return;
		}
		log.info(String.format("Set ECU address: 0x%x", ecuAddress));
		// his K5 review, item 6: the answer belongs to the computer the filter lets
		// through, so that is the address every answer of this connection is stored
		// under; 0 clears it and a K-line answer has no address at all
		filterAddress = ecuAddress;
		// ensure headers are off
		pushCommand(CMD.SETHEADER, 0);
		// set/clear RX filter
		pushCommand((ecuAddress != 0) ? CMD.SETCANRXFLT : CMD.CLRCANRXFLT, ecuAddress);
		/* His K5: the commands are on the queue and must go out now. Without this they
		   sat there until some other answer happened to flush the queue, which is the
		   same fault the engine filter and the next computer's filter had. */
		sendQueuedTelegram();
	}
	
	/**
	 * disable a set of ELM commands ELM commands from preference
	 *
	 * @param disabledCmds set of ELM commands (ATxx strings) to be disabled
	 */
	public static void disableCommands(Set<String> disabledCmds)
	{
		for (CMD cmd : CMD.values())
		{
			cmd.setEnabled(disabledCmds == null
			               || !disabledCmds.contains(cmd.toString()));
		}
	}
	
	/**
	 * create ELM command string from command id and paramter
	 *
	 * @param cmdID ID of ELM command
	 * @param param parameter for ELM command (0 if not required)
	 * @return command char sequence or NULL if command disabled/invalid
	 */
	private String createCommand(CMD cmdID, int param)
	{
		String cmd = null;
		if (cmdID.isEnabled())
		{
			cmd = cmdID.toString();
			// if parameter is required and provided, add parameter to command
			if (cmdID.paramDigits > 0)
			{
				String fmtString = "%0".concat(String.valueOf(cmdID.paramDigits)).concat("X");
				cmd += String.format(fmtString, param);
			}
		}
		// return command String
		return cmd;
	}

	/**
	 * Send telegram form command queue
	 */
	private synchronized void sendQueuedTelegram()
	{
		if (halted)
		{
			// the line is halted: not one character may go out
			return;
		}
		if (isLineBusy())
		{
			// a command is on the line: its prompt has not arrived yet, so nothing
			// else may be sent, or the adapter answers STOPPED and two chains
			// interrupt each other for ever. The same holds while the answer of a
			// lost command may still be on its way.
			return;
		}
		if(!cmdStack.isEmpty())
		{
			// get last cmd stack element
			String next = cmdStack.peek();
			if (!notReadyAllowsQueued(next))
			{
				/* b14's own shape: a refused queue is cleared, so the waiting branch
				   below can fill it again. Popping one command here left the queue
				   non-empty for ever on a car which never answers, and nothing was
				   added after the second minute. */
				cmdStack.clear();
				cmdKinds.clear();
				return;
			}
			String cmd = cmdStack.pop();
			commandKindOnLine = cmdKinds.isEmpty() ? KIND_OTHER
				: cmdKinds.pop().intValue();
			// send the telegram
			sendTelegram(cmd.toCharArray());
		}

	}

	/** how long a normal command may stay on the line before it is taken as lost */
	public static final long STALL_TIMEOUT_MS = 2000L;

	/** a reset of the adapter takes longer than a request */
	public static final long RESET_TIMEOUT_MS = 5000L;

	/** the first request, and any request while the adapter is being set up, takes
	 *  much longer: the bus start-up and the protocol search run in it */
	public static final long SETUP_TIMEOUT_MS = 15000L;

	/** the line has to be quiet this long before a lost command is replaced */
	public static final long QUIET_MS = 1000L;


	/**
	 * His point 4 after the push: the car was asleep when the link came up, so the
	 * detection never ran and the app has no filter, no engine address and no
	 * fingerprint. The first good answer after that waiting runs it once.
	 */
	private boolean detectionAfterWaiting;

	/**
	 * His review of 7428e4e4: a detection which found its computers on this link is
	 * complete, and nothing is detected again for the link. A positive answer while the
	 * detection runs is what completes it.
	 */
	private boolean detectionComplete;

	/** true while the answer of a command which was taken as lost is still coming */
	private boolean discardingStale;

	/** when the command which was taken as lost was dropped */
	private long discardedAtMs;

	/** how many commands were taken as lost on this connection */
	private int droppedCommands;

	/** @return how many commands were taken as lost, so a caller can count them */
	public synchronized int getDroppedCommands()
	{
		return droppedCommands;
	}

	/** how often a STOPPED answer may put the same command back on the line */
	public static final int MAX_STOPPED_RETRIES = 3;

	/** how often a setup command which got no answer at all is asked again */
	public static final int MAX_SETUP_RETRIES = 2;

	/** how long to wait before the search for the car is asked again */
	public static final long SEARCH_RETRY_MS = 4000L;

	/**
	 * His battery rule: after the first two minutes of a car which says nothing, the search
	 * is asked again this often. Ten seconds would be one attempt every ten seconds, but the
	 * setup which follows the answer takes a few seconds too, and he asked for live data
	 * back within eleven seconds of the car starting.
	 */
	public static final long RECOVERY_ASK_MS = 8000L;

	/** true when a setup command used all its retries and the setup cannot finish */
	private volatile boolean setupCommandGaveUp;

	/**
	 * @return true when a setup command has used all its retries, so the setup has
	 *         to be started again from the beginning
	 */
	public boolean hasSetupCommandGivenUp()
	{
		return setupCommandGaveUp;
	}

	/** the setup was started again: the count starts over */
	public void clearSetupCommandGaveUp()
	{
		setupCommandGaveUp = false;
	}

	/**
	 * The car has not answered yet. The setup step is kept as it is, and the page
	 * shows that the car is being waited for: the step used to be turned into
	 * CONNECTING, and the answer to the search then took the data path, which set
	 * CONNECTED, so the ECU was never found and live data never started.
	 */
	private volatile boolean waitingForCar;

	/**
	 * @return true while the car has not answered the search and it is asked again
	 */
	public boolean isWaitingForCar()
	{
		return waitingForCar;
	}

	/** the adaptive timing was set for this connection */
	private boolean adaptiveTimingSet;

	/** when the search is asked again, 0 when it is not waiting */
	private long searchRetryAtMs;

	/** the search command which is asked again */
	private String searchCommand;

	/**
	 * The car did not answer the search. It is asked again after a pause, not at
	 * once: an adapter which is asked without a pause answers nothing at all, and
	 * the setup would never finish when the ignition comes on.
	 */
	/** how often the search was asked again on this connection */
	private int searchRetries;

	/** @return how often the car did not answer the search, for the stall log */
	public synchronized int getSearchRetries()
	{
		return searchRetries;
	}

	private void scheduleSearchRetry()
	{
		searchRetries++;
		/* his point 1 after the push: from this moment the setup is paced */
		carDidNotAnswer = true;
		if (lastCommand == null)
		{
			return;
		}
		searchCommand = new String(lastCommand).trim();
		/* his battery rule: after the first two minutes of a car which says nothing, the
		   recovery itself is the one attempt every ten seconds, so a car which starts then
		   brings the live data back within eleven seconds without the app asking faster */
		long retryMs = ObdProt.readiness().isSilent()
			&& !ObdProt.readiness().recoveryAsInB13(ObdProt.now())
			? RECOVERY_ASK_MS : SEARCH_RETRY_MS;
		searchRetryAtMs = ObdProt.now() + retryMs;
		/* his battery rule: a car which answers nothing at all - ignition off, or an
		   adapter which says UNABLE TO CONNECT - waits on the same times as a car
		   which refuses, so the app stops after ten minutes either way */
		if (ObdProt.readiness().onNoAnswer(ObdProt.now()))
		{
			gaveUpNotified = false;
			firePropertyChange(new java.beans.PropertyChangeEvent(this,
				ObdProt.PROP_CAR_READY, Boolean.TRUE, Boolean.FALSE));
		}
		log.info("the car did not answer, the search is asked again in "
			+ (SEARCH_RETRY_MS / 1000) + " s");
	}

	/** how often each setup command was already asked again on this connection */
	private final java.util.Map<String, Integer> setupRetries = new java.util.HashMap<String, Integer>();

	/** how many STOPPED answers the same command has collected */
	private int stoppedRetries;

	/** true when the adapter printed its own start text without being asked */
	private volatile boolean adapterRestarted;

	/** when the adapter printed its own start text, 0 when it has not */
	private volatile long adapterRestartAtMs;

	/**
	 * @return true when the adapter printed its start text by itself, which means it
	 *         restarted: the engine was cranked and the battery voltage dropped
	 */
	public boolean hasAdapterRestarted()
	{
		return adapterRestarted;
	}

	/** @return when the adapter restarted by itself, 0 when it has not */
	public long adapterRestartAtMs()
	{
		return adapterRestartAtMs;
	}

	/**
	 * The adapter restarted by itself and the line has been quiet long enough for
	 * the setup to start: the caller sets the adapter up again at once, without
	 * waiting for the gap which separates its own resets.
	 *
	 * @param nowMs the moment to look at
	 * @return true when the setup has to run again now
	 */
	public synchronized boolean adapterRestartDue(long nowMs)
	{
		if (!adapterRestarted)
		{
			return false;
		}
		long quietSince = Math.max(adapterRestartAtMs, lastRxMs);
		return nowMs - quietSince >= QUIET_MS;
	}

	/** the restart was answered: the next one is a new one */
	public void clearAdapterRestarted()
	{
		adapterRestarted = false;
	}

	/** this many STOPPED answers in a row stop the sending completely */
	public static final int MAX_CONSECUTIVE_STOPPED = 5;

	/** how many single commands may go out after such a halt before a full setup */
	public static final int MAX_QUIET_PROBES = 2;

	/** text keeps arriving but no live answer for this long: the adapter is stuck */
	public static final long LIVE_SILENCE_MS = 5000L;

	/** his battery rule: how long the car may say nothing before the waiting begins */
	public static final long SILENCE_MS = 5000L;

	/** when this connection's protocol started, so a car which never answered counts */
	private long protocolStartMs;

	/** STOPPED answers which arrived in a row */
	private int consecutiveStopped;

	/** true while nothing at all is sent, after the adapter answered STOPPED too often */
	private boolean halted;

	/** when the halt began, 0 when the line is not halted */
	private long haltedAtMs;

	/** how many single commands went out since the halt */
	private int quietProbes;

	/** true when the line could not be brought back and the setup has to run again */
	private volatile boolean needsSetup;

	/**
	 * @return true when the adapter answered STOPPED so often that nothing more can
	 *         be done on this line and the adapter has to be set up again
	 */
	public boolean needsAdapterSetup()
	{
		return needsSetup;
	}

	/** the setup was started again */
	public void clearNeedsAdapterSetup()
	{
		needsSetup = false;
	}

	/** @return true while nothing at all is being sent */
	public boolean isHalted()
	{
		return halted;
	}

	/**
	 * Stop sending completely. The adapter is working on something and answers
	 * STOPPED to every character it receives, so every further character keeps it
	 * answering STOPPED: the line never becomes quiet and no recovery can start.
	 * Nothing is sent until the line has been quiet for a second.
	 *
	 * @param nowMs the moment
	 * @param why what the log says
	 */
	private void haltLine(long nowMs, String why)
	{
		cmdStack.clear();
		cmdKinds.clear();
		clearOutstandingCommand();
		halted = true;
		haltedAtMs = nowMs;
		quietProbes = 0;
		log.warning("sending stopped: " + why);
	}

	/**
	 * Drop the requests which were waiting on a link which has gone quiet, and
	 * ask exactly one question. It is what the watchdog uses when the line has
	 * been silent for a second: the answers which never came are of no use now.
	 *
	 * @return true when a request went out
	 */
	public synchronized boolean requestOneNow()
	{
		// the line was quiet for a second: whatever was on it is lost
		clearOutstandingCommand();
		cmdStack.clear();
		cmdKinds.clear();
		if (service == OBD_SVC_NONE)
		{
			return false;
		}
		queueNextRequest();
		sendQueuedTelegram();
		return isCommandOutstanding();
	}

	/**
	 * Give the queue a chance to go on, from the service tick and from the
	 * receive path.
	 * <p>
	 * An answer and its prompt can both be lost on a slow link, and then nothing
	 * arrives which could open the gate again: the protocol would sit with one
	 * command on the line for ever, which is the silent stall he saw on the car.
	 * After {@link #STALL_TIMEOUT_MS} the command is taken as lost and the queue
	 * goes on with the next one.
	 *
	 * @param nowMs the moment to measure from
	 * @return true when a lost command was dropped and the queue went on
	 */
	public synchronized boolean tick(long nowMs)
	{
		if (protocolStartMs == 0L)
		{
			protocolStartMs = nowMs;
		}
		long lastGoodMs = Math.max(ObdProt.getLastLiveAnswerMs(), protocolStartMs);
		if (service == OBD_SVC_DATA && ObdProt.isCarReady() && lastGoodMs > 0L
			&& nowMs - lastGoodMs >= SILENCE_MS)
		{
			/* his rule of the state: a car which says nothing for five seconds is not
			   ready. The waiting begins here, before anything else, because a line which
			   was halted is a line whose car is not answering either. The first two
			   minutes of the waiting keep b13's recovery untouched, so a real stall while
			   driving comes back as fast as it did in b13. */
			noteNoAnswer(nowMs);
		}
		if (halted)
		{
			/* His case 1 after the first two minutes: a car which is only asleep keeps one
			   attempt every ten seconds, and the line is not halted for it - an adapter
			   which answers NO DATA is not busy, it has no data. No setup restart is asked
			   for here, and the queue gate decides the pace. */
			if (ObdProt.readiness().isSilent()
				&& !ObdProt.readiness().recoveryAsInB13(nowMs))
			{
				halted = false;
				quietProbes = 0;
				pushTelegram(String.valueOf(createTelegram(emptyBuffer, OBD_SVC_DATA,
					Integer.valueOf(0))));
				sendQueuedTelegram();
				return isCommandOutstanding();
			}
			// the line has to be quiet before anything may go out again: every
			// character sent while the adapter is working earns another STOPPED
			long quietSince = Math.max(haltedAtMs, lastRxMs);
			if (nowMs - quietSince < QUIET_MS)
			{
				return false;
			}
			if (adapterRestarted)
			{
				// the adapter restarted: one full setup starts from the trip service
				// once the line has been quiet, and nothing goes out before it
				return false;
			}
			halted = false;
			quietProbes++;
			if (quietProbes > MAX_QUIET_PROBES)
			{
				// two single commands did not bring the data back: the adapter has
				// to be set up again
				needsSetup = true;
				log.warning("the line did not come back after " + MAX_QUIET_PROBES
					+ " single commands: the adapter has to be set up again");
				return true;
			}
			log.info("the line is quiet again, one command goes out (attempt "
				+ quietProbes + ")");
			return requestOneNow();
		}
		if (!ObdProt.isCarReady() && !ObdProt.readiness().recoveryAsInB13(nowMs)
			&& (!isLineBusy() || ObdProt.readiness().isSilent()))
		{
			/* his point 3 after the push: a command whose answer never came is dropped here
			   too, or the line stays busy for ever and nothing is sent again */
			if (discardingStale && finishDiscarded(nowMs))
			{
				return true;
			}
			if (isCommandOutstanding() && dropStalledCommand(nowMs))
			{
				return true;
			}
			if (!(waitingForCar && isSetupPhase())
				&& (setupCommandWaiting() || (isSetupPhase() && !cmdStack.isEmpty())))
			{
				/* his point 1 after the eight: the setup after a new link goes out first
				   and completely, in b13's order. Its commands never reach the car unless
				   they are its own 0100 and 0120, so pacing them made no sense, and
				   holding them back left a reconnected adapter without echo, headers or
				   protocol. The waiting for the car is paced once the setup is over.
				   His regression of 7428e4e4: while the search is waiting for its answer,
				   the setup commands behind it do not go out. The ATH0 which was waiting
				   went out at 116.75 s with no answer from the car, so the headers were off
				   when the car finally answered and neither computer was found. */
				sendQueuedTelegram();
				return true;
			}
			/* His point 1 after b14: the car is not ready, so the protocol asks the one
			   question which says when it is, and nothing else goes out. The supervisor
			   does not have to ask for it: a car which refuses everything would stop it
			   from asking. The queue gate below decides the pace: two seconds while the
			   car refuses, ten seconds once the first two minutes of silence are over. */
			if (!isCommandOutstanding()
				&& (!carDidNotAnswer || notReadyAllows(OBD_SVC_DATA, Integer.valueOf(0)))
				&& carRequestAllowed(nowMs))
			{
				/* his point 1 after the push: the search goes out at the pace of the
				   waiting once the car failed to answer it. A car which answers - even
				   with a refusal - keeps b14's own pace untouched. */
				pushTelegram(String.valueOf(
					createTelegram(emptyBuffer, OBD_SVC_DATA, Integer.valueOf(0))));
				sendQueuedTelegram();
			}
			return true;
		}
		if (service == OBD_SVC_DATA
			&& isCommandOutstanding() && nowMs - lastRxMs < QUIET_MS
			&& ObdProt.getLastLiveAnswerMs() > 0L
			&& nowMs - ObdProt.getLastLiveAnswerMs() >= LIVE_SILENCE_MS)
		{
			// the adapter keeps sending text but no live answer arrives: it is
			// working on something of its own, and a line which is never quiet is a
			// line which can never be recovered. Only live data is measured this way:
			// a freeze frame or a vehicle information read has no live answers by
			// its nature, and halting the line for it cut the request rate in half
			haltLine(nowMs, "text keeps arriving without a live answer for "
				+ (nowMs - ObdProt.getLastLiveAnswerMs()) + " ms");
			return true;
		}
		if (ObdProt.readiness().isRefused())
		{
			// his case 2: a car which refuses gets no setup restart and no search
			searchRetryAtMs = 0L;
			searchCommand = null;
		}
		if (searchRetryAtMs > 0L && nowMs >= searchRetryAtMs && !isLineBusy())
		{
			// the car may be answering now: the search goes out again
			String command = searchCommand;
			searchRetryAtMs = 0L;
			searchCommand = null;
			if (command != null && !command.isEmpty())
			{
				pushTelegram(command);
				sendQueuedTelegram();
				return true;
			}
		}
		if (discardingStale)
		{
			if (finishDiscarded(nowMs))
			{
				return true;
			}
			return false;
		}
		return dropStalledCommand(nowMs);
	}

	/**
	 * The answer of a command which was taken as lost may still be on its way. It must not
	 * open the gate and it must not be stored under the PID of the request which is sent
	 * next, so nothing is sent until the line has been quiet for a second.
	 * <p>
	 * His point 3 after the push: this ran only on the ready path, so once a command was
	 * dropped in the waiting state the gate stayed shut for ever.
	 *
	 * @param nowMs the moment
	 * @return true when the line is quiet again and the wait is over
	 */
	private boolean finishDiscarded(long nowMs)
	{
		// the quiet second starts when the command was counted as lost, and any text
		// which arrived since restarts it
		long quietSince = Math.max(discardedAtMs, lastRxMs);
		if (nowMs - quietSince < QUIET_MS)
		{
			return false;
		}
		discardingStale = false;
		log.info("the line is quiet again, the lost command is behind us");
		pumpOne(nowMs);
		return true;
	}

	/**
	 * Drop the command on the line when its answer never came.
	 * <p>
	 * His point 3 after the push: this ran only on the path for a car which was ready, so a
	 * command which got no prompt while the app was waiting for the car stayed on the line
	 * for ever and nothing was ever sent again. It is called from the waiting branch as
	 * well now.
	 *
	 * @param nowMs the moment
	 * @return true when a command was dropped
	 */
	private boolean dropStalledCommand(long nowMs)
	{
		long waiting = outstandingForMs(nowMs);
		if (waiting < 0L)
		{
			return false;
		}
		// The limit runs from the later of two moments: the moment the command went
		// out, and the last text from the adapter. Text such as SEARCHING... means
		// the adapter is still working, so it renews the limit; text from before
		// the command was sent belongs to the request before it and does not count.
		long sentAt = nowMs - waiting;
		long since = unansweredFor(sentAt, nowMs);
		long limit = limitOfOutstanding(sentAt);
		if (waiting >= MAX_COMMAND_MS)
		{
			// an adapter which keeps sending text must not hold the gate for ever
			limit = MAX_COMMAND_MS;
			since = waiting;
		}
		if (since < limit)
		{
			return false;
		}
		clearOutstandingCommand();
		droppedCommands++;
		discardingStale = true;
		discardedAtMs = nowMs;
		log.warning("no answer for " + since + " ms (limit " + limit + "), command dropped");
		retryLostSetupCommand();
		return true;
	}

	/**
	 * @return true when the command on the line is our own reset, so its start text
	 *         is the answer we asked for and not a restart of the adapter
	 */
	private boolean isOwnResetCommand()
	{
		if (lastCommand == null)
		{
			return false;
		}
		String command = new String(lastCommand).trim();
		return "ATZ".equalsIgnoreCase(command) || "ATWS".equalsIgnoreCase(command);
	}

	/** true when an answer which belongs to the request on the line has arrived */
	private boolean answerMatched;

	/** the connection the command on the line belongs to */
	private long commandSession;

	/**
	 * The line is busy while a command is on it, and also while the answer of a
	 * command which was taken as lost may still be on its way. A request which
	 * goes out in that moment has its answer thrown away as stale, and the
	 * request after it is answered one request behind.
	 *
	 * @return true when nothing may be sent now
	 */
	public synchronized boolean isLineBusy()
	{
		return halted || isCommandOutstanding() || discardingStale;
	}

	/** no command may hold the gate longer than this, whatever the adapter says */
	public static final long MAX_COMMAND_MS = 30000L;

	/**
	 * @param answer what the adapter sent
	 * @return true when it is a service answer for a PID which is not the one on the
	 *         line
	 */
	private boolean isAnswerOfAnotherRequest(String answer)
	{
		if (lastCommand == null || !isCommandOutstanding())
		{
			return false;
		}
		String command = new String(lastCommand).trim().toUpperCase(java.util.Locale.US);
		if (!command.matches("0[1-9A][0-9A-F]{2}"))
		{
			// an AT command has no service and no PID: its answer cannot be somebody
			// else's
			return false;
		}
		// every service answer carries the service it answers, plus 0x40: 01 answers
		// with 41, 02 with 42, 09 with 49. A PID which is not the one on the line
		// belongs to an earlier request.
		String positive = String.format("%02X", Integer.parseInt(command.substring(0, 2), 16) + 0x40);
		/* His K5: a CAN answer carries its address in front of the service and the
		   adapter puts spaces between the bytes. Compared as it arrives,
		   "7E9 06 41 00 ..." reads as an answer with no PID at all and the second
		   computer's detection answer is thrown away, so the service and the PID are
		   looked for in the answer without its spaces. */
		String plain = withoutSpaces(answer).toUpperCase(java.util.Locale.US);
		String wanted = positive + command.substring(2);
		int at = plain.indexOf(positive);
		if (at < 0 || plain.length() < at + 4)
		{
			return false;
		}
		return !plain.startsWith(wanted, at);
	}

	/**
	 * How long the command on the line has been unanswered: measured from the
	 * later of the moment it went out and the last text from the adapter.
	 *
	 * @param sentAtMs when the command went out
	 * @param nowMs the moment to measure from
	 * @return the time without an answer
	 */
	public long unansweredFor(long sentAtMs, long nowMs)
	{
		long from = Math.max(sentAtMs, lastRxMs);
		return nowMs - from;
	}

	/**
	 * @param sentAtMs when the command went out
	 * @return how long the command which is on the line may take, by its kind
	 */
	public long limitOfOutstanding(long sentAtMs)
	{
		String command = (lastCommand == null) ? "" : new String(lastCommand).trim();
		if ("ATZ".equalsIgnoreCase(command) || "ATWS".equalsIgnoreCase(command))
		{
			return RESET_TIMEOUT_MS;
		}
		if (status == STAT.INITIALIZING || status == STAT.ECU_DETECT
			|| status == STAT.UNDEFINED || status == STAT.CONNECTING
			|| status == STAT.INITIALIZED)
		{
			// the first request and everything during the setup: the bus start-up and
			// the protocol search happen inside it
			return SETUP_TIMEOUT_MS;
		}
		// A request is given the same two seconds whether the line was quiet
		// before it or not: an adapter which needs 1.3 seconds for an answer was
		// having its answer dropped at one second, and the request sent again
		// before it had finished. Two seconds is longer than any answer of his
		// link and short enough that a dead line is noticed.
		return STALL_TIMEOUT_MS;
	}

	/** @return true while the adapter is being set up, before the ECU was found */
	/**
	 * @return true when the search for the car is the command on the line. Only
	 *         0100 is the search: NO DATA to 0120 or 0140 means that there are no
	 *         more supported PIDs, which is the normal end of that part of the
	 *         setup, and asking it again repeated that request for ever.
	 */
	private boolean isSearchOnTheLine()
	{
		return lastCommand != null && "0100".equals(new String(lastCommand).trim());
	}

	private boolean isSetupPhase()
	{
		return status == STAT.UNDEFINED || status == STAT.INITIALIZING
			|| status == STAT.INITIALIZED || status == STAT.CONNECTING
			|| status == STAT.ECU_DETECT;
	}

	/**
	 * @return true while the setup may still go out unpaced: the setup itself, and
	 *         no answer of the car has failed yet on this link. His point 1 after
	 *         the push: one setup after one new link may send its complete list
	 *         once, with one 0100 to the car; after the first NO DATA, UNABLE TO
	 *         CONNECT or silence the pacing of the battery rule applies again,
	 *         also while the status is still the setup's.
	 */
	private boolean setupStillFresh()
	{
		return isSetupPhase() && !carDidNotAnswer;
	}

	/**
	 * A setup command whose answer never came is asked again, at most twice. The
	 * adapter is not set up without it: a queue which simply moved on left the
	 * setup unfinished for ever, no live data came and the connection ended.
	 * The command goes back to the front of the queue and is sent when the line
	 * has been quiet again.
	 */
	private void retryLostSetupCommand()
	{
		if (!isSetupPhase() || lastCommand == null)
		{
			return;
		}
		String lost = new String(lastCommand).trim();
		if (!lost.toUpperCase(java.util.Locale.US).startsWith(CMD.CMD_HEADER))
		{
			// a reading which got no answer is the business of the next reading
			return;
		}
		Integer asked = setupRetries.get(lost);
		int count = (asked == null) ? 0 : asked.intValue();
		if (count >= MAX_SETUP_RETRIES)
		{
			log.warning("setup command " + lost + " got no answer " + count + " times, giving up on it");
			// the setup cannot finish with this command unanswered: the service
			// sets the adapter up again from the beginning
			setupCommandGaveUp = true;
			return;
		}
		setupRetries.put(lost, Integer.valueOf(count + 1));
		log.info("setup command " + lost + " is asked again");
		pushTelegram(lost);
	}

	/**
	 * @return the telegram of the next request of the running service, with the
	 *         expected number of answers when the adapter takes it
	 */
	private String nextRequestTelegram()
	{
		/* his point 1 after b14: a car which is not ready is asked one thing only, the
		   supported-PID request, once every two seconds, until it answers */
		if (ObdProt.isCarReady())
		{
			notReadyAskedMs = 0L;
			lastSilentAttemptMs = 0L;
			gaveUpNotified = false;
		}
		else if (ObdProt.readiness().isRefused())
		{
			// the queue gate below decides whether it may go out now
			return String.valueOf(createTelegram(emptyBuffer, OBD_SVC_DATA, Integer.valueOf(0)));
		}
		Integer pid = getNextSupportedPid();
		lastRequestedPid = pid == null ? -1 : pid.intValue();
		// two computers on the bus: a single counted answer could be the other one's
		// His K5: with the filter on one computer only that one is heard, so the
		// counted request is safe; without a filter both computers answer
		answerCount.onComputers(oneComputerHeard() ? 1 : ecuAddresses.size());
		char[] command = createTelegram(emptyBuffer, service, pid);
		return answerCount.apply(String.valueOf(command), service,
			pid == null ? 0 : pid.intValue());
	}

	/** @return the command which is on the line, as the answer will report it */
	private String outstandingRequest()
	{
		return lastCommand == null ? null : new String(lastCommand);
	}

	/** put exactly one request on the line, if the line is free */
	private synchronized void pumpOne(long nowMs)
	{
		if (isCommandOutstanding())
		{
			return;
		}
		if (cmdStack.isEmpty() && service != OBD_SVC_NONE)
		{
			queueNextRequest();
		}
		sendQueuedTelegram();
	}

	/**
	 * send command to ELM adapter
	 *
	 * @param cmdID ID of ELM command
	 * @param param parameter for ELM command (0 if not required)
	 */
	public synchronized void sendCommand(CMD cmdID, int param)
	{
		pushCommand(cmdID, param);
		// now send command
		sendQueuedTelegram();
	}

	/**
	 * queue command to ELM command stack
	 *
	 * @param cmdID ID of ELM command
	 * @param param parameter for ELM command (0 if not required)
	 */
	private void pushCommand(CMD cmdID, int param)
	{
		String cmd = createCommand(cmdID, param);
		pushTelegram(cmd, kindOf(cmdID));
	}

	/** no command kind worth remembering */
	private static final int KIND_OTHER = 0;
	/** the command on the line sets the receive filter */
	private static final int KIND_FILTER_SET = 1;
	/** the command on the line clears the receive filter */
	private static final int KIND_FILTER_CLEAR = 2;

	/**
	 * His K5 review: SETCANRXFLT and CLRCANRXFLT are the same text, "CRA", and differ
	 * only in whether an address is passed, so the answer cannot be attributed by
	 * reading the command text. Every queued command therefore carries what it is,
	 * and the kind of the command which is on the line is remembered when it is sent.
	 */
	private static int kindOf(CMD cmdID)
	{
		if (cmdID == CMD.SETCANRXFLT)
		{
			return KIND_FILTER_SET;
		}
		if (cmdID == CMD.CLRCANRXFLT)
		{
			return KIND_FILTER_CLEAR;
		}
		return KIND_OTHER;
	}

	/** the kind of the command which is on the line now */
	private volatile int commandKindOnLine = KIND_OTHER;

	/** the address the receive filter is set to, 0 when no filter is set */
	private volatile int filterAddress;

	/**
	 * @param address an ECU address
	 * @return it as the detection writes it: three hex digits on 11 bit, eight on
	 *         29 bit, null for 0
	 */
	static String addressText(int address)
	{
		if (address <= 0)
		{
			return null;
		}
		return address > 0x7FF ? String.format(java.util.Locale.US, "%08X",
			Integer.valueOf(address)) : String.format(java.util.Locale.US, "%03X",
			Integer.valueOf(address));
	}

	/**
	 * @return true when a 0100 is already waiting in the queue, so it is not asked twice
	 */
	private boolean isMaskRequestQueued()
	{
		for (String queued : cmdStack)
		{
			if (queued != null
				&& queued.trim().toUpperCase(java.util.Locale.US).startsWith("0100"))
			{
				return true;
			}
		}
		return false;
	}

	/** the kinds of the queued commands, in step with the queue itself */
	private final java.util.ArrayDeque<Integer> cmdKinds = new java.util.ArrayDeque<Integer>();

	/**
	 * queue generic telegram buffer to command stack
	 * @param tgm telegram buffer
	 */
	private void pushTelegram(String tgm)
	{
		pushTelegram(tgm, KIND_OTHER);
	}

	/**
	 * @param tgm the command
	 * @param kind what it is, so its answer can be attributed without reading it
	 */
	private void pushTelegram(String tgm, int kind)
	{
		if (tgm != null && !tgm.isEmpty())
		{
			cmdStack.push(tgm);
			cmdKinds.push(Integer.valueOf(kind));
		}
	}
	
	/**
	 * Every request goes through the same gate, also the ones which are built from a
	 * service and a PID, such as the first request of a service or the next live
	 * data item. The base class would send them at once, which is the second chain.
	 *
	 * @param buffer the payload buffer
	 * @param type the service
	 * @param id the PID
	 * @return the length of the buffer
	 */
	@Override
	public synchronized int writeTelegram(char[] buffer, int type, Object id)
	{
		/* His point 1 after b14: while the car is not ready nothing but the
		   supported-PID request goes out, once every two seconds, and the adapter is
		   not reset and no protocol search is started for it. */
		if (!ObdProt.isCarReady() && !notReadyAllows(type, id))
		{
			return buffer.length;
		}
		/* His K5: a request of a group which asks each computer in turn waits until the
		   filter for that computer is in place and the adapter said OK to it. This is
		   the path the pages and the service loop use, so the gate sits here too. */
		if (!filterReadyForGroup())
		{
			return buffer.length;
		}
		char[] command = createTelegram(buffer, type, id);
		// the PID of the request on the line, so a probe can ask the same one
		lastRequestedPid = id instanceof Integer ? ((Integer) id).intValue() : -1;
		// two computers on the bus: a single counted answer could be the other one's
		// His K5: with the filter on one computer only that one is heard, so the
		// counted request is safe; without a filter both computers answer
		answerCount.onComputers(oneComputerHeard() ? 1 : ecuAddresses.size());
		String request = answerCount.apply(String.valueOf(command), type,
			id instanceof Integer ? ((Integer) id).intValue() : 0);
		if (isLineBusy())
		{
			// the line is busy: the request waits its turn and goes out when the
			// line is quiet again
			pushTelegram(request);
			return buffer.length;
		}
		sendTelegram(request.toCharArray());
		return buffer.length;
	}

	/** how often a command went out while another one was still on the line */
	private int doubleSent;

	/** @return how often two commands were on the line at once, which must be never */
	public synchronized int getDoubleSent()
	{
		return doubleSent;
	}

	@Override
	public synchronized void sendTelegram(char[] buffer)
	{
		if (discardingStale)
		{
			// the answer of a lost command may still be on its way: it would be
			// thrown away as stale, and this command's own answer with it. It waits
			// in the queue and goes out when the line is quiet again.
			pushTelegram(String.valueOf(buffer));
			return;
		}
		if (isCommandOutstanding())
		{
			// the one invariant of the whole link: a second command while the first one
			// is unanswered makes the adapter answer STOPPED and the two chains
			// interrupt each other
			doubleSent++;
			log.warning("a second command went out while one was on the line: "
				+ String.valueOf(buffer));
		}
		/* His review after b14: this says whether the 0100 now going out is answered by
		   every computer (no filter on the line) or by the engine alone. */
		String goingOut = String.valueOf(buffer).trim().toUpperCase(java.util.Locale.US);
		if (goingOut.startsWith("0100"))
		{
			masksWithoutFilter = !filterAccepted;
		}
		log.fine(this.toString() + " TX:'" + String.valueOf(buffer) + "'");
		lastCommand = buffer;
		// this command has no answer yet: the flag of the one before it must not
		// let a prompt of its own open the gate for this one. The demo plays its
		// answers from its own thread and is not an adapter on the line, so it
		// keeps the flag it always had.
		if (!runDemo)
		{
			answerMatched = false;
		}
		// the connection this command belongs to, so that its answer is not taken
		// by the connection which follows this one
		commandSession = ObdProt.currentSession();
		super.sendTelegram(buffer);
		if (runDemo)
		{
			// the demo plays the answers itself: there is no adapter which would send
			// a prompt, so nothing may wait for one
			clearOutstandingCommand();
		}
	}
	
	/**
	 * return numeric ID to given response
	 *
	 * @param response clear text response from ELM adapter
	 */
	static RSP_ID getResponseId(String response)
	{
		RSP_ID result = RSP_ID.UNKNOWN;
		// adapters write the same answer with and without spaces: a real ELM327
		// says "BUS INIT: ...ERROR" and "UNABLE TO CONNECT", and the identifiers
		// are written without the spaces, so they are compared without them
		String plain = withoutSpaces(response);
		for (RSP_ID id : RSP_ID.values())
		{
			if (plain.startsWith(withoutSpaces(id.toString())))
			{
				result = id;
				break;
			}
		}
		// return ID
		return (result);
	}

	/** @param text an answer @return the answer without its spaces */
	private static String withoutSpaces(String text)
	{
		if (text == null || text.indexOf(' ') < 0)
		{
			return text == null ? "" : text;
		}
		return text.replace(" ", "");
	}
	
	/**
	 * send ELM adapter to sleep mode
	 */
	public void goToSleep()
	{
		sendCommand(CMD.LOWPOWER, 0);
	}
	
	/**
	 * reset ELM adapter
	 */
	public void reset()
	{
		// a new connection does not inherit the line of the one before it, and
		// neither does a connection which follows a demo run
		ObdProt.resetLinkState();
		// his K5 review, item 6: the answers of the connection before are not this
		// connection's answers
		ObdProt.resetAnswerAddresses();
		filterAddress = 0;
		discardingStale = false;
		discardedAtMs = 0L;
		answerMatched = false;
		stoppedRetries = 0;
		droppedCommands = 0;
		doubleSent = 0;
		adapterRestarted = false;
		adapterRestartAtMs = 0L;
		consecutiveStopped = 0;
		halted = false;
		haltedAtMs = 0L;
		quietProbes = 0;
		needsSetup = false;
		searchRetries = 0;
		/* a new link starts its one setup unpaced */
		carDidNotAnswer = false;
		/* and a new link has to find its computers again */
		detectionAfterWaiting = false;
		detectionComplete = false;
		setupRetries.clear();
		setupCommandGaveUp = false;
		searchRetryAtMs = 0L;
		searchCommand = null;
		waitingForCar = false;
		adaptiveTimingSet = false;
		// reset all learned protocol data
		super.reset();
		// either RESET or INFO command needs to be enabled
		if (CMD.RESET.isEnabled())
		{ sendCommand(CMD.RESET, 0); }
		else
		{ sendCommand(CMD.INFO, 0); }
	}
	
	/**
	 * request addresses of all connected ECUs
	 * (received IDs are evaluated in @ref:handleDataMessage)
	 */
	private void queryEcus()
	{
		// set status to ECU detection
		setStatus(STAT.ECU_DETECT);
		
		// His K5: a new connection starts with no filter of its own
		engineFilterSet = false;
		filterAccepted = false;
		filterRefused = false;
		// his B after b14: and with no sweep of the connection before
		sweepFinished = false;
		sweep.clear();
		sweepAt = 0;
		sweepService = -1;
		groupComputer = 0;
		// clear all identified ECU addresses
		ecuAddresses.clear();
		// clear selected ECU
		selectedEcuAddress = 0;
		// remember to disable headers again
		pushCommand(CMD.SETHEADER, 0);
		// request PIDs (from all devices)
		pushTelegram("0100");
		// enable headers
		pushCommand(CMD.SETHEADER, 1);
		// trigger sending of queued telegrams
		sendQueuedTelegram();
	}
	
	private void initialize()
	{
		// set status to INITIALIZING
		setStatus(STAT.INITIALIZING);
		
		// set to preferred protocol
		pushCommand(CMD.SETPROT, preferredProtocol.ordinal());
		
		// initialize adaptive timing handler
		mAdaptiveTiming.initialize();
		
		// speed up protocol by removing spaces and line feeds from output
		pushCommand(CMD.SETSPACES, 0);
		pushCommand(CMD.SETLINEFEED, 0);
		
		// immediate set echo off
		pushCommand(CMD.ECHO, 0);
	}
	
	/**
	 * Implementation of TelegramListener
	 */
	
	/**
	 * multiline response is pending, for responses w/o a length info
	 */
	private boolean responsePending = false;

	/**
	 * Get buffer as byte array from HEX string
	 *
	 * Parses each hex digit pair independently rather than via
	 * {@code new BigInteger(str, 16).toByteArray()}: BigInteger's
	 * two's-complement byte array silently drops leading zero bytes and
	 * silently prepends an extra 0x00 sign byte whenever the first hex pair's
	 * high bit is set, so its length does not reliably match {@code
	 * buffer.length / 2}. That misalignment previously threw off every index
	 * into the result in {@link #isValidIsoTelegram}.
	 *
	 * @param buffer hex string char buffer
	 * @return byte[] of buffer content, one byte per hex digit pair
	 */
	private byte[] fromHex(char[] buffer)
	{
		int len = buffer.length / 2;
		byte[] result = new byte[len];
		for (int i = 0; i < len; i++)
		{
			result[i] = (byte) Integer.parseInt(new String(buffer, i * 2, 2), 16);
		}
		return result;
	}

	/**
	 * Check if buffer contains a valid ISO telegram
	 * @param buffer Telegram buffer
	 * @return true if buffer contains valid ISO telegram, false otherwise
	 */
	private boolean isValidIsoTelegram(char[] buffer)
	{
		boolean result = false;
		// ISO Header=3bytes, footer=1byte > min 8 hex digits
		if(buffer.length > 8)
		{
			try {
				int i;
				int crc=0;
				byte[] binBuff = fromHex(buffer);
				for (i=0; i<binBuff.length-1; i++)
				{
					// treat each byte as unsigned - checksum is mod 256
					crc += binBuff[i] & 0xFF;
				}
				// check last byte matching accumulated CRC (both unsigned)
				result = ((crc & 0xFF) == (binBuff[i] & 0xFF));
			} catch (Exception e) {
				// Ignore exception - result=false
			}
		}
		return result;
	}

	private String extractIsoContent(char[] buffer)
	{
		/* Extract payload content out of ISO telegram
		 * ISO Tgm.: <TYPE><SENDER><DESTINATION><PayLoad...><CRC> */
		return String.copyValueOf(buffer,6,buffer.length-8);
	}

	/**
	 * handle incoming protocol telegram
	 *
	 * @param buffer - telegram buffer
	 * @return number of listeners notified
	 */
	@Override
	public synchronized int handleTelegram(char[] buffer)
	{
		int result = 0;
		String bufferStr = new String(buffer);
		// the line is not quiet any more, whatever arrived
		noteTelegramReceived();
		log.fine(this.toString() + " RX:'" + bufferStr + "'");

		// empty result
		if (buffer.length == 0)
		{
			return result;
		}
		
		// if ths is echo of last command
		if (lastTxMsg.compareToIgnoreCase(bufferStr) == 0)
		{
			// ignore echoed command
			return result;
		}
		
		// log message reception as answer to last TX message
		log.fine("ELM rx:'" + bufferStr + "' (" + lastTxMsg + ")");

		if (discardingStale)
		{
			// the answer of a command which was taken as lost: its value belongs to no
			// request of ours any more, so it is thrown away and the gate stays shut
			// until the line has been quiet for a second
			log.info("stale answer ignored: '" + bufferStr + "'");
			return result;
		}

		if (getResponseId(bufferStr) == RSP_ID.PROMPT)
		{
			if (!answerMatched)
			{
				// a prompt which follows no answer of ours: it must not open the gate,
				// or every later answer would be one request behind for ever
				log.info("prompt without an answer of ours ignored");
				return result;
			}
			answerMatched = false;
		}
		else if (isAnswerOfAnotherRequest(bufferStr))
		{
			// an answer for a request we are not waiting for any more: it must not be
			// stored under the PID of the request which is on the line now. The log
			// keeps the answer together with the command it was compared to.
			log.info("answer of another request ignored: '" + bufferStr + "' for command '"
				+ (lastCommand == null ? "" : new String(lastCommand).trim()) + "'");
			return result;
		}
		else
		{
			answerMatched = true;
		}

		/*
		 * Yaris Monitor: the adapter's answer about its own protocol is not vehicle
		 * data, and it is answered on its own. It is stored here and the line is
		 * left alone: it must not change the status (a status of connected in the
		 * middle of the setup ends the setup before the ECUs are queried), and it
		 * must not be parsed as a reading. "AUTO,ISO9141-2" is 14 characters long,
		 * which is the length of an ISO multi line answer, so the data path would
		 * read a number out of "AU" and throw.
		 * The prompt which follows it arrives as a telegram of its own and is not
		 * swallowed here: it is what closes the command.
		 */
		if (lastCommand != null && PROTOCOL_QUERY.equalsIgnoreCase(new String(lastCommand).trim())
			&& getResponseId(bufferStr) != RSP_ID.PROMPT)
		{
			String reported = bufferStr.trim();
			if (!reported.isEmpty()
					&& !"OK".equalsIgnoreCase(reported)
					&& !"?".equalsIgnoreCase(reported)
					&& !isOnlyPrompt(reported))
			{
				adapterProtocol = reported;
				// a CAN protocol may take the expected number of answers on a request
				answerCount.onProtocol(reported);
				// the vehicle info parse takes the item count out on CAN only
				ObdProt.setCanProtocol(answerCount.isCan());
				/* His K5: the protocol answer is what says the bus is CAN. With two
				   computers found by the detection, the filter goes to the engine now
				   that the bus is known to be CAN. */
				applyEngineFilter();
				// a benign answer, so that what follows it is treated as it was
				lastRxMsg = "OK";
			}
			return result;
		}
		
		// handle response
		switch (getResponseId(bufferStr))
		{
			case SEARCH:
				setStatus(status != STAT.ECU_DETECT ? STAT.CONNECTING : status);
				// NO break here
			case QMARK:
				if (commandKindOnLine == KIND_FILTER_SET)
				{
					/* His K5: this adapter does not take the filter. It is cleared, the
					   connection goes on the way it does today and the count of one is
					   not used, because both computers answer again. */
					log.info("the adapter refused the filter: it is not used on this connection");
					filterRefused = true;
					engineFilterSet = false;
					filterAccepted = false;
					/* His review point 2: the filter is not tried again on this
					   connection. No computer is named any more, because nothing on the
					   line says which one an answer came from, and a request which was
					   waiting for the filter's OK goes out without it. */
					groupComputer = 0;
					filterAddress = 0;
					groupRequestDue = false;
					// headers off, as b13 had them: the answer is the car's, not a computer's
					pushCommand(CMD.SETHEADER, 0);
					pushCommand(CMD.CLRCANRXFLT, 0);
				}
				// NO break here
			case NODATA:
			case OK:
			case ERROR:
			case NOCONN:
			case NOCONN2:
			case CANERROR:
			case BUSERROR:
			case BUSINIERR:
			case BUSINIERR2:
			case BUSINIERR3:
			case BUSBUSY:
			case FBERROR:
			case DATAERROR:
			case BUFFERFULL:
			case RXERROR:
				// remember this as last received message
				// do NOT respond immediately
				lastRxMsg = bufferStr;
				/* His review of 1383992a, point 7: NO DATA to the freeze frame request is
				   an answer - the car has no frame stored - and the page says so instead
				   of saying that the car did not answer. */
				if ("NO DATA".equalsIgnoreCase(bufferStr.trim())
					&& service == OBD_SVC_FREEZEFRAME)
				{
					ObdProt.noteFreezeFrameAnswer(true);
					/* His review of 1383992a, point 7: the page repeats its 0200 request once
					   a second while the car has no frame, and the ten second rule is what
					   ends it: FreezeFramePageTextTest measures both, so the answer he asked
					   for comes from a run and not from reading the code. */
				}
				if ("OK".equalsIgnoreCase(bufferStr.trim()) && lastCommand != null)
				{
					if (commandKindOnLine == KIND_FILTER_SET)
					{
						// His K5: the adapter said OK, so only one computer is heard now
						// and the counted request may be used
						filterAccepted = true;
						if (groupRequestDue)
						{
							// the request which was waiting for this OK goes out now
							groupRequestDue = false;
							queueTheWaitingRequest();
						}
						else if (masksWithoutFilter && service == OBD_SVC_DATA
							&& !isMaskRequestQueued())
						{
							/* His review after b14: the supported list was built from the
							   answers of every computer on the bus, so the last one won and
							   a car whose engine answers first lost its own list. With the
							   filter on, the engine answers alone, so the list is asked
							   again. On a normal connection it is already queued and
							   nothing is asked twice. */
							pushTelegram("0100");
						}
					}
					else if (commandKindOnLine == KIND_FILTER_CLEAR)
					{
						filterAccepted = false;
					}
				}
				break;

			case STOPPED:
				// remember this as last received message
				lastRxMsg = bufferStr;
				// the adapter stopped a command which was on the line, so the line
				// is free again
				clearOutstandingCommand();
				consecutiveStopped++;
				if (consecutiveStopped >= MAX_CONSECUTIVE_STOPPED)
				{
					// the adapter is working on something of its own and answers
					// STOPPED to every character: one more character keeps it doing
					// that, so nothing is sent until the line is quiet (see tick)
					haltLine(ObdProt.now(), consecutiveStopped
						+ " STOPPED answers in a row");
					break;
				}
				if (stoppedRetries < MAX_STOPPED_RETRIES)
				{
					// the same command once more, a bounded number of times: putting
					// it back without a limit is what kept two chains alive for ever.
					// It is only queued here: the prompt which follows the STOPPED
					// answer is what puts it on the line, so one command stays one
					// command even then.
					stoppedRetries++;
					pushTelegram(String.valueOf(lastCommand));
				}
				break;

			case MODEL:
				if (isOwnResetCommand())
				{
					// the answer to our own reset: the adapter starts its setup
					initialize();
					break;
				}
				// The adapter printed its start text without being asked, so it
				// restarted by itself: the engine was cranked and the battery voltage
				// dropped. It has lost echo, headers, spaces and the protocol, and the
				// prompt which follows this line closes no command of ours. Letting it
				// close one is what sent ATE0 while the adapter was still working on
				// the request before it, and from there the app was one answer ahead
				// of the adapter for ever. The queue is dropped here; one full setup
				// starts from the trip service once the line has been quiet a second.
				stoppedRetries = 0;
				answerMatched = false;
				lastRxMsg = bufferStr;
				adapterRestartAtMs = ObdProt.now();
				adapterRestarted = true;
				haltLine(ObdProt.now(), "the adapter restarted by itself");
				log.warning("the adapter printed its start text by itself: it restarted");
				break;
			
			// received a PROMPT, what was the last response?
			case PROMPT:
				// the adapter is ready for the next command
				notePromptReceived();
				if (getResponseId(lastRxMsg) != RSP_ID.STOPPED)
				{
					// a command which was answered is a fresh start for the counts
					stoppedRetries = 0;
					consecutiveStopped = 0;
					quietProbes = 0;
				}
				// check for last received message
				switch (getResponseId(lastRxMsg))
				{
					case NOCONN:
					case NOCONN2:
					case CANERROR:
					case BUSERROR:
					case BUSINIERR:
					case BUSINIERR2:
					case BUSINIERR3:
					case BUSBUSY:
					case FBERROR:
						// Initialize adaptive timing, once per connection: it was asked
						// for again on every failed search, so a car which was off for a
						// minute collected one ATAT0 for each of them
						if (!adaptiveTimingSet)
						{
							adaptiveTimingSet = true;
							mAdaptiveTiming.initialize();
						}
						if (isSetupPhase() || carDidNotAnswer)
						{
							/* a car which has not answered on this connection keeps the setup
							   waiting, whether the status is still one of the setup's or not:
							   turning it into DISCONNECTED lost the car when it came back */
							// the ignition is off, or the car is not answering yet. This is
							// normal use: the setup is not over, it is still waiting, and
							// the step it is in stays where it is, so the answer which
							// comes when the car is switched on is read as the answer to
							// the search. Turning the step into CONNECTING made that
							// answer take the data path, which set CONNECTED: the ECU was
							// never found and live data never started.
							waitingForCar = true;
							scheduleSearchRetry();
							break;
						}
						setStatus(STAT.DISCONNECTED);
						/* his rule for a car which never answered: the re-queued search and the
						   protocol which goes with it are a request to the car like any other,
						   so they are created at the same pace and not around it */
						if (carRequestAllowed(ObdProt.now()))
						{
							// re-queue last command
							pushTelegram(String.valueOf(lastCommand));
							// queue setting to preferred protocol
							pushCommand(CMD.SETPROT, preferredProtocol.ordinal());
						}
						// immediately close current protocol
						sendCommand(CMD.PROTOCLOSE, 0);
						break;
					
					case DATAERROR:
						setStatus(STAT.DATAERROR);
						sendCommand(CMD.WARMSTART, 0);
						break;
					
					case BUFFERFULL:
					case RXERROR:
						setStatus(STAT.RXERROR);
						sendCommand(CMD.WARMSTART, 0);
						break;
					
					case ERROR:
						setStatus(STAT.ERROR);
						sendCommand(CMD.WARMSTART, 0);
						break;

					case NODATA:
						// A NO DATA of a counted request is not the end of the count: on
						// trial the same PID is asked again without it, and once the count
						// has worked one NO DATA changes nothing. Only a normal request
						// which answers, or a "?", drops it.
						if (probePending)
						{
							// the same PID answered nothing without the count as well: it
							// has no data at all, and the count is untouched
							probePending = false;
							answerCount.onProbeAnswer(false);
						}
						else if (answerCount.onNoData(outstandingRequest())
							== AnswerCount.Verdict.PROBE)
						{
							// the same PID, this time without the count: the telegram is
							// built now, before the next request moves the PID on
							probePending = true;
							probeTelegram = lastRequestedPid < 0 ? null
								: String.valueOf(createTelegram(emptyBuffer, service,
									Integer.valueOf(lastRequestedPid)));
						}
						if (isSetupPhase() && isSearchOnTheLine())
						{
							// no car answered the search: the same waiting as above
							waitingForCar = true;
							scheduleSearchRetry();
							break;
						}
						// a request the car has no value for is not a dead link: the
						// adapter is set up and answering, so the status stays where it
						// is. One unsupported PID used to turn the whole page to "No
						// data" while the other readings were still coming.
						// inside the setup the status stays where it is: a car which
						// has no PIDs above 0x20 answers NO DATA to 0120, and turning
						// the step into NODATA there lost the ECU detection for ever
						if (!isSetupPhase() && status != STAT.CONNECTED
							&& status != STAT.ECU_DETECTED)
						{
							setStatus(STAT.NODATA);
						}
						// re-queue next data item
						if (service != OBD_SVC_NONE)
						{
							queueNextRequest();
						}
						if (probePending && probeTelegram != null)
						{
							// the probe goes out before the request which was queued after it
							pushTelegram(probeTelegram);
						}
						// increase OBD timeout since we may expect answers too fast
						mAdaptiveTiming.adapt(true);
						/* his point 2 after b14: on CAN, once this connection has given
						   a good answer, one NO DATA inside a page sweep is that
						   computer's missing value, not a reason to search the
						   protocol again - the search makes the page slow. The K-line
						   is not touched: the Yaris keeps its ATSP0 as it was. */
						if (!(ObdProt.isCanProtocol() && status == STAT.CONNECTED
							&& perComputerService())
							&& (ObdProt.isCarReady()
								|| ObdProt.readiness().recoveryAsInB13(ObdProt.now())))
						{
							/* the protocol is set again only while the car answers: a car
							   which is not ready does not need a protocol search, and his
							   battery rule counts the commands of the waiting */
							pushCommand(CMD.SETPROT, preferredProtocol.ordinal());
						}
						// NO break here since reaction is only quqeued
					
					case MODEL:
					case SEARCH:
					case STOPPED:
						// was already handled before prompt
					case QMARK:
						// Only a real "?" is the adapter refusing the count. STOPPED means
						// the adapter was interrupted, MODEL and SEARCH that it is still
						// busy: none of them says the car does not know the count, so none
						// of them may drop it.
						if (getResponseId(lastRxMsg) == RSP_ID.QMARK)
						{
							answerCount.onAnswer(false, outstandingRequest());
						}
						// last command stays ignored
					
					case OK:
					default:
						// if there is a pending data response, handle it now ...
						if (responsePending)
						{
							result = handleDataMessage(lastRxMsg);
							if (probePending)
							{
								// the same PID answered without the count: the count really
								// loses answers on this car
								probePending = false;
								answerCount.onProbeAnswer(true);
							}
							// a counted request answered as it should: it stays in use
							answerCount.onAnswer(true, outstandingRequest());
						}
						
						// queued commands will be sent first
						if (!cmdStack.isEmpty())
						{
							sendQueuedTelegram();
						}
						else
						{
							// all queued commands are sent -> we are done initializing
							if (status == STAT.INITIALIZING)
							{
								// set status to initialized
								setStatus(STAT.INITIALIZED);
								/* his point 8: the custom commands go on the queue the
								   same way as every other command, so the kinds stay in
								   step with the queue; the list is kept reversed and the
								   queue is a stack, so they come out in the order set */
								for (String custom : customInitCommands)
								{
									pushTelegram(custom);
								}
								// initiate query of connected ECUs
								queryEcus();
								break;
							}
							
							// all queued commands are sent -> we are done detecting ECUs
							boolean doneDetecting = status == STAT.ECU_DETECT;
							setStatus(doneDetecting ? STAT.ECU_DETECTED : status);
							if (doneDetecting)
							{
								// two computers: only the engine is heard from now on
								applyEngineFilter();
							}
							
							switch (service)
							{
								case OBD_SVC_VEH_INFO:
									// if all pid's have been read once ...
									if (pidsWrapped)
									{
										// His K5: two computers - the same questions go to
										// the next one before the loop ends
										if (!advanceToNextComputer())
										{
											// His K8 follow-up: every computer has now been
											// asked everything once, so the page is done and
											// the live data may come back
											pageValuesRead = true;
											// ... terminate service loop
											break;
										}
									}
									// no break here: the vehicle info asks its PIDs like
									// the live data does. Nothing may be inserted between
									// these two cases - his review of 1383992a found the
									// codes block there, which ended the vehicle info page
									// after one request.
								case OBD_SVC_DATA:
								case OBD_SVC_FREEZEFRAME:
								{
									if (service == OBD_SVC_FREEZEFRAME && pidsWrapped)
									{
										// His K8 follow-up: the frame's values have all been
										// asked once, so this page is done as well
										pageValuesRead = true;
									}

									if (detectionAfterWaiting)
									{
										/* his review of 7428e4e4: the detection takes the
										   place of the next live request, once */
										detectionAfterWaiting = false;
										queryEcus();
										sendQueuedTelegram();
										break;
									}
									// otherwise the next PID will be requested
									writeTelegram(emptyBuffer, service, getNextSupportedPid());
									// reduce OBD timeout towards minimum limit
									mAdaptiveTiming.adapt(false);
								}
								break;
								case OBD_SVC_READ_CODES:
								case OBD_SVC_PENDINGCODES:
								case OBD_SVC_PERMACODES:
								{
									/* His K5 review, item 10: the codes of this computer
									   are in, so the same questions go to the next one
									   before the page is done. Without this the codes of
									   the second computer were never asked at all. */
									if (advanceToNextComputer())
									{
										/* His review of 1383992a, point 5: the second
										   computer was asked only 03, because only the
										   first computer's three requests were queued
										   when the page opened. Its three requests wait
										   for the filter of that computer and then go out
										   together, stored, pending and permanent. */
										writeTelegram(emptyBuffer, service, 0);
										break;
									}
									pageValuesRead = true;
								}
								break;
								
								case OBD_SVC_NONE:
								default:
									// do nothing
							}
						}
				}
				break;
			
			// handle data response
			default:
				// his K5 review, item 6: the answer is stored under the computer it
				// came from, which is the one the filter lets through
				/* His K5 review, item 6: with a filter set, the answer is the computer
				   the filter lets through. Without one, the address stays the parser's
				   own: an answer which carries its header says which computer sent it,
				   and guessing from a single detected computer filed the transmission's
				   answers under the engine and broke the fingerprint. */
				String heardFrom = addressText(filterAddress);
				if (heardFrom != null)
				{
					ObdProt.setAnswerAddress(heardFrom);
				}
				// the car answered: nothing is waiting for a retry any more
				searchRetryAtMs = 0L;
				searchCommand = null;
				if (!runDemo && commandSession != ObdProt.currentSession())
				{
					// the connection the request went out in has ended while this
					// answer was on its way: it belongs to no request of this one
					log.info("answer of an earlier connection ignored: '" + bufferStr + "'");
					return result;
				}
				if (!runDemo && lastCommand != null && new String(lastCommand).trim()
					.toUpperCase(java.util.Locale.US).startsWith(CMD.CMD_HEADER))
				{
					// the adapter's own answer, whatever it says: it is not a reading,
					// it does not say that the car is connected, and its text must
					// never be parsed as vehicle data
					log.info("adapter text ignored: '" + bufferStr + "' for "
						+ new String(lastCommand).trim());
					// and it is no answer of ours: a prompt which follows it must not
					// open the gate of the command which is really on the line
					answerMatched = false;
					return result;
				}
				if (bufferStr.indexOf(' ') >= 0 && !CanFrames.hasHeader(bufferStr))
				{
					/* His K5 follow-up: an adapter which ignores the command to drop the
					   spaces writes them between the bytes, and the ISO and K-line
					   handling below reads them as data - a spaced K-line answer threw
					   NumberFormatException while its address was read. They are taken
					   out here, so the form with spaces goes through exactly the same
					   path as the form without. */
					bufferStr = withoutSpaces(bufferStr);
					buffer = bufferStr.toCharArray();
				}
				// if we are still initializing check for address entries
				switch (status)
				{
					case ECU_DETECT:
					{
						if (CanFrames.hasHeader(bufferStr))
						{
							/* His K5: a CAN answer carries its address as a word of its
							   own, three hex digits on 11 bit and eight on 29 bit, and
							   then the frame length. Read by the ISO rules below, the
							   second computer's line was taken for an ISO address ("41"
							   out of "7E9 06 41 00 ..."), so a two computer car ended
							   up with a made up address and the filter could not be set
							   to a real computer. */
							String address = CanFrames.address(bufferStr);
							String payload = CanFrames.payloadHex(bufferStr);
							waitingForCar = false;
							SupportedPids.setLastAddress(address);
							log.fine(String.format("Found CAN ECU address: 0x%s", address));
							ecuAddresses.add(Integer.valueOf(address, 16));
							lastRxMsg = payload;
							return handleDataMessage(payload);
						}
						// start of 0100 response is end of address
						int adrEnd = bufferStr.indexOf("41");
						// if not a service response, check for possible NRC
						if(adrEnd < 0)
						{
							adrEnd = bufferStr.indexOf("7F01");
						}
						int adrStart = bufferStr.lastIndexOf(".") + 1;
						int dataEnd = bufferStr.length();

						if (adrEnd > adrStart)
						{
							int adrLen = adrEnd - adrStart;
							if ((adrLen % 2) != 0)
							{
								/*
								 * odd address length
								 * -> CAN address length = 3 digits + 2 digits frame type
								 */
								adrLen = 3;
							}
							else
							{
								if (adrLen == 6)
								{
									/*
									 * 6 char (3 byte) prefix -> ISO9141 address <FF><RR><SS>
									 *     FF - Frame type
									 *     RR - receiver address
									 *     SS - sender address
									 */
									adrLen = 2;
									adrStart = adrEnd - adrLen;
									// subtract ISO checksum from payload
									dataEnd -= 2;
								}
								else if (adrLen == 10)
								{
									/*
									 * 29 bit CAN address
									 * <CP><AABBCC><FT>
									 *     CP = CAN priority (5 relevant bits)
									 *     AABBCC = Address (24 Bit)
									 *     FT = Frame type
									 * -> CAN address length = 32 bits / 8 digits <CP><AABBCC>
									 */
									adrLen = 8;
									adrStart = 0;
								}
							}
							// the car is there: it is not being waited for any more
							waitingForCar = false;
							// extract address
							String address = bufferStr.substring(adrStart, adrStart + adrLen);
							// the computer which answered the detection, and the only one
							// whose answers the fingerprint uses: its address without the
							// frame length byte
							SupportedPids.setLastAddress(address);
							
							log.fine(String.format("Found ECU address: 0x%s", address));
							// and add to list of addresses
							ecuAddresses.add(Integer.valueOf(address, 16));

							// extract / process payload data
							bufferStr = bufferStr.substring(adrEnd, dataEnd);
						}
						// the answer which is on the line now, not the failed search
						// before it: the prompt which follows this one line is judged by
						// the last answer, and while it still said "UNABLE TO CONNECT"
						// the prompt of the search answer asked the search again, so the
						// ECU was found and then the setup waited for the car for ever.
						// It is set here, for this one-line answer only: the multiline
						// assembly below keeps its own accumulator in the same field.
						lastRxMsg = bufferStr;
						return handleDataMessage(bufferStr);
					}
				}
				
				// we are connected ...
				setStatus(STAT.CONNECTED);

				if( isValidIsoTelegram(buffer) )
					// extract ISO content
					bufferStr = extractIsoContent(buffer);

				// ELM clone verbose message (starting with '+')
				if(buffer[0] == '+')
				{
					// ignore message
					return (result);
				}
				
				// is this a length identifier?
				if (buffer[0] == '0' && buffer.length == 3)
				{
					// then remember the length to be expected
					charsExpected = Integer.valueOf(bufferStr, 16) * 2;
					lastRxMsg = "";
					return (result);
				}
				
				// is this a multi-line response
				int idx = bufferStr.indexOf(':');

				// .. or a ISO multi line response with format SVC PID MSGID DATA...
				if((idx < 0) && (buffer.length == 14))
				{
					final int[] dfcServices = {OBD_SVC_READ_CODES, OBD_SVC_PENDINGCODES, OBD_SVC_PERMACODES};
					int msgService = Integer.valueOf(bufferStr.substring(0, 2), 0x10) & ~0x40;
					// If response to current service and no DFC response ...
					if(msgService == getService()
					   && Arrays.binarySearch(dfcServices, msgService) < 0)
					{
						// Use header on 1st response, cut from continuation messages
						int msgId = Integer.valueOf(bufferStr.substring(4,6),0x10);
						if(msgId <= 1)
						{
							// 1st response line
							idx = 0;
							lastMsgId = msgId;
						}
						else if (msgId == (lastMsgId + 1))
						{
							// continuation line
							idx = 5;
							lastMsgId = msgId;
						}
						else
						{
							// NOT a ISO multi line message
							idx = -1;
							// cut additional (padding) byte
							bufferStr = bufferStr.substring(0,buffer.length-2);
						}
					}
				}

				if (idx >= 0)
				{
					if(idx == 0)
					{
						// initial ISO multiline message
						lastRxMsg = bufferStr;
						charsExpected = 0;
					}
					else if (buffer[0] == '0')
					{
						// first line of a multiline message
						lastRxMsg = bufferStr.substring(idx + 1);
					}
					else
					{
						// continuation lines
						// concat response without line counter
						lastRxMsg += bufferStr.substring(idx + 1);
					}

					/* no length known, set marker for pending response
					   response will be finished on reception of prompt */
					responsePending = (charsExpected == 0);
				}
				else
				{
					// otherwise use this as last received message
					lastRxMsg = bufferStr;
					charsExpected = 0;
					responsePending = false;
				}
				

				// if we haven't received complete result yet, then wait for the rest
				if (lastRxMsg.length() < charsExpected)
				{
					return (result);
				}
				
				// Trim a multiline response to expected length (cut off padding)
				if((charsExpected > 0) && (lastRxMsg.length() > charsExpected))
				{
					lastRxMsg = lastRxMsg.substring(0, charsExpected);
				}
				
				// if response is finished, handle it
				if (!responsePending)
				{
					result = handleDataMessage(lastRxMsg);
				}
		}
		return (result);
	}
	
	/**
	 * forward data message for further handling
	 *
	 * @param lastRxMsg received message to be forwarded
	 * @return number of bytes processed
	 */
	private int handleDataMessage(String lastRxMsg)
	{
		int result = 0;

		/* the car answered, so the next setup after a lost link starts unpaced again */
		boolean answeredAfterWaiting = carDidNotAnswer
			|| ObdProt.readiness().isRefused();
		carDidNotAnswer = false;
		/* his point 4 after the push: a car which did not answer when the link came up was
		   never detected. The first good answer after that waiting asks for the detection
		   once - the tick runs it, so nothing is queued in the middle of an answer - and a
		   stall while driving is not this, because the computers are known by then. */
		/* only a positive answer is a car which is there: a refusal (7F 01 22) is an
		   answer too, and detecting on it put a storm of ATH1 and ATH0 on the adapter */
		boolean positiveAnswer = lastRxMsg != null
			&& lastRxMsg.replaceAll("\\s+", "").startsWith("41");
		/* his review of 7428e4e4: a positive answer while the detection runs completes it.
		   ecuAddresses is not the test - it is always empty on the K-line and never empty
		   after refusals - and a link which detected nothing has to detect once more when
		   the car finally answers. */
		if (positiveAnswer && status == STAT.ECU_DETECT)
		{
			detectionComplete = true;
			detectionAfterWaiting = false;
		}
		if (answeredAfterWaiting && positiveAnswer && !detectionComplete
			&& !isSetupPhase())
		{
			detectionAfterWaiting = true;
		}

		/* His K5 review, item 10: every answer is stored under the computer it came
		   from, whichever branch of the answer path it takes - the fault codes, the
		   vehicle info and the live data all pass through here. The address is the
		   one the filter lets through, as item 6 settled. */
		String heardFrom = addressText(filterAddress);
		if (heardFrom != null)
		{
			ObdProt.setAnswerAddress(heardFrom);
		}

		// otherwise process response
		switch (service)
		{
			case OBD_SVC_CAN_MONITOR:
				result = canProt.handleTelegram(lastRxMsg.toCharArray());
				break;
			
			default:
				// Let the OBD protocol handle the telegram
				result = super.handleTelegram(lastRxMsg.toCharArray());
		}
		return result;
	}
	
	// switch to exit the demo thread
	public static volatile boolean runDemo;
	
	/**
	 * run threaded loop to simulate incoming telegrams
	 */
	public void run()
	{
		int value = 0;
		Integer pid;
		// The starter takes the flag and the ownership before this thread exists, so
		// a stop which came in between ends the run here instead of being undone by
		// this first line. A thread which was not given the ownership plays nothing.
		if (!runDemo || demoOwner != Thread.currentThread())
		{
			log.info("ELM DEMO thread started after its run was stopped");
			return;
		}
		long demoStart = System.currentTimeMillis();
		
		log.info("ELM DEMO thread started");
		while (runDemo)
		{
			try
			{
				demoTelegram(RSP_ID.MODEL.toString().toCharArray());
				// test case for issue AndrOBD/#61
				demoTelegram("+CONNECTING<<94:65:2D:9E:DF:B5".toCharArray());
				
				setStatus(STAT.ECU_DETECT);
				demoTelegram("SEARCHING...".toCharArray());
				demoTelegram("7EA074100000000".toCharArray());
				demoTelegram("486B104100BF9FA8919B".toCharArray());
				demoTelegram("...486B104100BF9FA8919B".toCharArray());
				demoTelegram("7E8064100000000".toCharArray());
				demoTelegram("7E9074100000000".toCharArray());
				demoTelegram("7EA074100000000".toCharArray());
				// test case for issue AndrOBD/#60
				demoTelegram("18DAF110064100BE3EB811".toCharArray());
				setStatus(STAT.ECU_DETECTED);

				/* Yaris Monitor: which service this loop has already answered for,
				   and whether the supported PIDs were reported for it */
				int servedService = OBD_SVC_NONE;
				boolean supportedReported = false;

				while (runDemo)
				{
					if (service != servedService)
					{
						servedService = service;
						supportedReported = false;
					}
					/* The app asks the car which PIDs it supports only when the service
					   changes, and a service which is already 01 is not changed again.
					   The demo therefore reports its own list every time it enters live
					   data, and once when live data starts, so the list the app keeps is
					   the list the demo can answer. */
					if (service == OBD_SVC_DATA && !supportedReported)
					{
						supportedReported = true;
						for (String answer : DemoSupportedPids.responses(OBD_SVC_DATA))
						{
							demoTelegram(answer.toCharArray());
						}
					}

					switch (service)
					{
						// read any kinds of trouble codes
						case OBD_SVC_READ_CODES:
						case OBD_SVC_PENDINGCODES:
						case OBD_SVC_PERMACODES:
							// simulate 12 TCs set as multy line response
							// number of codes = 12 + MIL ON
							demoTelegram("41018C000000".toCharArray());
							// send codes as multy line response
							demoTelegram("014".toCharArray());
							demoTelegram("0:438920B920BD".toCharArray());
							demoTelegram("1:C002242A246E02".toCharArray());
							demoTelegram("2:36010101162453".toCharArray());

							// simulate 12 TCs set as subsequent single line responses
							// send codes as subsequent single line responses
							demoTelegram("478420BA20BC".toCharArray());
							demoTelegram("4784C004242B".toCharArray());

							// test pattern from AndrOBD/#78
							// 4 DFCs, 10 byte multiline response , padded
							demoTelegram("00A".toCharArray());
							demoTelegram("0:4A8401180122".toCharArray());
							demoTelegram("1:02232610000000".toCharArray());

							Thread.sleep(500);
							break;
						
						// otherwise send data ...
						case OBD_SVC_DATA:
						case OBD_SVC_FREEZEFRAME:
							pid = getNextSupportedPid();
							if (pid != 0)
							{
								value++;
								value &= 0xFF;
								int[] bytes;
								if (service == OBD_SVC_DATA)
								{
									// live data plays a normal drive, so the pages can be judged
									bytes = DemoDrive.payload(pid.intValue(),
										System.currentTimeMillis() - demoStart);
								}
								else
								{
									bytes = new int[]{value, value, value, value};
								}
								// format new data message and handle it as new reception
								demoTelegram(String.format(
									service == OBD_SVC_DATA ? "4%X%02X%02X%02X%02X%02X"
									                        : "4%X%02X00%02X%02X%02X%02X",
									service, pid, bytes[0], bytes[1], bytes[2], bytes[3]).toCharArray());
							}
							else
							{
								// simulate "ALL PIDs supported"
								int i;
								for (i = 0; i < 0xE0; i += 0x20)
								{
									demoTelegram(String.format(
										service == OBD_SVC_DATA ? "4%X%02XFFFFFFFF"
										                        : "4%X%02X00FFFFFFFF", service, i)
										               .toCharArray());
								}
								demoTelegram(String.format(
									service == OBD_SVC_DATA ? "4%X%02XFFFFFFFE"
									                        : "4%X%02X00FFFFFFFE", service, i)
									               .toCharArray());
							}
							break;
						
						case OBD_SVC_VEH_INFO:
							pid = getNextSupportedPid();
							if (pid == 0)
							{
								// simulate "ALL pids supported"
								demoTelegram("490054000000".toCharArray());
							}
							
							// send VIN "0123456789ABCDEFG"
							demoTelegram("014".toCharArray());
							demoTelegram("1:49020130313233".toCharArray());
							demoTelegram("2:343536373839".toCharArray());
							demoTelegram("3:41424344454647".toCharArray());
							
							// send 2 CAL-IDs "GSPA..." without length id
							demoTelegram("0:490402475350".toCharArray());
							demoTelegram("1:412D3132333435".toCharArray());
							demoTelegram("2:363738393030".toCharArray());
							demoTelegram("3:30313233".toCharArray());
							demoTelegram("4:343536373839".toCharArray());
							demoTelegram("5:414243444546".toCharArray());
							
							// CAL-ID 01234567
							demoTelegram("490601234567".toCharArray());
							break;
						
						case OBD_SVC_CTRL_MODE:
							demoTelegram("4800C0000000".toCharArray());
							break;

						case OBD_SVC_NONE:
							// just keep quiet until soneone requests something
							break;
						
						default:
							// respond "service not supported"
							demoTelegram(String.format("7F%02X11", service).toCharArray());
							Thread.sleep(500);
							break;
						
					}
					Thread.sleep(50);
				}
			}
			catch (Exception ex)
			{
				log.severe(ex.getLocalizedMessage());
			}
		}
		log.info("ELM DEMO thread finished");
	}

	/**
	 * A demo answer. The demo thread plays a whole sequence of answers, and demo
	 * mode can be switched off in the middle of it: an answer played after that
	 * must not reach the protocol any more, or it would set the live data flag of
	 * the connection which comes next.
	 *
	 * @param line the answer the demo plays
	 */
	/** the thread which is allowed to play demo answers, or null when none is */
	public static volatile Thread demoOwner;

	private void demoTelegram(char[] line)
	{
		// A demo answer belongs to the demo run which started it. Once demo mode is
		// stopped the run is over, even if this thread is still inside its sequence:
		// its answers must not reach the protocol any more, or they would set the
		// live data flag of the connection which comes next.
		if (!runDemo || Thread.currentThread() != demoOwner)
		{
			return;
		}
		handleTelegram(line);
	}

	
	/**
	 * set custom initialisation commands
	 *
	 * @param commands custom initialisation commands
	 */
	public void setCustomInitCommands(String[] commands)
	{
		List<String> cmds = Arrays.asList(commands);
		// reverse list, since all commands are pushed rather than queued
		Collections.reverse(cmds);
		// clear list
		customInitCommands.clear();
		// add all entries
		customInitCommands.addAll(cmds);
	}
	
	/**
	 * Setter for property service.
	 *
	 * @param service    New value of property service.
	 * @param clearLists clear data list for this service
	 */
	@Override
	public void setService(int service, boolean clearLists)
	{
		// log the change in service
		if (service != this.service)
		{
			if (service == OBD_SVC_DATA)
			{
				/* his battery rule: the silence of the car is counted from the moment the
				   live data starts, not from the first tick of the connection, or a car
				   which answers at once would still be taken as silent */
				protocolStartMs = ObdProt.now();
			}
			if (this.service == OBD_SVC_FREEZEFRAME && service != OBD_SVC_FREEZEFRAME
				&& freezeFrameCopy == null)
			{
				/* his review of 0d802bba, point 1: the page's copy is taken here, before
				   anything of the new service is sent and before the page's progress is
				   reset, so the live answers of the new service can never be in it. It is
				   taken once per look: the page repeats its request while it waits, and
				   the service leaves the freeze frames again each time, but the copy he
				   sees belongs to the look which started when the page was opened, and
				   only a new look clears it */
				freezeFrameCopy = FreezeFrameCopy.take(ObdProt.PidPvs,
					ObdProt.isFreezeFrameAnswered());
			}
			log.info("OBD Service: " + this.service + "->" + service);
			boolean leftAPage = perComputerService();
			this.service = service;
			// his K8 follow-up: a new page starts from nothing
			pageValuesRead = false;
			if (perComputerService())
			{
				// his point after b14: a new opening asks every computer again, so no
				// computer keeps the answer, or the silence, of the opening before
				pageComputersAsked.clear();
			}
			// his K5 review, item 5: the filter goes back to the engine before the
			// live data starts, also when the page is left early
			if (leftAPage && (service == OBD_SVC_DATA || service == OBD_SVC_NONE))
			{
				returnTheFilterToTheEngine();
			}
			
			// send corresponding command(s)
			switch (service)
			{
				case OBD_SVC_CAN_MONITOR:
					sendCommand(CMD.CANMONITOR, 0);
					break;
				
				default:
					super.setService(service, clearLists);
			}
		}
	}
	
	/**
	 * set OBD service - compatibility function
	 *
	 * @param service New value of property service.
	 */
	public void setService(int service)
	{
		setService(service, true);
	}
	
	/**
	 * Holds value of property status.
	 */
	private STAT status = STAT.UNDEFINED;
	
	/**
	 * Getter for property status.
	 *
	 * @return Value of property status.
	 */
	/** @return the last command which went out, for the stall log */
	public synchronized String lastCommandText()
	{
		return lastCommand == null ? "" : new String(lastCommand).trim();
	}

	/** @return the last answer which came back, for the stall log */
	public synchronized String lastAnswerText()
	{
		return lastRxMsg == null ? "" : lastRxMsg.trim();
	}

	public STAT getStatus()
	{
		return this.status;
	}
	
	/**
	 * Setter for property status.
	 *
	 * @param status New value of property status.
	 */
    void setStatus(STAT status)
	{
		STAT oldStatus = this.status;
		this.status = status;
		if (status != oldStatus)
		{
			log.info("Status change: " + oldStatus + "->" + status);
			// the setup is behind us: its retries are done with
			if (status == STAT.ECU_DETECTED)
			{
				setupRetries.clear();
				firePropertyChange(
					new PropertyChangeEvent(this, PROP_ECU_ADDRESS, null, ecuAddresses));
			}
			
			// now fire regular status change
			firePropertyChange(new PropertyChangeEvent(this, PROP_STATUS, oldStatus, status));
		}
	}
}
