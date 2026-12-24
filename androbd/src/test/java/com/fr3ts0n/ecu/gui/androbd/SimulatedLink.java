package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.prot.TelegramWriter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * An ELM327 on the bench, answering at the rate his car reaches: about four
 * answers per second.
 * <p>
 * It is the shape of the fault of 24 Dec 09:27. The protocol sends the next
 * request only when the prompt of the last one arrives, so this adapter can lose
 * an answer, lose only the prompt, deliver a prompt late, or answer STOPPED
 * forever, and the test can see whether live data comes back and whether more
 * than one command was ever outstanding.
 * <p>
 * The answer is written into the protocol from the adapter's own thread, the way
 * the real reader does it, never from inside the write, which would recurse.
 */
final class SimulatedLink implements TelegramWriter
{
	/** his link: about four answers per second */
	static final int ANSWERS_PER_SECOND = 4;

	/** the answer to a request for the supported PIDs of the first group */
	private static final String SUPPORTED_0100 = "4100BE3FA813";
	/** and of the second group, which ends the list */
	private static final String SUPPORTED_0120 = "412080000000";

	private final ElmProt prot;
	private final Deque<String> outstanding = new ArrayDeque<String>();
	private final Object lock = new Object();
	private final List<String> sentLog = new ArrayList<String>();
	private final Thread thread;

	private volatile boolean running = true;
	private volatile int answers;
	private volatile int liveAnswers;
	private volatile long lastLiveAnswerMs;
	private volatile int mostOutstanding;
	private volatile int lostAnswers;
	private volatile int lostPrompts;
	private volatile int stoppedAnswers;

	/** lose the answer and its prompt this many times */
	private volatile int dropAnswerAndPrompt;
	/** lose only the prompt this many times */
	private volatile int dropPromptOnly;
	/** deliver the prompt this much later than the answer */
	private volatile long latePromptMs;
	/** answer every command with STOPPED */
	private volatile boolean stoppedForever;
	/** the moment a late prompt is due, 0 when none is waiting */
	private volatile long promptDueMs;
	/** a command whose answer is slow, as the first request of a slow bus is */
	private volatile String slowCommand;
	private volatile long slowAnswerMs;
	private volatile String pendingAnswer;
	private volatile long answerDueMs;
	/** true while the adapter keeps saying it is still working */
	private volatile boolean chatter;

	SimulatedLink(ElmProt prot)
	{
		this.prot = prot;
		prot.addTelegramWriter(this);
		thread = new Thread(new Runnable()
		{
			@Override
			public void run()
			{
				loop();
			}
		}, "simulated-elm327");
		thread.setDaemon(true);
	}

	/** start the adapter and its thread */
	void start()
	{
		thread.start();
	}

	/** stop the adapter */
	void stop()
	{
		running = false;
		thread.interrupt();
	}

	/** lose the next answer together with its prompt, as his car did */
	void loseAnswerAndPrompt()
	{
		dropAnswerAndPrompt++;
	}

	/** lose the next prompt but keep its answer */
	void losePrompt()
	{
		dropPromptOnly++;
	}

	/** @param delayMs how late the next prompt arrives after its answer */
	void delayPrompt(long delayMs)
	{
		latePromptMs = delayMs;
	}

	/**
	 * @param commandPrefix the command whose answer is slow, such as 0100
	 * @param delayMs how long its answer takes
	 */
	void slowAnswer(String commandPrefix, long delayMs)
	{
		slowCommand = commandPrefix;
		slowAnswerMs = delayMs;
	}

	/** the adapter keeps saying SEARCHING... while it works, as a real one does */
	void chatter()
	{
		chatter = true;
	}

	/** answer every command with STOPPED, from now on */
	void stopAnswering()
	{
		stoppedForever = true;
	}

	/** answer normally again */
	void answerAgain()
	{
		stoppedForever = false;
	}

	int answers()
	{
		return answers;
	}

	/** @return how many service 01 answers arrived */
	int liveAnswers()
	{
		return liveAnswers;
	}

	long lastLiveAnswerMs()
	{
		return lastLiveAnswerMs;
	}

	/** @return the largest number of commands which were ever outstanding at once */
	int mostOutstanding()
	{
		return mostOutstanding;
	}

	int lostAnswers()
	{
		return lostAnswers;
	}

	int lostPrompts()
	{
		return lostPrompts;
	}

	/** @return how many commands the protocol sent */
	int sentCount()
	{
		synchronized (lock)
		{
			return sentLog.size();
		}
	}

	/** @param command the command to look for
	 *  @return true when it was sent */
	boolean hasSent(String command)
	{
		synchronized (lock)
		{
			return sentLog.contains(command.toUpperCase(java.util.Locale.US));
		}
	}

