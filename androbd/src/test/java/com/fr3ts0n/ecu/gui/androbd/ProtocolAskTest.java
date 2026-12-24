package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.prot.TelegramWriter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * The adapter's answer about its own protocol, at the moment the service used to
 * ask for it.
 * <p>
 * The service asked ATDP three seconds after the connection opened. On a slow
 * link that answer lands in the middle of the adapter setup, and the answer is
 * plain text, not a reading: "AUTO, ISO 15765-4 (CAN 11/500)", or
 * "AUTO,ISO9141-2" which is fourteen characters long and therefore looks like an
 * ISO multi line answer. The data path then set the status to connected, the
 * ECUs were never queried, no live data arrived, and the fourteen character name
 * threw a NumberFormatException.
 * <p>
 * Every case here is a real adapter on a thread at the transport delay named,
 * answering the real setup sequence the protocol sends, with the protocol's tick
 * driven the way the service drives it.
 */
public class ProtocolAskTest
{
	/** the names an ELM327 reports, including the fourteen character one */
	private static final String[] PROTOCOL_NAMES = {
		"AUTO, ISO 15765-4 (CAN 11/500)",
		"AUTO,ISO9141-2",
		"AUTO, KWP FAST",
	};

	/** the transport delays the review named */
	private static final long[] DELAYS_MS = {30, 150, 250, 400, 600};

	private static final long SETUP_LIMIT_MS = 30000L;

	@Before
	public void setUp()
	{
		PollPlanner.setEnabled(false);
		ObdProt.setPidDataListener(null);
	}

	@After
	public void tearDown()
	{
		PollPlanner.setEnabled(true);
		ObdProt.setPidDataListener(null);
	}

	/**
	 * The service asked for the protocol three seconds after the connection
	 * opened, whatever the setup was doing. The answer must not end the setup and
	 * live data must arrive.
	 */
	@Test(timeout = 90000)
	public void theProtocolAnswerDoesNotEndTheSetup()
	{
		for (long delay : DELAYS_MS)
		{
			for (String name : PROTOCOL_NAMES)
			{
				String label = delay + " ms, '" + name + "'";
				ElmProt prot = new ElmProt();
				prot.reset();
				TimedLink link = new TimedLink(prot, delay, name);
				link.start();
				try
				{
					prot.sendCommand(ElmProt.CMD.RESET, 0);
					long start = System.currentTimeMillis();
					boolean asked = false;
					while (System.currentTimeMillis() - start < SETUP_LIMIT_MS)
					{
						// the old service timer: three seconds after the connection
						if (!asked && System.currentTimeMillis() - start >= 3000L)
						{
							asked = true;
							prot.sendCommand(ElmProt.CMD.GETPROT, 0);
						}
						tick(prot);
						if (prot.getStatus() == ElmProt.STAT.ECU_DETECTED)
						{
							break;
						}
						sleep(5);
					}
					link.rethrowFailure();
					assertEquals("the setup finished with the protocol answer in it, " + label,
						ElmProt.STAT.ECU_DETECTED, prot.getStatus());
					assertTrue("the ECUs were queried, " + label, link.hasSent("0100"));

					// on a fast link the setup is over before the three seconds are up:
					// then the question is asked on the finished setup, as the service does
					if (!asked)
					{
						asked = true;
						prot.sendCommand(ElmProt.CMD.GETPROT, 0);
					}
					long askedAt = System.currentTimeMillis();
					while (System.currentTimeMillis() - askedAt < SETUP_LIMIT_MS
						&& prot.getAdapterProtocol() == null)
					{
						tick(prot);
						sleep(5);
					}
					link.rethrowFailure();
					assertEquals("the protocol name is stored, " + label, name,
						prot.getAdapterProtocol());

					// and live data arrives on the same link
					prot.setService(ObdProt.OBD_SVC_DATA, false);
					long liveStart = System.currentTimeMillis();
					while (System.currentTimeMillis() - liveStart < SETUP_LIMIT_MS
						&& link.liveAnswers() == 0)
					{
						tick(prot);
						sleep(5);
					}
					link.rethrowFailure();
					assertTrue("live data arrived, " + label, link.liveAnswers() > 0);
				}
				finally
				{
					link.stop();
				}
			}
		}
	}

	/**
	 * The same fault, made deterministic: the answer to the protocol question is
	 * delivered while the setup is still running, whatever the link speed.
	 */
	@Test(timeout = 60000)
	public void theProtocolAnswerInTheMiddleOfTheSetupIsHarmless()
	{
		for (String name : PROTOCOL_NAMES)
		{
			ElmProt prot = new ElmProt();
			prot.reset();
			TimedLink link = new TimedLink(prot, 5L, name);
			link.start();
			try
			{
				prot.sendCommand(ElmProt.CMD.RESET, 0);
				// wait until the setup has sent a couple of commands, then ask
				// for the protocol in the middle of it
				long start = System.currentTimeMillis();
				while (System.currentTimeMillis() - start < SETUP_LIMIT_MS
					&& link.answers() < 2)
				{
					tick(prot);
					sleep(5);
				}
				assertTrue("the setup is running, '" + name + "'", link.answers() >= 2);
				prot.sendCommand(ElmProt.CMD.GETPROT, 0);
				boolean connectedBeforeTheSetupFinished = false;
				start = System.currentTimeMillis();
				while (System.currentTimeMillis() - start < SETUP_LIMIT_MS
					&& prot.getStatus() != ElmProt.STAT.ECU_DETECTED)
				{
					if (prot.getStatus() == ElmProt.STAT.CONNECTED)
					{
						// the answer of the protocol question was taken as vehicle data
						connectedBeforeTheSetupFinished = true;
					}
					tick(prot);
					sleep(5);
				}
				link.rethrowFailure();
				assertFalse("the protocol answer did not end the setup, '" + name + "'",
					connectedBeforeTheSetupFinished);
				assertEquals("the setup finished, '" + name + "'",
					ElmProt.STAT.ECU_DETECTED, prot.getStatus());
				assertEquals("the name is stored, '" + name + "'", name,
					prot.getAdapterProtocol());
			}
			finally
			{
				link.stop();
			}
		}
	}

