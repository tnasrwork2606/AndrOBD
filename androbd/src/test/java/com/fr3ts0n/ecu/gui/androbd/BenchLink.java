package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.prot.TelegramWriter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * An ELM327 on the bench with a clock of its own, answering four times a second.
 * <p>
 * The protocol takes its time from {@link ObdProt#setClock}, so a stall can be
 * measured in a few milliseconds of test time instead of minutes, and the same
 * run is repeatable: the whole class runs in one normal Gradle run, in seconds.
 * <p>
 * The adapter can lose an answer with its prompt, lose only the prompt, deliver
 * either of them late, keep saying SEARCHING..., answer STOPPED for ever, and
 * take a slow bus start. Everything the test asserts is measured here: how many
 * commands were on the line at once, which answers the protocol accepted, and
 * which values it stored under which PID.
 */
final class BenchLink implements TelegramWriter
{
	/** four answers per second, his link */
	static final long STEP_MS = 250L;

	/** how far the clock moves in one step; a test which measures ages lowers it */
	private long stepMs = STEP_MS;

	/**
	 * His question 4a: with the clock stepping a quarter second at a time, the bench
	 * itself decides that no more than four requests a second can go out, so an age
	 * measured that way says nothing about the app. A test which measures ages steps
	 * finer, and the adapter's own answer rate is then the only limit.
	 *
	 * @param ms how far the clock moves in one step
	 */
	void setStepMs(long ms)
	{
		stepMs = ms > 0L ? ms : STEP_MS;
	}

	private final ElmProt prot;
	private final ObdProt.Clock clock;
	private final Deque<Sent> waiting = new ArrayDeque<Sent>();
	private final List<String> log = new ArrayList<String>();
	private final List<Long> logAt = new ArrayList<Long>();

	private int mostOutstanding;
	private int liveAnswers;
	private int lostAnswers;
	private int lostPrompts;

	/** lose the answer and its prompt this many times */
	private int dropAnswerAndPrompt;
	/** lose only the prompt this many times */
	private int dropPromptOnly;
	/** deliver the answer this much after the command instead of one step */
	private long answerDelayMs = STEP_MS;
	/** deliver the prompt this much after its answer */
	private long promptDelayMs;
	/** answer every command with STOPPED */
	private boolean stopped;
	/** the adapter puts the ECU address in front of the answers, as it does with ATH1 */
	private boolean modelHeaders;
	/** the app asked for headers */
	private boolean headersOn;

	/** commands which are answered with NO DATA, as a car without those PIDs does */
	private final java.util.Set<String> noData = new java.util.HashSet<String>();

	/** commands the car leaves unanswered, without even a prompt */
	private final java.util.Set<String> noReply = new java.util.HashSet<String>();

	/** answers this bench gives to named commands, as the car really answers them */
	private final java.util.Map<String, String> answers =
		new java.util.HashMap<String, String>();

	/**
	 * @param command the request, for example "0900"
	 * @param reply the answer the car gives to it
	 */
	void answerFor(String command, String reply)
	{
		answers.put(command.toUpperCase(Locale.US), reply);
	}

	/** answers served in the order the computers are asked, for an adapter without a filter */
	private final java.util.Map<String, java.util.List<String>> inOrder =
		new java.util.HashMap<String, java.util.List<String>>();

	/**
	 * His K5 review: an adapter which refuses the filter cannot tell the computers
	 * apart, so the bench answers in the order the app asks them.
	 *
	 * @param command the request, for example "03"
	 * @param replies the answers, first the engine's
	 */
	void answerInOrder(String command, String... replies)
	{
		inOrder.put(command.toUpperCase(Locale.US),
			new java.util.ArrayList<String>(java.util.Arrays.asList(replies)));
	}

	/** answers which belong to one computer of the bus, keyed by its address */
	private final java.util.Map<String, String> computerAnswers =
		new java.util.HashMap<String, String>();

	/**
	 * His K5 review, item 4: the two computers of the bus answer differently, so a
	 * test can tell whether the second one is asked its own questions.
	 *
	 * @param address the computer which answers, 0 for any
	 * @param command the request, for example "0900"
	 * @param reply the answer that computer gives
	 */
	void answerForComputer(int address, String command, String reply)
	{
		computerAnswers.put(Integer.toHexString(address).toUpperCase(Locale.US) + ":"
			+ command.toUpperCase(Locale.US), reply);
	}

	/** commands which are answered with "?" */
	private final java.util.Set<String> question = new java.util.HashSet<String>();

	/** @param commands the commands which answer "?" from now on */
	void questionFor(String... commands)
	{
		for (String command : commands)
		{
			question.add(command.toUpperCase(Locale.US));
		}
	}

	/** @param commands the commands which answer NO DATA from now on */
	void noDataFor(String... commands)
	{
		for (String command : commands)
		{
			noData.add(command.toUpperCase(Locale.US));
		}
	}

	/**
	 * His review of 0d802bba, point 1: a car which says nothing at all to the frame
	 * request, while it does answer the live data. That is the case the page must call
	 * "No answer" without any live value taking its place.
	 *
	 * @param commands the requests it leaves unanswered
	 */
	void noReplyFor(String... commands)
	{
		for (String one : commands)
		{
			noReply.add(one.toUpperCase(Locale.US));
		}
	}

	/** the readiness at the last supervisor step, so only a change counts as proof */
	private boolean readyBefore;

	/** from this moment the car answers nothing at all, as with the ignition off */
	private long silentFromMs = Long.MAX_VALUE;

	/** from this moment every mode-01 request is refused with 7F 01 22, as his BMW was */
	private long refuseFromMs = Long.MAX_VALUE;

	/** the car refuses every live request from now on, the way his BMW did */
	void refuseFrom(long nowMs)
	{
		refuseFromMs = nowMs;
	}

	/** the car answers its live requests again */
	void refuseNoMore()
	{
		refuseFromMs = Long.MAX_VALUE;
	}

	/** from this moment the adapter answers NO DATA to everything, as a sleeping car */
	private long noDataFromMs = Long.MAX_VALUE;

	/** the car is asleep: the adapter keeps answering, and every answer is NO DATA */
	void noDataFrom(long nowMs)
	{
		noDataFromMs = nowMs;
	}

	/** the car answers again */
	void noDataNoMore()
	{
		noDataFromMs = Long.MAX_VALUE;
	}

	/** the car answers nothing from now on, which is a car with the ignition off */
	void silentFrom(long nowMs)
	{
		silentFromMs = nowMs;
	}

	/** the car answers again, which is the engine starting */
	void silentNoMore()
	{
		silentFromMs = Long.MAX_VALUE;
	}

	/** the adapter keeps saying it is working */
	private boolean chatter;
	/** a slow bus start: the first 0100 answer takes this long */
	private long busStartMs;

	/** how many commands the protocol has taken as lost so far */
	private int seenDropped;

	/** one command which went out and has not been answered yet */
	private static final class Sent
	{
		final String command;
		final long atMs;
		/**
		 * the adapter had already found the ECU when this command went out, so its
		 * answer is a reading and not the search which finds the car
		 */
		final boolean reading;
		long answerAtMs;
		long promptAtMs;

		Sent(String command, long atMs, boolean reading)
		{
			this.command = command;
			this.atMs = atMs;
			this.reading = reading;
			this.answerAtMs = atMs;
			this.promptAtMs = 0L;
		}
	}

	BenchLink(ElmProt prot, ObdProt.Clock clock)
	{
		this.prot = prot;
		this.clock = clock;
		/* his correction of 8b20af8b: the supervisor is only told that the adapter is set
		   up when a car which was NOT ready gives a good answer. isCarReady() is true on a
		   fresh connection, so starting this at false told the supervisor the setup was
		   done on the first tick and it started live data in the middle of the setup. */
		readyBefore = ObdProt.isCarReady();
		prot.addTelegramWriter(this);
	}

	void loseAnswerAndPrompt()
	{
		dropAnswerAndPrompt++;
	}

	void losePrompt()
	{
		dropPromptOnly++;
	}

	/** @param delayMs how long the answer of the next command takes */
	void answerAfter(long delayMs)
	{
		answerDelayMs = delayMs;
	}

	/** @param delayMs how long every answer takes, from now on */
	void answerEvery(long delayMs)
	{
		stepDelayMs = delayMs;
	}

	/** the delay every answer takes, when it is set */
	private long stepDelayMs;

	/** @param delayMs how late the prompt of the next answer arrives */
	void promptAfter(long delayMs)
	{
		promptDelayMs = delayMs;
	}

	/**
	 * @param on true when the adapter answers with the ECU address in front of the
	 *           payload, as it really does once the app has sent ATH1
	 */
	void answerWithHeaders(boolean on)
	{
		modelHeaders = on;
	}

	/** a second computer on the bus answers the detection as well */
	private boolean twoComputers;

	/** the protocol the adapter reports, null for the CAN answer the bench gives */
	private String protocolText;

	/**
	 * His question 4a: the Yaris is a K-line car, so the bench has to be able to
	 * report a K-line protocol as well.
	 *
	 * @param text what ATDP answers, for example "AUTO, ISO 9141-2"
	 */
	void answerProtocol(String text)
	{
		protocolText = text;
	}

	/** the address of the engine computer on this bus, as the adapter writes it */
	private String ownAddress = "7E8";

	/** the address of the second computer on this bus */
	private String otherAddress = "7E9";

	/** a second computer on the bus answers the detection as well */
	void answerDetectionFromTwoComputers()
	{
		twoComputers = true;
	}

	/**
	 * His point 3: his Honda is ISO15765-4 on 29 bit, with the engine at 18DAF110
	 * and a second computer at 18DAF11D, so the bench has to be able to play that bus
	 * as well as the 11 bit one.
	 *
	 * @param engine the engine computer's address, eight hex digits on 29 bit
	 * @param other the second computer's address
	 */
	void answerDetectionFromTwoComputers(String engine, String other)
	{
		twoComputers = true;
		ownAddress = engine;
		otherAddress = other;
	}

	/** @return the address the engine computer of this bus answers from */
	String ownAddress()
	{
		return ownAddress;
	}

	/**
	 * His K5 review: the adapter here really applies a receive filter. Once the app
	 * sends ATCRA with an address, only that computer's answers reach it; ATCRA with
	 * no address clears the filter again. This is what lets a test see the app's own
	 * path instead of calling the protocol's address setters itself.
	 */
	private int filterAddress;

	/** true when this adapter answers "?" to every filter command, as some do */
	private boolean filterRefusing;

	/** @param refuse true when the adapter does not take the filter at all */
	void refuseTheFilter(boolean refuse)
	{
		filterRefusing = refuse;
	}

	/** @return the address the app has filtered to, 0 when the filter is clear */
	int filterAddress()
	{
		return filterAddress;
	}

	/**
	 * His B after b14: a real adapter takes a moment to apply the filter and to say OK,
	 * and an answer which is already on the line arrives inside that moment. This makes
	 * the bench answer the filter command that much later, so the test can put an answer
	 * of the computer before it in that window.
	 *
	 * @param ms how much later the answer to a filter command (ATCRA) is delivered, 0
	 *           for at once as before
	 */
	void filterAnswerLateMs(long ms)
	{
		filterAnswerLateMs = ms;
	}

	/** how much later the answer to a filter command is delivered */
	private long filterAnswerLateMs;

	/** @param ms how long the first request of the connection takes, as a slow bus */
	void busStart(long ms)
	{
		busStartMs = ms;
	}

	/**
	 * His review of 8b20af8b: a real adapter searches through the protocols after ATSP0 and
	 * may need several seconds for it - a K-line car needs a slow init. Any character which
	 * arrives during that search stops it and the adapter answers STOPPED, so a build which
	 * gives up on the search after two seconds never connects to a slow car. The bench plays
	 * that: the first request to the car after ATSP0 takes this long, and any command in
	 * that time stops the search.
	 *
	 * @param ms how long the search takes, 0 for the fast adapter the other tests use
	 */
	void slowSearch(long ms)
	{
		slowSearchMs = ms;
	}

	/** @return how often a command stopped the search */
	int stoppedSearches()
	{
		return stoppedSearches;
	}

	/** how long the search after ATSP0 takes */
	private long slowSearchMs;

	/** the next request to the car is the search which takes its time */
	private boolean searchArmed;

	/** a slow search is running until this moment */
	private long searchEndsAtMs = -1L;

	/** how often a command stopped a running search */
	private int stoppedSearches;

	void stopAnswering()
	{
		stopped = true;
	}

	/** the adapter restarted: it is working on its own start until this moment */
	private long adapterDownUntilMs;

	/** true once the adapter restarted, because it then echoes every command */
	private boolean echoOn;

	/** how many commands the adapter has in progress at once, at its worst */
	private int mostInProgress;

	/** the commands the adapter has received and not answered */
	private int inProgress;

	/**
	 * The adapter restarts by itself, the way it does when the engine is cranked:
	 * it prints its own start text and a prompt nobody asked for, it answers
	 * STOPPED to every character it receives while it is working, and it comes
	 * back with echo on, because its settings are gone.
	 *
	 * @param downMs how long it takes to come back
	 */
	void restartAdapter(long downMs)
	{
		adapterDownUntilMs = clock.now() + downMs;
		echoOn = true;
		synchronized (waiting)
		{
			// the adapter rebooted: it has forgotten every command it was working on
			waiting.clear();
		}
		prot.handleTelegram("ELM327 v1.5".toCharArray());
		prot.handleTelegram(">".toCharArray());
	}

	/** @return how many commands the adapter had in progress at once, at its worst */
	int mostInProgress()
	{
		return mostInProgress;
	}

	/** @return true when the adapter echoes the commands it receives */
	boolean echoes()
	{
		return echoOn;
	}

	/**
	 * The command the protocol sends next is never answered and never gets a
	 * prompt: nothing arrives which could move the protocol on.
	 */
	void loseAnswerOfNextCommand()
	{
		loseNextCommand = true;
	}

	private boolean loseNextCommand;

	/**
	 * The next attempts of one command are never answered and get no prompt.
	 *
	 * @param command the command, such as ATZ
	 * @param times how many of its attempts are lost
	 */
	void loseAnswerOf(String command, int times)
	{
		synchronized (loseCount)
		{
			loseCount.put(command.toUpperCase(Locale.US), Integer.valueOf(times));
		}
	}

	/** every command the protocol sent, including the ones which were lost */
	private final java.util.List<String> attempts = new java.util.ArrayList<String>();

	/** when each command went out, so a test can measure how old a reading gets */
	private final java.util.List<long[]> sentTimes = new java.util.ArrayList<long[]>();

	/**
	 * @param command the request
	 * @param atMs when it went out
	 */
	private void noteSentTime(String command, long atMs)
	{
		// the command is kept as its first four characters: that is the PID
		long key = 0L;
		for (int i = 0; i < command.length() && i < 4; i++)
		{
			key = (key << 8) | (command.charAt(i) & 0xFF);
		}
		synchronized (sentTimes)
		{
			sentTimes.add(new long[] {key, atMs});
		}
	}

	/**
	 * @param prefix the request, for example "010C"
	 * @return the times that request went out, oldest first
	 */
	java.util.List<Long> timesOf(String prefix)
	{
		long key = 0L;
		for (int i = 0; i < prefix.length() && i < 4; i++)
		{
			key = (key << 8) | (prefix.charAt(i) & 0xFF);
		}
		java.util.List<Long> out = new java.util.ArrayList<Long>();
		synchronized (sentTimes)
		{
			for (long[] one : sentTimes)
			{
				if (one[0] == key)
				{
					out.add(Long.valueOf(one[1]));
				}
			}
		}
		return out;
	}

	/** @return every command sent, oldest first, the lost ones included */
	java.util.List<String> attempts()
	{
		synchronized (attempts)
		{
			return new java.util.ArrayList<String>(attempts);
		}
	}

	private final java.util.Map<String, Integer> loseCount =
		new java.util.HashMap<String, Integer>();

	/** @return true when this attempt of the command is lost */
	private boolean isLost(String command)
	{
		synchronized (loseCount)
		{
			Integer left = loseCount.get(command);
			if (left == null || left.intValue() <= 0)
			{
				return false;
			}
			loseCount.put(command, Integer.valueOf(left.intValue() - 1));
			return true;
		}
	}

	/**
	 * The car is not answering the search yet, as it is before the ignition is on:
	 * the search is answered with this text until that moment.
	 *
	 * @param text what the adapter answers, such as UNABLE TO CONNECT
	 * @param untilMs the bench moment from which the car answers normally
	 */
	void carOff(String text, long untilMs)
	{
		carOffText = text;
		carOffUntilMs = untilMs;
	}

	private String carOffText;
	private long carOffUntilMs;

	/** the adapter answers nothing at all: the line is silent */
	void silent(boolean silent)
	{
		this.silent = silent;
	}

	private boolean silent;

	void answerAgain()
	{
		stopped = false;
	}

	void chatter()
	{
		chatter = true;
	}

	int liveAnswers()
	{
		return liveAnswers;
	}

	int lostAnswers()
	{
		return lostAnswers;
	}

	int lostPrompts()
	{
		return lostPrompts;
	}

	int mostOutstanding()
	{
		return mostOutstanding;
	}

	/** the supervisor which decides when live data starts, as the trip service does */
	private ServiceSupervisor supervisor;

	/** true while advance() ticks the supervisor itself, every step */
	private boolean autoDrive = true;

	/** @param supervisor the one the test drives, or null */
	void driveWith(ServiceSupervisor supervisor)
	{
		this.supervisor = supervisor;
	}

	/**
	 * His review of 0d802bba, point 1: a test which keeps its own timer for the
	 * supervisor's tick turns the automatic one off, so the service's timer and the
	 * page's timer can sit at their own offsets.
	 */
	void stopAutoDrive()
	{
		autoDrive = false;
	}

	/** one tick of the trip service's own timer */
	void tickSupervisor()
	{
		driveSupervisor();
	}

	/** @return the supervisor in use, or null */
	ServiceSupervisor supervisor()
	{
		return supervisor;
	}

	/** @return how many commands were sent in total */
	int sentCount()
	{
		return log.size();
	}

	/** @return the commands which were sent, oldest first */
	List<String> sent()
	{
		return new ArrayList<String>(log);
	}

	/** @return when each of the commands was sent, in step with sent() */
	List<Long> sentAt()
	{
		return new ArrayList<Long>(logAt);
	}

	/**
	 * Run the bench for a stretch of time: the clock moves in quarter seconds, the
	 * protocol is ticked the way the service ticks it, and every answer which is
	 * due is delivered.
	 *
	 * @param ms how much time passes
	 */
	void advance(long ms)
	{
		long left = ms;
		while (left > 0L)
		{
			long step = Math.min(stepMs, left);
			((MutableClock) clock).nowMs += step;
			left -= step;
			prot.tick(clock.now());
			deliverDue();
			if (autoDrive)
			{
				driveSupervisor();
			}
		}
	}

	/** @return the moment of the bench clock */
	long now()
	{
		return clock.now();
	}

	/**
	 * The same order as {@code TripService.keepLiveData}: the setup is ready when
	 * the supervisor says so or the ECU has been found, and live data starts only
	 * when the supervisor asks for it.
	 */
	private void driveSupervisor()
	{
		if (supervisor == null)
		{
			return;
		}
		/* the app tells the supervisor that a good answer of the car proves the adapter is
		   set up, because after a long silence the status never reaches ECU detected again;
		   the bench does the same, so it drives the same sequence as TripService */
		boolean readyNow = ObdProt.isCarReady();
		if (readyNow && !readyBefore)
		{
			// only the change: a car which answers again proves the setup is done, but a car
			// which answered all along proves nothing about a line which has gone quiet
			supervisor.noteAdapterSetUp();
		}
		readyBefore = readyNow;
		boolean adapterReady = supervisor.isAdapterSetUp()
			|| prot.getStatus() == ElmProt.STAT.ECU_DETECTED;
		ServiceSupervisor.Step step = supervisor.update(prot.getService(),
			!ObdProt.isBusy(), ObdProt.isAnswerComplete(), adapterReady,
			ObdProt.getLastLiveAnswerMs(), true, true, clock.now());
		if (step.startLiveData)
		{
			prot.setService(ObdProt.OBD_SVC_DATA, false);
		}
	}

	private void deliverDue()
	{
		long now = clock.now();
		List<Sent> due = new ArrayList<Sent>();
		synchronized (waiting)
		{
			for (Sent sent : waiting)
			{
				if (sent.answerAtMs > 0L && sent.answerAtMs <= now)
				{
					due.add(sent);
				}
				else if (sent.answerAtMs == 0L && sent.promptAtMs > 0L
					&& sent.promptAtMs <= now)
				{
					due.add(sent);
				}
			}
		}
		for (Sent sent : due)
		{
			deliver(sent, now);
		}
	}

	private void deliver(Sent sent, long now)
	{
		synchronized (waiting)
		{
			// what the adapter really has in progress, whatever the app believes
			inProgress = waiting.size();
			mostInProgress = Math.max(mostInProgress, inProgress);
		}
		synchronized (waiting)
		{
			if (sent.answerAtMs == 0L && sent.promptAtMs > 0L)
			{
				// only the prompt was left
				waiting.remove(sent);
				prot.handleTelegram(">".toCharArray());
				return;
			}
		}
		if (silent)
		{
			// nothing comes back at all: no answer, no prompt, no text
			synchronized (waiting)
			{
				waiting.remove(sent);
			}
			return;
		}
		if (now < adapterDownUntilMs)
		{
			// the adapter is still working on its own start: it answers STOPPED to
			// any character it receives and does nothing else
			synchronized (waiting)
			{
				waiting.remove(sent);
			}
			prot.handleTelegram("STOPPED".toCharArray());
			prot.handleTelegram(">".toCharArray());
			return;
		}
		if (stopped)
		{
			prot.handleTelegram("STOPPED".toCharArray());
			sent.answerAtMs = 0L;
			sent.promptAtMs = now + STEP_MS;
			return;
		}
		if (echoOn)
		{
			// its echo is back on: it repeats the command before it answers it
			prot.handleTelegram(sent.command.toCharArray());
		}
		String upper = sent.command.toUpperCase(Locale.US);
		if ("ATH1".equals(upper))
		{
			headersOn = true;
		}
		else if ("ATH0".equals(upper))
		{
			headersOn = false;
		}
		String reply = replyTo(sent.command);
		/* what the car really said, so a test can print it when the app reads it
		   differently from what it wrote */
		synchronized (replied)
		{
			replied.put(sent.command, reply);
		}
		prot.handleTelegram(reply.toCharArray());
		boolean otherHeard = filterAddress == 0
			|| filterAddress == Integer.parseInt(otherAddress, 16);
		/* his bench fault: a sleeping car answers nothing, not even the detection. The
		   second computer only answers a question the car itself answered positively, so
		   NO DATA, UNABLE TO CONNECT and 7F 01 22 leave the detection unanswered. */
		String bareReply = reply.replaceAll("\\s+", "");
		boolean carAnsweredIt = bareReply.contains("41" + upper.substring(2));
		if (twoComputers && otherHeard && headersOn && carAnsweredIt
			&& ("0100".equals(upper) || "0120".equals(upper)))
		{
			// the other computer on the bus answers the detection too, with its own
			// address and its own bit field
			// the other computer answers with its own address and its own bit field,
			// the way an adapter with the headers on writes it
			prot.handleTelegram((("0120".equals(upper)
				? otherAddress + " 06 41 20 80 00 00 00"
				: otherAddress + " 06 41 00 08 00 00 00")).toCharArray());
		}
		if (reply.startsWith("41") && sent.reading)
		{
			// the answer to 0100 during the setup is the search for the car, not a
			// reading: counting it made a test pass while no reading was asked for
			liveAnswers++;
		}
		sent.answerAtMs = 0L;
		if (dropPromptOnly > 0)
		{
			dropPromptOnly--;
			lostPrompts++;
			synchronized (waiting)
			{
				waiting.remove(sent);
			}
			return;
		}
		sent.promptAtMs = now + Math.max(stepMs, promptDelayMs);
		promptDelayMs = 0L;
	}

	/**
	 * @param payload a service 01 answer
	 * @return it as the adapter sends it: the ECU address and the length in front
	 *         of the payload when headers are on, the payload alone when they are off
	 */
	private String withHeader(String payload)
	{
		if (!modelHeaders || !headersOn)
		{
			return payload;
		}
		int bytes = payload.length() / 2;
		// a real adapter writes the address as a word of its own, then the frame length
		return ownAddress + " " + String.format(Locale.US, "%02X", Integer.valueOf(bytes))
			+ payload;
	}

	/** @return what this adapter answers to a command */
	private String replyTo(String command)
	{
		if (carOffText != null && carOffUntilMs > 0L && clock.now() < carOffUntilMs
			&& ("0100".equals(command) || "0120".equals(command) || command.startsWith("01")))
		{
			// the car is off: the search for it fails, as it does before the
			// ignition is on
			return carOffText;
		}
		String upper = command.toUpperCase(Locale.US);
		java.util.List<String> ordered = inOrder.get(upper);
		if (ordered != null && !ordered.isEmpty())
		{
			// the next answer of the list, so a filterless adapter still gives each
			// computer its own answers in the order they are asked
			return ordered.remove(0);
		}
		String forComputer = computerAnswers.get(
			Integer.toHexString(filterAddress).toUpperCase(Locale.US) + ":" + upper);
		if (forComputer != null)
		{
			return forComputer;
		}
		if (answers.containsKey(upper))
		{
			String answer = answers.get(upper);
			/* a freeze frame answer comes from the car like any other: with the ECU
			   address and the length in front of it when headers are on */
			return upper.startsWith("02") ? withHeader(answer) : answer;
		}
		if (question.contains(upper))
		{
			return "?";
		}
		if (clock.now() >= refuseFromMs && upper.matches("01[0-9A-F][0-9A-F].*"))
		{
			// his BMW: awake, and refusing every live request with the same NRC
			return "7F0122";
		}
		if (noData.contains(upper) || (clock.now() >= noDataFromMs && upper.matches("0[0-9A-F][0-9A-F][0-9A-F].*")))
		{
			// the car is asleep: the adapter answers, and every answer is NO DATA
			return "NO DATA";
		}
		if ("ATZ".equals(upper) || "ATI".equals(upper))
		{
			return "ELM327 v1.5";
		}
		if ("ATDP".equals(upper) && protocolText != null)
		{
			return protocolText;
		}
		if ("ATDP".equals(upper))
		{
			return "AUTO, ISO 15765-4 (CAN 11/500)";
		}
		if (upper.startsWith("ATCRA"))
		{
			// the receive filter: an address sets it, no address clears it
			if (filterRefusing)
			{
				return "?";
			}
			if (upper.length() > 5)
			{
				filterAddress = Integer.parseInt(upper.substring(5).trim(), 16);
			}
			else
			{
				filterAddress = 0;
			}
			return "OK";
		}
		if (upper.startsWith("AT"))
		{
			return "OK";
		}
		if ("0100".equals(upper))
		{
			return withHeader("4100BE3FA813");
		}
		if ("0120".equals(upper))
		{
			return withHeader("412080000000");
		}
		if (upper.startsWith("01") && upper.length() >= 4)
		{
			return withHeader("41" + upper.substring(2, 4) + "5000");
		}
		return "OK";
	}

	@Override
	public int writeTelegram(char[] buffer)
	{
		return writeTelegram(buffer, 0, null);
	}

	@Override
	public int writeTelegram(char[] buffer, int type, Object id)
	{
		String command = new String(buffer).trim().toUpperCase(Locale.US);
		long now = clock.now();
		if (slowSearchMs > 0L && searchEndsAtMs > 0L && now < searchEndsAtMs)
		{
			/* a character arrived while the adapter was searching: the search is lost and
			   the adapter answers STOPPED, as a real one does */
			stoppedSearches++;
			searchEndsAtMs = -1L;
			/* the search starts again with the next request, as a real adapter's does */
			searchArmed = true;
			synchronized (waiting)
			{
				for (Sent old : waiting)
				{
					if (old.answerAtMs > 0L && old.command.startsWith("01"))
					{
						old.answerAtMs = -1L;
					}
				}
			}
			prot.handleTelegram("STOPPED".toCharArray());
			prot.handleTelegram(">".toCharArray());
			return buffer.length;
		}
		// every attempt, also one which is lost: the log above only holds the ones
		// which were answered
		synchronized (attempts)
		{
			attempts.add(command);
		}
		noteSentTime(command, now);
		// a command the protocol has given up is not on the line any more, so it is
		// not counted as a second unanswered command
		int dropped = prot.getDroppedCommands();
		if (dropped > seenDropped)
		{
			synchronized (waiting)
			{
				int toMark = dropped - seenDropped;
				for (Sent old : waiting)
				{
					if (toMark <= 0)
					{
						break;
					}
					if (old.answerAtMs > 0L)
					{
						old.answerAtMs = -1L;
						toMark--;
					}
				}
			}
			seenDropped = dropped;
		}
		ElmProt.STAT at = prot.getStatus();
		Sent sent = new Sent(command, now,
			at == ElmProt.STAT.ECU_DETECTED || at == ElmProt.STAT.CONNECTED);
		if (isLost(command))
		{
			lostAnswers++;
			synchronized (waiting)
			{
				waiting.addLast(sent);
				sent.answerAtMs = -1L;
			}
			return buffer.length;
		}
		if (now >= silentFromMs || noReply.contains(command))
		{
			// the car leaves this request unanswered and gives no prompt either
			synchronized (waiting)
			{
				waiting.addLast(sent);
				sent.answerAtMs = -1L;
			}
			return buffer.length;
		}
		if (loseNextCommand)
		{
			// this command is never answered and gets no prompt: it stays on the
			// line until the protocol takes it as lost
			loseNextCommand = false;
			lostAnswers++;
			synchronized (waiting)
			{
				waiting.addLast(sent);
				sent.answerAtMs = -1L;
			}
			return buffer.length;
		}
		if (dropAnswerAndPrompt > 0)
		{
			// the answer and the prompt are lost on the way
			dropAnswerAndPrompt--;
			lostAnswers++;
			synchronized (waiting)
			{
				waiting.addLast(sent);
			}
			return buffer.length;
		}
		if ("ATZ".equals(command) || "ATSP0".equals(command))
		{
			/* the protocol search starts with the next request to the car: after the reset
			   of the adapter, and after the protocol is set */
			searchArmed = true;
		}
		// the delay belongs to the next command only
		long delay = answerDelayMs;
		answerDelayMs = (stepDelayMs > 0L) ? stepDelayMs : STEP_MS;
		if (busStartMs > 0L && "0100".equals(command))
		{
			delay = busStartMs;
			busStartMs = 0L;
		}
		if (filterAnswerLateMs > 0L && command.toUpperCase(Locale.US).startsWith("ATCRA"))
		{
			// the adapter takes a moment to apply the filter and to say OK
			delay = filterAnswerLateMs;
		}
		/* a search for the car is every 0100 which goes out before the car was found: the
		   first one of a connection, and every retry while the app waits for it */
		ElmProt.STAT statNow = prot.getStatus();
		boolean carFound = statNow == ElmProt.STAT.ECU_DETECTED
			|| statNow == ElmProt.STAT.CONNECTED;
		if (slowSearchMs > 0L && !carFound && "0100".equals(command))
		{
			searchArmed = true;
		}
		if (searchArmed && slowSearchMs > 0L && command.startsWith("01"))
		{
			// the search for the car: it takes its time, and nothing may interrupt it
			searchArmed = false;
			delay = slowSearchMs;
			searchEndsAtMs = now + slowSearchMs;
		}
		sent.answerAtMs = now + delay;
		synchronized (waiting)
		{
			waiting.addLast(sent);
			int unanswered = 0;
			for (Sent other : waiting)
			{
				if (other.answerAtMs > 0L)
				{
					unanswered++;
				}
			}
			if (unanswered > mostOutstanding)
			{
				mostOutstanding = unanswered;
			}
		}
		log.add(command);
		logAt.add(Long.valueOf(now));
		return buffer.length;
	}

	/** what the car answered to each command, the last answer per command */
	private final java.util.Map<String, String> replied =
		new java.util.HashMap<String, String>();

	/** @return what the car answered to a command, or null when it was never answered */
	String replyFor(String command)
	{
		synchronized (replied)
		{
			return replied.get(command);
		}
	}

	/** a clock a test can move */
	static final class MutableClock implements ObdProt.Clock
	{
		long nowMs;

		MutableClock(long startMs)
		{
			nowMs = startMs;
		}

		@Override
		public long now()
		{
			return nowMs;
		}
	}
}