	/** @return the commands the protocol sent, oldest first */
	List<String> sent()
	{
		synchronized (lock)
		{
			return new ArrayList<String>(sentLog);
		}
	}

	/** @return the commands sent in the last window, for a rate check */
	int sentIn(long windowMs)
	{
		long from = System.currentTimeMillis() - windowMs;
		int count = 0;
		synchronized (lock)
		{
			for (int i = sentLog.size() - 1; i >= 0; i--)
			{
				if (sentTimes.get(i).longValue() < from)
				{
					break;
				}
				count++;
			}
		}
		return count;
	}

	private final List<Long> sentTimes = new ArrayList<Long>();

	private void loop()
	{
		long step = Math.max(1L, 1000L / ANSWERS_PER_SECOND);
		while (running)
		{
			try
			{
				long now = System.currentTimeMillis();
				// the service ticks the protocol, so a lost answer cannot wedge it.
				// It is looked up, because the run against the code before the fix has
				// no such tick and has to be measured as it was.
				tick(now);
				if (promptDueMs > 0L && now >= promptDueMs)
				{
					promptDueMs = 0L;
					prot.handleTelegram(">".toCharArray());
				}
				if (answerDueMs > 0L && now >= answerDueMs)
				{
					String late = pendingAnswer;
					answerDueMs = 0L;
					pendingAnswer = null;
					if (late != null)
					{
						deliver(late);
					}
				}
				String command = null;
				synchronized (lock)
				{
					if (!outstanding.isEmpty())
					{
						command = outstanding.pollFirst();
					}
				}
				if (command != null)
				{
					if (slowCommand != null && slowAnswerMs > 0L
						&& command.startsWith(slowCommand) && answerDueMs == 0L)
					{
						// the answer takes its time, and the adapter says so
						pendingAnswer = command;
						answerDueMs = now + slowAnswerMs;
					}
					else
					{
						deliver(command);
					}
				}
				if (chatter && answerDueMs > 0L)
				{
					prot.handleTelegram("SEARCHING...".toCharArray());
				}
				Thread.sleep(step);
			}
			catch (InterruptedException ex)
			{
				return;
			}
		}
	}

	/** the protocol's tick, when it has one */
	private void tick(long nowMs)
	{
		try
		{
			if (tickMethod == null)
			{
				tickMethod = prot.getClass().getMethod("tick", Long.TYPE);
			}
			tickMethod.invoke(prot, Long.valueOf(nowMs));
		}
		catch (NoSuchMethodException ex)
		{
			// the code before the fix has no tick: the service had nothing to call
		}
		catch (Exception ex)
		{
			// a tick which fails is no different from one which does nothing
		}
	}

	private java.lang.reflect.Method tickMethod;

	private void deliver(String command)
	{
		if (stoppedForever)
		{
			stoppedAnswers++;
			prot.handleTelegram("STOPPED".toCharArray());
			prot.handleTelegram(">".toCharArray());
			return;
		}
		if (dropAnswerAndPrompt > 0)
		{
			dropAnswerAndPrompt--;
			lostAnswers++;
			return;
		}
		String reply = replyTo(command);
		answers++;
		prot.handleTelegram(reply.toCharArray());
		if (reply.startsWith("41"))
		{
			liveAnswers++;
			lastLiveAnswerMs = System.currentTimeMillis();
		}
		if (dropPromptOnly > 0)
		{
			dropPromptOnly--;
			lostPrompts++;
			return;
		}
		if (latePromptMs > 0L)
		{
			promptDueMs = System.currentTimeMillis() + latePromptMs;
			return;
		}
		prot.handleTelegram(">".toCharArray());
	}

	/** what this adapter answers to a command */
	private static String replyTo(String command)
	{
		String upper = command.toUpperCase(Locale.US);
		if ("ATZ".equals(upper) || "ATI".equals(upper))
		{
			return "ELM327 v1.5";
		}
		if ("ATDP".equals(upper))
		{
			return "AUTO, ISO 15765-4 (CAN 11/500)";
		}
		if (upper.startsWith("AT"))
		{
			return "OK";
		}
		if ("0100".equals(upper))
		{
			return SUPPORTED_0100;
		}
		if ("0120".equals(upper))
		{
			return SUPPORTED_0120;
		}
		if (upper.startsWith("01") && upper.length() >= 4)
		{
			// one reading of a PID: two data bytes, which every decoder accepts
			return "41" + upper.substring(2, 4) + "5000";
		}
		if (upper.startsWith("03") || upper.startsWith("02") || upper.startsWith("09"))
		{
			return "NO DATA";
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
		synchronized (lock)
		{
			outstanding.addLast(command);
			sentLog.add(command);
			sentTimes.add(Long.valueOf(System.currentTimeMillis()));
			if (outstanding.size() > mostOutstanding)
			{
				mostOutstanding = outstanding.size();
			}
		}
		return buffer.length;
	}
}