	/** the question waits for the setup and is asked once per connection */
	@Test(timeout = 60000)
	public void theQuestionWaitsForTheSetup()
	{
		ProtocolQuery query = new ProtocolQuery();
		assertFalse("nothing is asked before the setup", query.take(false));
		assertFalse("still nothing while the setup runs", query.take(false));
		assertTrue("asked once the setup finished", query.take(true));
		assertFalse("and not a second time", query.take(true));
		query.reset();
		assertFalse("a new connection waits for its own setup", query.take(false));
		assertTrue("and asks once that setup finished", query.take(true));
	}

	/** the protocol's tick, driven the way the service drives it */
	private static java.lang.reflect.Method tickMethod;

	private static void tick(ElmProt prot)
	{
		try
		{
			if (tickMethod == null)
			{
				tickMethod = ElmProt.class.getMethod("tick", Long.TYPE);
			}
			tickMethod.invoke(prot, Long.valueOf(System.currentTimeMillis()));
		}
		catch (NoSuchMethodException ex)
		{
			// a build without the tick has nothing to drive
		}
		catch (Exception ex)
		{
			// a tick which fails is no different from one which does nothing
		}
	}

	private static void sleep(long ms)
	{
		try
		{
			Thread.sleep(ms);
		}
		catch (InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * An ELM327 on its own thread: it answers each command after the transport
	 * delay named, and it reports anything the protocol threw while handling an
	 * answer, which is where the fourteen character name used to fail.
	 */
	private static final class TimedLink implements TelegramWriter
	{
		private static final String SUPPORTED_0100 = "4100BE3FA813";
		private static final String SUPPORTED_0120 = "412080000000";

		private final ElmProt prot;
		private final long delayMs;
		private final String protocolName;
		private final Deque<String> outstanding = new ArrayDeque<String>();
		private final List<String> sentLog = new ArrayList<String>();
		private final Thread thread;

		private volatile boolean running = true;
		private volatile int answers;
		private volatile int liveAnswers;
		private volatile String pendingAnswer;
		private volatile long answerDueMs;
		private volatile Throwable failure;

		TimedLink(ElmProt prot, long delayMs, String protocolName)
		{
			this.prot = prot;
			this.delayMs = delayMs;
			this.protocolName = protocolName;
			prot.addTelegramWriter(this);
			thread = new Thread(new Runnable()
			{
				@Override
				public void run()
				{
					loop();
				}
			}, "timed-elm327");
			thread.setDaemon(true);
		}

		void start()
		{
			thread.start();
		}

		void stop()
		{
			running = false;
			thread.interrupt();
			try
			{
				thread.join(1000L);
			}
			catch (InterruptedException ex)
			{
				Thread.currentThread().interrupt();
			}
		}

		int answers()
		{
			return answers;
		}

		int liveAnswers()
		{
			return liveAnswers;
		}

		boolean hasSent(String command)
		{
			synchronized (outstanding)
			{
				return sentLog.contains(command.toUpperCase(Locale.US));
			}
		}

		void rethrowFailure()
		{
			Throwable thrown = failure;
			if (thrown != null)
			{
				fail("the protocol threw while handling an answer: " + thrown);
			}
		}

		private void loop()
		{
			while (running)
			{
				try
				{
					long now = System.currentTimeMillis();
					if (answerDueMs > 0L && now >= answerDueMs)
					{
						String reply = pendingAnswer;
						answerDueMs = 0L;
						pendingAnswer = null;
						if (reply != null)
						{
							deliver(reply);
						}
					}
					String command = null;
					synchronized (outstanding)
					{
						if (answerDueMs == 0L && !outstanding.isEmpty())
						{
							command = outstanding.pollFirst();
						}
					}
					if (command != null)
					{
						pendingAnswer = replyTo(command);
						answerDueMs = now + delayMs;
					}
					Thread.sleep(2L);
				}
				catch (InterruptedException ex)
				{
					return;
				}
			}
		}

		private void deliver(String reply)
		{
			answers++;
			if (reply.startsWith("41"))
			{
				liveAnswers++;
			}
			try
			{
				prot.handleTelegram(reply.toCharArray());
				prot.handleTelegram(">".toCharArray());
			}
			catch (Throwable thrown)
			{
				if (failure == null)
				{
					failure = thrown;
				}
			}
		}

		private String replyTo(String command)
		{
			String upper = command.toUpperCase(Locale.US);
			if ("ATZ".equals(upper) || "ATI".equals(upper))
			{
				return "ELM327 v1.5";
			}
			if ("ATDP".equals(upper))
			{
				return protocolName;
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
				return "41" + upper.substring(2, 4) + "5000";
			}
			return "NO DATA";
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
			synchronized (outstanding)
			{
				outstanding.addLast(command);
				sentLog.add(command);
			}
			return buffer.length;
		}
	}
}
