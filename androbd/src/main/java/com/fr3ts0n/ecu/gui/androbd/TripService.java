/*
 * Yaris Monitor - recording service
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.PollPlanner;
import com.fr3ts0n.ecu.prot.obd.ObdProt;
import com.fr3ts0n.ecu.prot.obd.SupportedPids;

/**
 * Keeps the adapter connection and the trip recording alive while another app
 * is in front, with a visible notification and a Stop recording action.
 * <p>
 * The connection is created here, so a screen that comes and goes attaches to
 * the running connection instead of opening a second one. When the connection
 * drops while a trip is open the service retries it, and the trip survives as
 * long as its grace period allows.
 */
public class TripService extends Service implements TripRecorder.EndListener
{
	private static final String TAG = "TripService";

	public static final String ACTION_CONNECT = "com.fr3ts0n.ecu.gui.androbd.yaris.CONNECT";
	public static final String ACTION_DEMO = "com.fr3ts0n.ecu.gui.androbd.yaris.DEMO";
	public static final String ACTION_DISCONNECT = "com.fr3ts0n.ecu.gui.androbd.yaris.DISCONNECT";
	public static final String ACTION_STOP_RECORDING = "com.fr3ts0n.ecu.gui.androbd.yaris.STOP_RECORDING";
	/** mark the moment now, from the notification or from a cockpit page */
	public static final String ACTION_MARK_NOW = "com.fr3ts0n.ecu.gui.androbd.yaris.MARK_NOW";

	public static final String EXTRA_MEDIUM = "medium";
	public static final String EXTRA_ADDRESS = "address";
	public static final String EXTRA_PORT = "port";
	public static final String EXTRA_SECURE = "secure";

	private static final String CHANNEL_ID = "yaris_recording";
	private static final int NOTIFICATION_ID = 4711;
	/** his battery rule: the notification which says the app stopped by itself */
	private static final int STOPPED_NOTIFICATION_ID = 4712;
	private static final long TICK_MS = 1000L;
	/** safety timeout on the wake lock, in case the service is killed */
	private static final long WAKE_LOCK_TIMEOUT_MS = 3L * 60L * 60L * 1000L;

	/** the screen currently attached, if any */
	private static volatile Handler uiHandler;
	/** the running service, if any */
	private static volatile TripService instance;

	/** decides whether the recorder keeps live data running and the trip waits */
	private final ServiceSupervisor supervisor = new ServiceSupervisor();

	/** the protocol name is asked for once the adapter has set itself up */
	private final ProtocolQuery protocolQuery = new ProtocolQuery();

	/** a connection whose setup never finishes is started again */
	private final SetupRestart setupRestart = new SetupRestart();

	/** one owner for every adapter reset and its time */
	private final AdapterSetup adapterSetup = new AdapterSetup();

	/** how long a demo code read may hold the live data back */
	private static final long DEMO_SERVICE_LIMIT_MS = 3000L;

	/** the demo PID list is loaded once per run */
	private boolean demoPidsLoaded;

	private HandlerThread workerThread;
	private Handler serviceHandler;
	private CommService comm;
	private CommService.MEDIUM connectedMedium;
	private String connectedAddress;
	private TripRecorder recorder;
	private boolean demoMode;
	private String deviceName;
	private String lastNotificationText = "";
	private Intent lastRequest;
	private long connectedSinceMs = -1L;
	private PowerManager.WakeLock wakeLock;
	/** the link state the service saw last, for the setup decision */
	private LinkPolicy.Link lastLink = LinkPolicy.Link.OFFLINE;

	private final ReconnectPolicy reconnectPolicy = new ReconnectPolicy();
	private final SlowModePolicy slowModePolicy = new SlowModePolicy();

	/** forwards connection messages to the screen and keeps its own copy */
	private final Handler router = new Handler(Looper.getMainLooper())
	{
		@Override
		public void handleMessage(Message msg)
		{
			handleCommMessage(msg);
			Handler ui = uiHandler;
			if (ui != null)
			{
				Message copy = Message.obtain(msg);
				if (copy != null)
				{
					ui.sendMessage(copy);
				}
			}
		}
	};

	private final Runnable ticker = new Runnable()
	{
		@Override
		public void run()
		{
			onTick();
			if (instance != null && serviceHandler != null)
			{
				serviceHandler.postDelayed(this, TICK_MS);
			}
		}
	};

	/* ------------------------------------------------------------------ */
	/* lifecycle                                                          */
	/* ------------------------------------------------------------------ */

	/**
	 * The protocol reports its status as it changes. The one-second tick may miss
	 * ECU_DETECTED, because the screen starts live data at once and the status is
	 * CONNECTED by the time the tick runs, so the setup is remembered here.
	 */
	private final java.beans.PropertyChangeListener statusListener =
		new AdapterSetupWatcher(supervisor);

	/**
	 * His point 1 after b14: a live request the car refused for one PID is written in
	 * the stall log, one line for each PID and connection, and nothing is shown on the
	 * screen for it.
	 */
	private final java.beans.PropertyChangeListener refusedListener =
		new java.beans.PropertyChangeListener()
		{
			@Override
			public void propertyChange(java.beans.PropertyChangeEvent evt)
			{
				if (!ObdProt.PROP_PID_REFUSED.equals(evt.getPropertyName()))
				{
					return;
				}
				Object detail = evt.getNewValue();
				logStall(StallLog.KIND_REFUSED, 0, detail == null ? "" : detail.toString());
			}
		};

	/**
	 * His point 1 after b14: the car is not ready before the engine starts. One line in
	 * the stall log when that begins and one when it ends, and no trip starts while it
	 * lasts, so the trip is the drive and not the waiting.
	 */
	private final java.beans.PropertyChangeListener carReadyListener =
		new java.beans.PropertyChangeListener()
		{
			@Override
			public void propertyChange(java.beans.PropertyChangeEvent evt)
			{
				if (!ObdProt.PROP_CAR_READY.equals(evt.getPropertyName()))
				{
					return;
				}
				if (Boolean.TRUE.equals(evt.getNewValue()))
				{
					logStall(StallLog.KIND_CAR_READY, 0, "the car answers again");
					/* a good answer of the car is the proof that the adapter is set up: after
					   a long silence the status never reached ECU detected again, so the
					   supervisor kept the adapter as not set up and never started the live
					   data, however long the car answered */
					supervisor.noteAdapterSetUp();
					startTripWaitingForCar();
				}
				else
				{
					logStall(StallLog.KIND_CAR_NOT_READY, 0,
						"the car does not answer before the engine starts: one supported-PID "
							+ "request every 2 s, nothing else goes out");
				}
			}
		};

	/** true when the ten minutes ran out and the app stopped by itself */
	private static volatile boolean stoppedByBattery;

	/** @return true when the app stopped because the car gave no answer for ten minutes */
	static boolean isStoppedByBattery()
	{
		return stoppedByBattery;
	}

	/** the user pressed connect: the battery stop is over */
	static void clearStoppedByBattery()
	{
		stoppedByBattery = false;
	}

	/**
	 * His battery rule: ten minutes with no good answer, and the app stops asking and
	 * closes the connection, so a phone left in the car does not keep it awake. It
	 * reconnects again only when he presses connect.
	 */
	private final java.beans.PropertyChangeListener giveUpListener =
		new java.beans.PropertyChangeListener()
		{
			@Override
			public void propertyChange(java.beans.PropertyChangeEvent evt)
			{
				if (!ObdProt.PROP_CAR_GIVEN_UP.equals(evt.getPropertyName()))
				{
					return;
				}
				logStall(StallLog.KIND_CAR_NOT_READY, 0,
					"ten minutes with no answer: the app stops asking and closes the "
						+ "connection, so the car can sleep");
				stoppedByBattery = true;
				disablePlanner();
				showStoppedNotification();
				if (recorder != null && recorder.isRecording())
				{
					/* his point 6: the trip ends at its last good answer, so its duration
					   never contains the waiting time */
					long endMs = ObdProt.readiness().lastGoodAnswerMs();
					recorder.getLogic().endNow(endMs > 0L ? endMs : System.currentTimeMillis(),
						TripLogic.REASON_CONNECTION_LOST);
				}
				stopConnection();
				stopSelf();
			}
		};

	@Override
	public void onCreate()
	{
		super.onCreate();
		instance = this;
		CommService.elm.addPropertyChangeListener(statusListener);
		CommService.elm.addPropertyChangeListener(refusedListener);
		CommService.elm.addPropertyChangeListener(carReadyListener);
		CommService.elm.addPropertyChangeListener(giveUpListener);
		workerThread = new HandlerThread("yaris-trip");
		workerThread.start();
		serviceHandler = new Handler(workerThread.getLooper());
		createChannel();
		Log.i(TAG, "service created");
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId)
	{
		if (intent == null || intent.getAction() == null)
		{
			// a restart with nothing to do must not leave an empty service behind
			stopSelf();
			return START_NOT_STICKY;
		}
		startForegroundSafely(getString(R.string.yaris_notif_waiting));
		final Intent request = intent;
		serviceHandler.post(new Runnable()
		{
			@Override
			public void run()
			{
				handleAction(request);
			}
		});
		return START_NOT_STICKY;
	}

	@Override
	public void onDestroy()
	{
		Log.i(TAG, "service destroyed");
		/* his point 7 after b14: every listener this service added is removed again.
		   The car ready and the give up listeners stayed, so an old service could write
		   its own lines and start its own recorder after it had ended. */
		CommService.elm.removePropertyChangeListener(statusListener);
		CommService.elm.removePropertyChangeListener(refusedListener);
		CommService.elm.removePropertyChangeListener(carReadyListener);
		CommService.elm.removePropertyChangeListener(giveUpListener);
		// his point 7: a trip which waited for its car does not wait after the end
		tripWaitingForCar = false;
		if (serviceHandler != null)
		{
			serviceHandler.removeCallbacks(ticker);
		}
		releaseWakeLock();
		disablePlanner();
		final TripRecorder current = recorder;
		recorder = null;
		if (serviceHandler != null)
		{
			serviceHandler.post(new Runnable()
			{
				@Override
				public void run()
				{
					stopConnection();
					if (current != null)
					{
						current.stop();
					}
				}
			});
		}
		if (workerThread != null)
		{
			workerThread.quitSafely();
			workerThread = null;
		}
		serviceHandler = null;
		instance = null;
		super.onDestroy();
	}

	@Override
	public IBinder onBind(Intent intent)
	{
		return null;
	}

	private void handleAction(Intent intent)
	{
		String action = intent.getAction();
		if (ACTION_CONNECT.equals(action))
		{
			/* he pressed connect: the ten minutes start again here and only here, and
			   the battery stop is over. His point 2 after the eight: the app's own
			   reconnect does neither. */
			ObdProt.readiness().reset();
			stoppedByBattery = false;
			startConnection(intent, false);
		}
		else if (ACTION_DEMO.equals(action))
		{
			startDemoRecording();
		}
		else if (ACTION_DISCONNECT.equals(action))
		{
			stopConnection();
			stopSelf();
		}
		else if (ACTION_STOP_RECORDING.equals(action))
		{
			stopRecordingByUser();
		}
		else if (ACTION_MARK_NOW.equals(action))
		{
			markNow();
		}
	}

	/* ------------------------------------------------------------------ */
	/* static helpers used by the screen                                  */
	/* ------------------------------------------------------------------ */

	/** attach a screen so connection messages reach it */
	public static void setUiHandler(Handler handler)
	{
		uiHandler = handler;
	}

	/** detach a screen, but only if it is still the one attached */
	public static void clearUiHandler(Handler handler)
	{
		if (handler != null && uiHandler == handler)
		{
			uiHandler = null;
		}
	}

	public static boolean isRunning()
	{
		return instance != null;
	}

	/**
	 * Mark the moment now. A screen or the notification calls this; the mark is
	 * written on the service thread, at once and never with the reading buffer.
	 *
	 * @param context a context
	 * @return true when a trip is recording and the moment was marked
	 */
	public static boolean requestMark(Context context)
	{
		if (instance == null || instance.recorder == null || !instance.recorder.isRecording())
		{
			return false;
		}
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_MARK_NOW);
		context.startService(intent);
		return true;
	}

	/** mark the moment on the service thread */
	private void markNow()
	{
		if (recorder == null || !recorder.isRecording())
		{
			return;
		}
		recorder.addManualMark(System.currentTimeMillis());
		// a short confirmation in the notification, and nothing else changes
		updateNotification(getString(R.string.graph_mark_now));
	}

	/** true while a car is connected whose fingerprint matches no car or several */
	private static volatile boolean carQuestionPending;
	/** the fingerprint of the car which just connected, kept for the answer */
	private static volatile String carQuestionFingerprint;
	/** how long the fingerprint waits for the answers before it gives up */
	private static final long FINGERPRINT_WAIT_MS = 20000L;

	/** what this connection remembers about the car */
	private final CarSession carSession = new CarSession();
	/** the trip the answer belongs to, so a new trip clears it */
	private long seenTripId;
	/** when the fingerprint was first attempted, so it cannot wait forever */
	private long fingerprintFirstTryMs;

	/** a new connection starts with nothing remembered about the car */
	private void resetCarFingerprint()
	{
		SupportedPids.reset();
		// only the fingerprint of this connection is forgotten: the car of the trip
		// which is running is still known, and the question is in the database
		carSession.clearTaken();
		fingerprintFirstTryMs = 0L;
		// the question is not a part of the connection: it is kept in the database
		// and outlives the disconnect, so it is not cleared here
		carQuestionFingerprint = "";
	}

	/** @return true when the pages must ask "which car is this?" */
	public static boolean isCarQuestionPending()
	{
		return carQuestionPending;
	}

	/**
	 * A page has read the open questions: the flag follows them, so a question
	 * which survived a restart is shown and one which was answered is not.
	 *
	 * @param pending true when the database still holds an open question
	 */
	static void setCarQuestionPending(boolean pending)
	{
		carQuestionPending = pending;
	}

	/**
	 * Keep the question in the database: a disconnect, a restart or a switched off
	 * phone must not lose it, or the trip stays on the wrong car for ever.
	 */
	private static void rememberQuestion(TripStore store, long tripId, String fingerprint)
	{
		if (store == null || tripId <= 0L)
		{
			return;
		}
		try
		{
			CarQuestion open = store.openCarQuestions();
			open.add(tripId, store.getTripStartedMs(), fingerprint);
			store.saveCarQuestions(open);
		}
		catch (TripStore.Unavailable failure)
		{
			Log.w(TAG, "the car question could not be saved: " + failure.getMessage());
		}
	}

	/**
	 * @param store the store
	 * @param tripId the trip which was answered
	 */
	private static void forgetQuestion(TripStore store, long tripId)
	{
		if (store == null || tripId <= 0L)
		{
			return;
		}
		try
		{
			CarQuestion open = store.openCarQuestions();
			open.remove(tripId);
			store.saveCarQuestions(open);
			carQuestionPending = !open.isEmpty();
		}
		catch (TripStore.Unavailable failure)
		{
			Log.w(TAG, "the car question could not be cleared: " + failure.getMessage());
		}
	}

	/** @return the fingerprint of the car which asked, may be empty */
	public static String carQuestionFingerprint()
	{
		return carQuestionFingerprint == null ? "" : carQuestionFingerprint;
	}

	/**
	 * He answered which car it is: the running trip moves to it, the pages show it,
	 * and the car remembers what it answered.
	 *
	 * @param carId the car he chose
	 */
	public static boolean answerCarQuestion(long carId, long tripId, CarAnswerStore store)
	{
		TripService service = instance;
		TripRecorder current = service == null ? null : service.recorder;
		if (current != null)
		{
			return service.applyCarAnswer(carId, tripId);
		}
		// at home there is no service and no recorder: the page's own store answers,
		// with the same work the service does
		if (store == null || carId <= 0L || tripId <= 0L)
		{
			return false;
		}
		try
		{
			CarAnswer.Result result = CarAnswer.apply(store, tripId, carId);
			carQuestionPending = result.more;
			return result.moved;
		}
		catch (TripStore.Unavailable failure)
		{
			// the question stays and the page says why
			Log.w(TAG, "the car question could not be answered: " + failure.getMessage());
			return false;
		}
	}

	/**
	 * His A after b14: the car a new trip is written under is the one the fingerprint
	 * recognised, and no car at all while it recognised none. The car which was chosen last
	 * is never used, because that is how his Honda trips were saved under the BMW.
	 *
	 * @param recognisedCarId the car the fingerprint matched, 0 when it matched none
	 * @return the car of the trip, 0 while it is not known
	 */
	static long tripCarId(long recognisedCarId)
	{
		return recognisedCarId > 0L ? recognisedCarId : 0L;
	}

	/**
	 * @return the engine computer's address by the one shared rule, or empty
	 */
	static String engineAddress(java.util.List<String> addresses)
	{
		// his A after b14: the same rule as EcuChoice, so a car whose engine is 18DAF111
		// is recognised instead of being left without an address
		return EcuAddress.engine(addresses);
	}

	/**
	 * His point 4 after b14: the car cannot be recognised for a reason which may still pass -
	 * the protocol, the 0100 answer or the fingerprint itself is missing. Until the wait is
	 * over the recognition is tried again; after it he is asked, as he asked for.
	 */
	private void noFingerprintYet()
	{
		if (FingerprintWait.askNow(System.currentTimeMillis(), fingerprintFirstTryMs))
		{
			carSession.markTaken();
			askWhichCar("");
			return;
		}
		carSession.clearTaken();
	}

	/** build the fingerprint of the car which just connected and act on it */
	private void takeFingerprint()
	{
		String protocol = CommService.elm.getAdapterProtocol();
		if (protocol == null || protocol.trim().length() == 0 || "?".equals(protocol.trim()))
		{
			/* the protocol has not been read yet: nothing is saved with a question mark.
			   His point 4 after b14: after the wait this asks him, instead of trying
			   again for ever. */
			noFingerprintYet();
			return;
		}
		String address = engineAddress(SupportedPids.addresses());
		String[] answers = new String[CarFingerprint.PIDS.length];
		for (int i = 0; i < answers.length; i++)
		{
			answers[i] = address.length() == 0 ? null
				: SupportedPids.answer(CarFingerprint.PIDS[i], address);
		}
		if (answers[0] == null)
		{
			// without the 0100 answer of the engine computer there is no fingerprint
			noFingerprintYet();
			return;
		}
		String fingerprint = CarFingerprint.of(protocol, answers);
		if (fingerprint == null)
		{
			// his point 4: this one used to return silently, so nothing was ever asked
			noFingerprintYet();
			return;
		}
		TripRecorder current = recorder;
		if (current == null)
		{
			return;
		}
		TripStore store = current.getStore();
		CarChoice choice = CarChoice.of(store.carsMatching(fingerprint));
		long tripId = store.getTripId();
		long tripCarId = carSession.isAnswered(tripId) ? store.carIdOfTrip(tripId) : 0L;
		int action = CarChange.of(tripCarId, choice.asks(), choice.carId);
		if (action == CarChange.NEW_TRIP)
		{
			// a clearly different car under the adapter: this trip belongs to the old
			// one, so it ends here and the next trip starts on the new car
			Log.i(TAG, "the car changed under the trip: the trip ends and a new one starts");
			current.endTripNow(System.currentTimeMillis(), TripLogic.REASON_CAR_CHANGED);
			// his point 3: the next trip belongs to the car which is recognised then, or
			// to none until he answers, never to the car of the trip which just ended
			current.clearTripCar();
			carSession.reset();
			return;
		}
		if (action == CarChange.KEEP)
		{
			// the car of this trip is known and the answer is still the same one: a
			// reset in the middle of a trip must not ask again
			return;
		}
		if (action == CarChange.ASK)
		{
			askWhichCar(fingerprint);
			return;
		}
		// the car was recognised: a question an earlier session saved for this trip
		// is settled now and must not be asked again
		forgetQuestion(store, tripId);
		applyCar(store, tripId, choice.carId, fingerprint);
	}

	/**
	 * His A after b14: ask which car this is, and keep asking until he answers. The trip
	 * belongs to no car meanwhile, so nothing is written under the car chosen last.
	 *
	 * @param fingerprint what the car answered, empty when it could not be recognised
	 */
	private void askWhichCar(String fingerprint)
	{
		TripService service = instance;
		if (service == null || service.recorder == null)
		{
			return;
		}
		TripStore store = service.recorder.getStore();
		long tripId = store.getTripId();
		carQuestionFingerprint = fingerprint;
		carQuestionPending = true;
		rememberQuestion(store, tripId, fingerprint);
	}

	/**
	 * @param carId the car which was recognised or chosen
	 * @param tripId the trip the question was asked for, 0 for the running one
	 */
	private boolean applyCarAnswer(long carId, long tripId)
	{
		TripRecorder current = recorder;
		if (current == null)
		{
			return false;
		}
		TripStore store = current.getStore();
		// the question belongs to the trip it was asked for, which may be an older
		// one: a question which survived a restart must move that trip, not this one
		long target = tripId > 0L ? tripId : store.getTripId();
		CarAnswer.Result result;
		try
		{
			result = CarAnswer.apply(store, target, carId);
		}
		catch (TripStore.Unavailable failure)
		{
			Log.w(TAG, "the car question could not be answered: " + failure.getMessage());
			return false;
		}
		if (result.running)
		{
			// his point 3: the answer is this connection's car, so the trips which start
			// from now belong to it
			if (current != null)
			{
				current.setTripCarId(tripCarId(carId));
			}
			LiveValues.setCarId(carId);
			PollPlanner.setPairEnabled(CarProfile.hasThrottleSensorDifference(carId));
			carSession.markAnswered(target);
		}
		carQuestionPending = result.more;
		return result.moved;
	}

	/** the trip moves to the car, the pages show it, and it remembers the answer */
	private void applyCar(TripStore store, long tripId, long carId, String fingerprint)
	{
		store.moveTripToCar(tripId, carId);
		if (recorder != null)
		{
			// the next trip is written under this car, and until a car is known under none
			recorder.setTripCarId(tripCarId(carId));
		}
		store.setSelectedCarId(carId);
		LiveValues.setCarId(carId);
		// the second throttle sensor and its difference belong to the Yaris: on another
		// car PID 47 leaves the fast group at once, it does not wait for a reconnect
		PollPlanner.setPairEnabled(CarProfile.hasThrottleSensorDifference(carId));
		if (tripId == store.getTripId())
		{
			// an older trip which was answered is not the trip which is recording
			carSession.markAnswered(tripId);
		}
		if (fingerprint != null && fingerprint.length() > 0)
		{
			store.setCarFingerprint(carId, fingerprint);
		}
	}

	public static boolean isRecording()
	{
		TripService service = instance;
		return service != null && service.recorder != null && service.recorder.isRecording();
	}

	/**
	 * What the cockpit shows of the running trip. It only reads a published
	 * snapshot: no lock, no database, nothing that can wait on the recorder.
	 *
	 * @return the snapshot, or an empty one when nothing is running
	 */
	public static TripSnapshot snapshot()
	{
		TripService service = instance;
		if (service == null || service.recorder == null)
		{
			return TripSnapshot.EMPTY;
		}
		return service.recorder.published();
	}

	/** @return true while the link is up but the live answers have stopped */
	public static boolean isLiveDataStalled()
	{
		return liveDataStalled;
	}

	/**
	 * @return true while the link is up but the adapter is still setting itself up,
	 *         ten seconds after the connection
	 */
	public static boolean isSetupSlow()
	{
		return setupSlow;
	}

	public static TripService getInstance()
	{
		return instance;
	}

	/** ask the running service to repeat the current connection state to the screen */
	public static void requestState()
	{
		TripService service = instance;
		if (service != null)
		{
			service.sendStateToUi();
		}
	}

	/**
	 * A foreground service of type connectedDevice needs a qualifying permission
	 * on Android 12 and later, so the connection is only started when the
	 * Bluetooth permission is actually granted.
	 *
	 * @return true when the service may be started for this medium
	 */
	/**
	 * @return true when the running recorder is recording demo data
	 */
	public static boolean isDemoRecording()
	{
		TripService service = instance;
		return service != null && service.demoMode;
	}

	public static boolean canStart(Context context, CommService.MEDIUM medium)
	{
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
			&& (medium == CommService.MEDIUM.BLUETOOTH || medium == CommService.MEDIUM.BLE))
		{
			return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
				== PackageManager.PERMISSION_GRANTED;
		}
		return true;
	}

	/**
	 * open a connection through the service
	 *
	 * @return true when the service was started
	 */
	public static boolean connect(Context context, CommService.MEDIUM medium, String address,
	                              int port, boolean secure)
	{
		if (!canStart(context, medium))
		{
			Log.w(TAG, "missing permission for " + medium + ", not starting the service");
			return false;
		}
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_CONNECT);
		intent.putExtra(EXTRA_MEDIUM, medium.name());
		intent.putExtra(EXTRA_ADDRESS, address);
		intent.putExtra(EXTRA_PORT, port);
		intent.putExtra(EXTRA_SECURE, secure);
		ContextCompat.startForegroundService(context, intent);
		return true;
	}

	/** start recording Demo mode data into the demo database */
	public static void startDemoRecording(Context context)
	{
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_DEMO);
		ContextCompat.startForegroundService(context, intent);
	}

	/** close the connection and stop the service, only when it is running */
	public static void disconnect(Context context)
	{
		if (!isRunning())
		{
			// never start the service just to stop it
			return;
		}
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_DISCONNECT);
		ContextCompat.startForegroundService(context, intent);
	}

	/* ------------------------------------------------------------------ */
	/* connection                                                         */
	/* ------------------------------------------------------------------ */

	private void startConnection(Intent intent, boolean force)
	{

		String mediumName = intent.getStringExtra(EXTRA_MEDIUM);
		String address = intent.getStringExtra(EXTRA_ADDRESS);
		int port = intent.getIntExtra(EXTRA_PORT, 0);
		boolean secure = intent.getBooleanExtra(EXTRA_SECURE, false);

		if (!force && isConnectionAlive()
			&& connectedMedium != null && connectedMedium.name().equals(mediumName)
			&& (address == null ? connectedAddress == null : address.equals(connectedAddress)))
		{
			Log.i(TAG, "connection already open, reusing it");
			return;
		}

		stopConnection();
		// nothing from the previous link may be shown as a live reading
		LiveValues.clear();
		recovery.reset();
		stallFacts.reset();
		liveAskedAgainMs = 0L;
		previousService = -1;
		demoMode = false;
		connectedSinceMs = -1L;
		// a new connection sets the adapter up again
		supervisor.resetAdapter(System.currentTimeMillis());
		protocolQuery.reset();
		resetCarFingerprint();
		setupRestart.reset();
		lastRequest = new Intent(intent);
		ensureRecorder(false);
		if (recorder != null)
		{
			// his point 3 after b14: a new connection starts under no car, so the trip
			// which begins here is never written under the car of the connection before
			recorder.clearTripCar();
		}
		CommService.elm.clearAdapterProtocol();

		try
		{
			CommService.MEDIUM medium = CommService.MEDIUM.valueOf(mediumName);
			CommService.medium = medium;
			connectedMedium = medium;
			connectedAddress = address;
			switch (medium)
			{
				case BLUETOOTH:
				{
					BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
					if (adapter == null)
					{
						Log.w(TAG, "no bluetooth adapter");
						return;
					}
					BluetoothDevice device = adapter.getRemoteDevice(address);
					deviceName = device.getName();
					comm = new BtCommService(getApplicationContext(), router);
					comm.connect(device, secure);
					break;
				}
				case BLE:
				{
					BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
					if (adapter == null)
					{
						Log.w(TAG, "no bluetooth adapter");
						return;
					}
					BluetoothDevice device;
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
					{
						device = adapter.getRemoteLeDevice(address, BluetoothDevice.ADDRESS_TYPE_PUBLIC);
					}
					else
					{
						device = adapter.getRemoteDevice(address);
					}
					deviceName = device.getName();
					comm = new BleCommService(getApplicationContext(), router);
					comm.connect(device, secure);
					break;
				}
				case NETWORK:
					deviceName = address;
					comm = new NetworkCommService(getApplicationContext(), router);
					((NetworkCommService) comm).connect(address, port);
					break;
				case USB:
					deviceName = "USB";
					comm = new UsbCommService(getApplicationContext(), router);
					comm.connect(UsbDeviceListActivity.selectedPort, true);
					break;
				default:
					Log.w(TAG, "unsupported medium " + medium);
					break;
			}
			Log.i(TAG, "connecting over " + medium);
		}
		catch (Exception ex)
		{
			Log.w(TAG, "connect failed", ex);
		}
	}

	private void startDemoRecording()
	{
		// a screen created again connects to the demo which is already running:
		// the recording is not started a second time
		if (demoMode && DemoRunner.isRunning())
		{
			return;
		}
		// a real connection must be closed before demo data is recorded
		stopConnection();
		LiveValues.clear();
		recovery.reset();
		stallFacts.reset();
		liveAskedAgainMs = 0L;
		previousService = -1;
		demoMode = true;
		demoPidsLoaded = false;
		// demo data is played by the protocol itself, so the setup is done here
		supervisor.resetAdapter(System.currentTimeMillis());
		protocolQuery.reset();
		resetCarFingerprint();
		setupRestart.reset();
		// nothing of the previous link may be reused by a later reconnect
		lastRequest = null;
		reconnectPolicy.reset();
		lastLink = LinkPolicy.Link.CONNECTED;
		CommService.medium = CommService.MEDIUM.DEMO;
		connectedSinceMs = System.currentTimeMillis();
		ensureRecorder(true);
		updateNotification(getString(R.string.yaris_notif_waiting));
		startTicker();
	}

	/**
	 * open the recorder for this mode, closing the old one when the mode changed
	 * so demo readings can never reach the real database or the other way round
	 */
	private void ensureRecorder(boolean demo)
	{
		if (recorder != null && !YarisStorage.shouldReplaceRecorder(recorder.isDemo(), demo))
		{
			return;
		}
		if (recorder != null)
		{
			recorder.stop();
			recorder = null;
			disablePlanner();
		}
		recorder = new TripRecorder(getApplicationContext(), demo);
		recorder.setEndListener(this);
		recorder.setAdapterName(deviceName);
		if (!ObdProt.isCarReady())
		{
			/* his point 1 after b14: the adapter is connected but the car does not answer
			   yet, so the trip waits for it: a trip which starts now would be the waiting */
			tripWaitingForCar = true;
			startTicker();
			startCleanup();
			return;
		}
		recorder.start();
		enablePlanner();
		startTicker();
		startCleanup();
	}

	/** true while a trip is open but the car has not answered yet */
	private boolean tripWaitingForCar;

	/** start the trip which waited for the car, once the car answers */
	private void startTripWaitingForCar()
	{
		if (!tripWaitingForCar || recorder == null)
		{
			return;
		}
		tripWaitingForCar = false;
		recorder.start();
		enablePlanner();
		startTicker();
		startCleanup();
	}

	/**
	 * The poll planner reorders the very first request, so it is only switched on
	 * while a recorder is running and is reset both ways: nothing else in the app
	 * may inherit a different order.
	 */
	private void enablePlanner()
	{
		PollPlanner.reset();
		PollPlanner.setEnabled(true);
		// the car which is chosen now decides whether PID 47 is a fast reading
		PollPlanner.setPairEnabled(CarProfile.hasThrottleSensorDifference(
			selectedCarIdForPlanner()));
		// a chart or dashboard selection must not take the trip readings away
		int[] fixed = ObdProt.getFixedPidCodes();
		if (fixed.length > 0)
		{
			ObdProt.setFixedPid(TripPids.merge(fixed));
		}
	}

	/** @return the car the pages show, 0 when none is known */
	private long selectedCarIdForPlanner()
	{
		try
		{
			return recorder == null ? 0L : recorder.getStore().selectedCarId();
		}
		catch (TripStore.Unavailable failure)
		{
			return 0L;
		}
	}

	/** back to the original round robin order, including after an error */
	private void disablePlanner()
	{
		PollPlanner.setEnabled(false);
	}

	private void startTicker()
	{
		if (serviceHandler == null)
		{
			return;
		}
		serviceHandler.removeCallbacks(ticker);
		serviceHandler.postDelayed(ticker, TICK_MS);
	}

	private boolean isConnectionAlive()
	{
		if (comm == null)
		{
			return false;
		}
		CommService.STATE state = comm.getState();
		return state == CommService.STATE.CONNECTED || state == CommService.STATE.CONNECTING;
	}

	private void stopConnection()
	{
		// the adapter setup belongs to the connection which just ended, and so does
		// the message about it: a stale one must not stay on a page for ever
		recovery.reset();
		stallFacts.reset();
		liveAskedAgainMs = 0L;
		previousService = -1;
		supervisor.resetAdapter(System.currentTimeMillis());
		protocolQuery.reset();
		resetCarFingerprint();
		setupRestart.reset();
		if (comm != null)
		{
			try
			{
				comm.stop();
			}
			catch (Exception ex)
			{
				Log.w(TAG, "stop failed", ex);
			}
			comm = null;
		}
		connectedMedium = null;
		connectedAddress = null;
		connectedSinceMs = -1L;
	}

	private void retryConnection()
	{
		if (lastRequest == null)
		{
			return;
		}
		Log.i(TAG, "retrying the adapter connection, attempt " + reconnectPolicy.getAttempts());
		stopConnection();
		/* his point 2 after the eight: this is the app's own retry, not his press on
		   connect, so the ten minutes of the waiting are not started again here. */
		startConnection(lastRequest, true);
	}

	private void stopRecordingByUser()
	{
		disablePlanner();
		if (recorder != null && recorder.isRecording())
		{
			recorder.getLogic().endNow(System.currentTimeMillis(),
				TripLogic.REASON_STOPPED_BY_USER);
		}
		stopConnection();
		stopSelf();
	}

	/* ------------------------------------------------------------------ */
	/* messages and ticks                                                 */
	/* ------------------------------------------------------------------ */

	private void handleCommMessage(Message msg)
	{
		if (msg.what == MainActivity.MESSAGE_STATE_CHANGE && msg.obj instanceof CommService.STATE)
		{
			final CommService.STATE state = (CommService.STATE) msg.obj;
			final boolean connected = state == CommService.STATE.CONNECTED;
			final LinkPolicy.Link nextLink = linkOf(state);
			// the adapter is set up by the service, so it also happens when no
			// screen is open; a reattached screen is not a new connection
			final boolean setUpAdapter = LinkPolicy.needsAdapterSetup(false, lastLink, nextLink);
			lastLink = nextLink;
			if (setUpAdapter)
			{
				Log.i(TAG, "new connection, setting the adapter up");
				CommService.elm.reset();
			}
			if (connected)
			{
				connectedSinceMs = System.currentTimeMillis();
				reconnectPolicy.reset();
			}
			else if (state == CommService.STATE.OFFLINE)
			{
				connectedSinceMs = -1L;
			}
			if (serviceHandler != null)
			{
				serviceHandler.post(new Runnable()
				{
					@Override
					public void run()
					{
						if (recorder != null)
						{
							recorder.onConnection(connected, System.currentTimeMillis());
						}
					}
				});
			}
			if (!connected)
			{
				// his K5 review, item 11: the next connection knows no car yet
				LiveValues.forgetCar();
				updateNotification(getString(R.string.yaris_notif_disconnected));
			}
		}
		else if (msg.what == MainActivity.MESSAGE_DEVICE_NAME && msg.getData() != null)
		{
			deviceName = msg.getData().getString(MainActivity.DEVICE_NAME);
			if (recorder != null)
			{
				recorder.setAdapterName(deviceName);
			}
		}
	}

	/** the plain link state of a protocol state */
	private static LinkPolicy.Link linkOf(CommService.STATE state)
	{
		if (state == CommService.STATE.CONNECTED)
		{
			return LinkPolicy.Link.CONNECTED;
		}
		if (state == CommService.STATE.CONNECTING)
		{
			return LinkPolicy.Link.CONNECTING;
		}
		return LinkPolicy.Link.OFFLINE;
	}

	/** the protocol state of a plain link state */
	private static CommService.STATE commStateOf(LinkPolicy.Link link)
	{
		switch (link)
		{
			case CONNECTED:
				return CommService.STATE.CONNECTED;
			case CONNECTING:
				return CommService.STATE.CONNECTING;
			default:
				return CommService.STATE.OFFLINE;
		}
	}

	private void sendStateToUi()
	{
		Handler ui = uiHandler;
		if (ui == null)
		{
			return;
		}
		LinkPolicy.Link link = (comm == null) ? lastLink : linkOf(comm.getState());
		// demo mode has no comm object but it is running: never show it offline
		LinkPolicy.Link shown = LinkPolicy.stateToShow(demoMode, link);
		Message msg = ui.obtainMessage(MainActivity.MESSAGE_STATE_DISPLAY, commStateOf(shown));
		ui.sendMessage(msg);
	}

	private void askForProtocol()
	{
		try
		{
			CommService.elm.sendCommand(ElmProt.CMD.GETPROT, 0);
		}
		catch (Exception ex)
		{
			Log.d(TAG, "protocol query failed: " + ex.getMessage());
		}
	}

	private void onTick()
	{
		long now = System.currentTimeMillis();
		if (recorder == null)
		{
			return;
		}
		recorder.setProtocolName(CommService.elm.getAdapterProtocol());
		// the adapter's own answer is not a reading: it is asked for once the
		// setup has finished, never in the middle of it
		if (!demoMode && protocolQuery.take(supervisor.isAdapterSetUp()))
		{
			askForProtocol();
		}
		// once the setup has finished, the answers to 0100, 0120 and 0140 are in:
		// they are what tells this car from the others on the same adapter
		// the database did not open: live data keeps coming and the pages work, only
		// the recording is off, so the check must not return before the link is kept
		boolean database = !TripStore.isUnavailable();
		if (database)
		{
			long tripNow = recorder.getStore().getTripId();
			if (tripNow != seenTripId)
			{
				// a new trip starts with no answer: the car of the trip before it is not
				// this trip's car, so the question may be asked again for this one
				seenTripId = tripNow;
				carSession.reset();
			}
		}
		if (database && !demoMode && !carSession.isTaken() && supervisor.isAdapterSetUp())
		{
			long nowMs = System.currentTimeMillis();
			if (fingerprintFirstTryMs == 0L)
			{
				fingerprintFirstTryMs = nowMs;
			}
			if (SupportedPids.any())
			{
				carSession.markTaken();
				takeFingerprint();
			}
			else if (nowMs - fingerprintFirstTryMs > FINGERPRINT_WAIT_MS)
			{
				// the answers never came: no fingerprint is invented for this car
				carSession.markTaken();
				/* his A after b14: a car which cannot be recognised at all is asked about,
				   never saved under the car which was chosen last. Until he answers, the
				   trip says "Car not known yet". */
				askWhichCar("");
			}
		}
		keepLiveData(now);
		try
		{
			// the recorder ticks without a database too: the pages and the notification
			// keep following the readings while the recording is off
			recorder.tick(now);
			applyPollMode(now);
			updateWakeLock();
			enforceServiceLimits(now);
			updateNotification(buildStatusText(now));
		}
		catch (TripStore.Unavailable failure)
		{
			// the database went away under the recording: the link and the pages stay
			Log.w(TAG, "the database is not usable: " + failure.getMessage());
		}
	}

	/**
	 * The recorder needs live data, and it needs it without a screen. Upstream
	 * starts service 01 from the screen when the ECU is detected, so a recording
	 * with the screen closed would get no readings at all.
	 * <p>
	 * While another service, such as fault codes, is being read the trip is only
	 * paused: it is not a lost connection and it must not close the trip.
	 */
	/**
	 * The one place which sets the adapter up again, whether the watchdog asked for
	 * it or the setup was stuck. Every restart goes through here, so its time is
	 * known to both: a restart by the watchdog at one second and another by the
	 * setup rule at the next was two resets of the adapter one second apart, and
	 * the next attempt then waited a whole minute.
	 *
	 * @param now the moment of the restart
	 * @param why what asked for it, for the log
	 */
	private void restartAdapterSetup(long now, String why)
	{
		Log.i(TAG, "setting the adapter up again at " + now + ": " + why);
		logStall(why != null && why.contains("restarted by itself")
			? StallLog.KIND_ADAPTER_RESTART : StallLog.KIND_ADAPTER_RESET,
			watchdog.getAttempts(), why);
		setupRestart.onRestart(now);
		adapterSetup.onRestart(now);
		// the page must keep saying that the data is not there: the stalled flag goes
		// off the moment the reset starts, and the setup notice comes ten seconds later
		recovery.onTrouble(ObdProt.getLastLiveAnswerMs());
		// the setup which starts now is not finished: the answers from before it must
		// not let the live data start in the middle of it
		supervisor.resetAdapter(System.currentTimeMillis());
		protocolQuery.reset();
		resetCarFingerprint();
		connectedSinceMs = now;
		// the answers from before the reset are gone: the silence is counted from
		// the end of the new setup, not from a return which is already past
		liveAskedAgainMs = 0L;
		CommService.elm.clearSetupCommandGaveUp();
		CommService.elm.reset();
	}

	/**
	 * One line of the stall log, in the existing app_event table: the time, the
	 * last command, the last answer, whether the setup had finished, the attempt
	 * and how it ended.
	 *
	 * @param kind what happened
	 * @param attempt which attempt this is, 0 when it does not apply
	 * @param how how it ended
	 */
	private void logStall(String kind, int attempt, String how)
	{
		TripRecorder current = recorder;
		if (current == null)
		{
			return;
		}
		try
		{
			boolean setupDone = supervisor.isAdapterSetUp();
			TripStore store = current.getStore();
			String car = store.carName(store.selectedCarId());
			store.logEvent(kind, StallLog.detail(kind, car,
				CommService.elm.lastCommandText(), CommService.elm.lastAnswerText(),
				setupDone, attempt, how));
		}
		catch (RuntimeException e)
		{
			// the log must never stop the link from coming back
			Log.w(TAG, "the stall log could not be written: " + e);
		}
	}

	/** watches the answers themselves, for a link which goes quiet */
	private final StallWatchdog watchdog = new StallWatchdog();

	/** the numbers of the stall which is being logged */
	private final StallFacts stallFacts = new StallFacts();

	/**
	 * When live data was asked for again after another screen had its own service,
	 * 0 when it has not been asked for again since the last answer. The silence of
	 * a return is counted from here, not from the last answer from before he left.
	 */
	private long liveAskedAgainMs;

	/** the service of the tick before, so a return to live data is seen */
	private int previousService = -1;

	/** true while the link is up but the live answers have stopped */
	private static volatile boolean liveDataStalled;

	/**
	 * The data was lost or the adapter is being set up again: the page keeps one
	 * message until a new live answer has arrived.
	 */
	private static final LiveDataPolicy.Recovery recovery = new LiveDataPolicy.Recovery();

	/**
	 * @return true while the data has not come back after a stall or a reset
	 */
	public static boolean isRecovering()
	{
		return recovery.isShown();
	}

	/** true while the link is up and the adapter has not finished its setup */
	private static volatile boolean setupSlow;

	/** true while a cleanup step is posted or running */
	private boolean cleanupRunning;

	/** the stepped cleanup of old readings, driven from this thread */
	private final TripCleanup.Steps cleanupSteps = new TripCleanup.Steps()
	{
		@Override
		public long now()
		{
			return System.currentTimeMillis();
		}

		@Override
		public boolean tripRecording()
		{
			TripRecorder current = recorder;
			return current != null && current.isRecording();
		}

		@Override
		public boolean doneOn(long dayMs)
		{
			return store().cleanupDoneOn(dayMs);
		}

		@Override
		public long lastDoneMs()
		{
			return store().lastCleanupDoneMs();
		}

		@Override
		public long oldestTripToClean(long thresholdMs)
		{
			return store().oldestTripToClean(thresholdMs);
		}

		@Override
		public void cleanOneTrip(long tripId, long thresholdMs)
		{
			store().cleanOneTrip(tripId, thresholdMs);
		}

		@Override
		public void markDone(long dayMs)
		{
			store().markCleanupDone(dayMs);
		}

		private TripStore store()
		{
			TripRecorder current = recorder;
			return current == null ? null : current.getStore();
		}
	};

	/** one step of the cleanup: one trip, then the next step is posted */
	private final Runnable cleanupStep = new Runnable()
	{
		@Override
		public void run()
		{
			cleanupRunning = false;
			if (recorder == null || serviceHandler == null)
			{
				return;
			}
			int next;
			try
			{
				next = new TripCleanup(cleanupSteps).step();
			}
			catch (RuntimeException e)
			{
				Log.w(TAG, "a cleanup step failed: " + e);
				next = TripCleanup.STEP_WAIT;
			}
			switch (next)
			{
				case TripCleanup.STEP_NEXT:
					// the next trip is its own step, so the ticks and the commands
					// run between two of them instead of after the whole cleanup
					postCleanup(0L);
					break;
				case TripCleanup.STEP_WAIT:
					postCleanup(TripCleanup.TRIP_PAUSE_MS);
					break;
				default:
					Log.i(TAG, "the cleanup of old readings is finished");
					break;
			}
		}
	};

	private void postCleanup(long delayMs)
	{
		if (serviceHandler == null)
		{
			return;
		}
		cleanupRunning = true;
		if (delayMs <= 0L)
		{
			serviceHandler.post(cleanupStep);
		}
		else
		{
			serviceHandler.postDelayed(cleanupStep, delayMs);
		}
	}

	/** start the cleanup of old readings, one trip per step, on the trip thread */
	private void startCleanup()
	{
		if (cleanupRunning)
		{
			return;
		}
		postCleanup(0L);
	}

	/** the failed searches, counted rather than written one by one */
	private final StallLog.SearchFailures searchFailures = new StallLog.SearchFailures();

	/** true once the page has said that it is connecting, until the setup finished */
	private volatile boolean setupSlowShown;

	/** what the watchdog decided on the tick before, so a state is logged once */
	private StallWatchdog.Action lastWatchdogAction = StallWatchdog.Action.NONE;

	private void keepLiveData(long now)
	{
		if (!demoMode)
		{
			// An answer and its prompt can both be lost on a slow link. The protocol
			// then waits for a prompt which never comes and sends nothing again, so
			// the tick drops a command which has been on the line too long. It runs
			// here, on the service thread, so it also works with the screen off.
			CommService.elm.tick(now);
		}
		// demo data is played by the protocol itself: there is no adapter to wait for
		boolean linkUp = demoMode || (comm != null && comm.getState() == CommService.STATE.CONNECTED);
		// the remembered setup, not the momentary status: after the setup the status
		// moves on from ECU detected to connected, and the link is still set up
		boolean adapterReady = demoMode || supervisor.isAdapterSetUp()
			|| CommService.elm.getStatus() == ElmProt.STAT.ECU_DETECTED;
		int service = CommService.elm.getService();
		if (service == ObdProt.OBD_SVC_DATA && previousService != ObdProt.OBD_SVC_DATA)
		{
			// he came back to the driving screens: live data is asked for again now,
			// and the silence of the car starts here
			liveAskedAgainMs = now;
		}
		previousService = service;

		boolean setupCommandGaveUp = !demoMode && CommService.elm.hasSetupCommandGivenUp();
		boolean setupStuck = !demoMode && (setupRestart.shouldRestart(linkUp, adapterReady,
			connectedSinceMs, ObdProt.getLastRxMs(), now)
			|| setupRestart.shouldRestartAtOnce(linkUp, adapterReady, setupCommandGaveUp, now));
		if (adapterSetup.shouldRestart(now, linkUp, adapterReady, false, setupStuck))
		{
			// the setup cannot move on by itself, so it starts again from the beginning
			restartAdapterSetup(now, "the setup did not finish");
		}
		// the adapter printed its own start text: it restarted by itself and its
		// setup is gone (echo, headers, spaces, protocol). One second of quiet, then
		// one full setup at once: this restart is the adapter's, so the gap between
		// our own resets does not hold it back.
		// the adapter answered STOPPED until the line could not be recovered: the
		// setup runs again from the beginning
		if (!demoMode && CommService.elm.needsAdapterSetup())
		{
			CommService.elm.clearNeedsAdapterSetup();
			restartAdapterSetup(now, "the line did not come back after STOPPED answers");
		}
		if (!demoMode && CommService.elm.adapterRestartDue(now))
		{
			CommService.elm.clearAdapterRestarted();
			restartAdapterSetup(now, "the adapter restarted by itself");
		}

		if (demoMode)
		{
			// demo data is played at once, so a code read does not need the full wait
			supervisor.setServiceLimitMs(DEMO_SERVICE_LIMIT_MS);
			loadDemoPidList();
		}
		else
		{
			supervisor.setServiceLimitMs(LiveDataPolicy.OTHER_SERVICE_LIMIT_MS);
		}

		/* His K8 follow-up: freeze frame and vehicle information tell the supervisor
		   when they are done - every value asked once, or ten seconds without a new
		   answer - so the live data comes back without the old one minute wait. */
		supervisor.notePageProgress(CommService.elm.hasPageValuesRead(),
			ObdProt.getLastRxMs());

		ServiceSupervisor.Step step = supervisor.update(service,
			!ObdProt.isBusy(), ObdProt.isAnswerComplete(),
			adapterReady, ObdProt.getLastLiveAnswerMs(), linkUp, recorder.isRecording(), now);

		// a different service is a pause, not the end of the trip
		recorder.setPaused(step.pause, now);

		if (!demoMode && !linkUp && recorder != null && recorder.isRecording())
		{
			/* his case 4: a Bluetooth link which is lost while a trip is open counts in
			   the same ten minutes, and a link which comes back without a good answer
			   does not start them again */
			CommService.elm.noteNoAnswer(now);
		}
		if (!demoMode && CarNotReadyRule.recoveryRuns(now))
		{
			/* his point 1 after b14: a car which is not ready is not a stall. Its own
			   line is written once, when the state begins and when it ends.
			   His point 5 after b14: but a car which is only quiet is a stall, and the
			   first two minutes of silence keep b13's recovery in full - the watchdog
			   with its RESET_ADAPTER step, the stall line and "Reconnecting data". */
			watchTheAnswers(linkUp, adapterReady, service, now);
			// the numbers on the page are from before the silence, so they are not
			// live any more: the screens say so instead of showing them frozen
			boolean wasStalled = liveDataStalled;
			liveDataStalled = LiveDataPolicy.isLiveDataStalled(linkUp, adapterReady,
				false, service, ObdProt.getLastLiveAnswerMs(), supervisor.adapterSetUpAtMs(),
				liveAskedAgainMs, now);
			if (liveDataStalled)
			{
				recovery.onTrouble(ObdProt.getLastLiveAnswerMs());
				if (!stallFacts.isStalled())
				{
					// the silence is measured from the last answer of the car, or from
					// the end of the setup when a reset has taken the last answer away
					long silence = stallFacts.onStall(now, ObdProt.getLastLiveAnswerMs(),
						supervisor.adapterSetUpAtMs(), liveAskedAgainMs);
					logStall(StallLog.KIND_STALL, watchdog.getAttempts(),
						"no live answer for " + silence + " ms");
				}
			}
			else
			{
				recovery.onLiveAnswer(ObdProt.getLastLiveAnswerMs());
				if (liveAskedAgainMs > 0L && ObdProt.getLastLiveAnswerMs() > liveAskedAgainMs)
				{
					// an answer came after the return: the silence is counted from it
					liveAskedAgainMs = 0L;
				}
				// "recovered" only when a new answer really arrived, and with the length
				// of the silence which has just ended
				long silence = stallFacts.onAnswer(ObdProt.getLastLiveAnswerMs());
				if (silence != StallFacts.NONE)
				{
					logStall(StallLog.KIND_RECOVERED, watchdog.getAttempts(),
						"live data back after " + silence + " ms of silence");
				}
			}
			// A car which is switched off answers nothing for as long as it is off, and
			// the search is asked again every four seconds: one line for each of those
			// would be a line every four seconds for half an hour. The first failure
			// is written, and the count is written once, when the car answers again.
			int searchLine = searchFailures.update(CommService.elm.getSearchRetries(),
				adapterReady);
			if (searchLine == 1)
			{
				logStall(StallLog.KIND_SEARCH_FAILED, 1, "the car did not answer the search");
			}
			else if (searchLine == 2)
			{
				logStall(StallLog.KIND_SEARCH_FAILED, searchFailures.count(),
					"the car answered again after " + searchFailures.count()
						+ " failed searches");
			}
			// once the page has said that it is connecting, it keeps saying it until
			// the setup has finished: a restart must not make the message vanish for
			// ten seconds while the adapter is still being set up
			if (LiveDataPolicy.isSetupSlow(linkUp, adapterReady, false, connectedSinceMs, now))
			{
				setupSlowShown = true;
			}
			else if (adapterReady)
			{
				setupSlowShown = false;
			}
			setupSlow = setupSlowShown;
		}
		else
		{
			liveDataStalled = false;
			setupSlow = false;
		}

		if (step.startLiveData)
		{
			Log.i(TAG, "asking the adapter for live data");
			liveAskedAgainMs = now;
			CommService.elm.setService(ObdProt.OBD_SVC_DATA, false);
		}
	}

	/**
	 * The answers themselves are watched, not only the command queue: a link can
	 * go quiet with one command on the line and nothing arriving, which is what
	 * happened on 24 Dec. Five seconds without a valid live answer, a second of
	 * quiet, then one request; five, ten and twenty seconds after that, then the
	 * adapter is set up again. The trip stays open, and the missing time stays a
	 * gap: nothing is filled in.
	 */
	private void watchTheAnswers(boolean linkUp, boolean adapterReady, int service, long now)
	{
		StallWatchdog.State state = new StallWatchdog.State();
		state.linkUp = linkUp;
		state.setupDone = adapterReady;
		state.liveService = service == ObdProt.OBD_SVC_DATA;
		state.otherService = service != ObdProt.OBD_SVC_DATA
			&& LiveDataPolicy.isReadingService(service);
		// a return to live data is not a silence: the watchdog starts its ladder
		// from the same moment the page does
		state.lastLiveAnswerMs = Math.max(ObdProt.getLastLiveAnswerMs(), liveAskedAgainMs);
		state.setupDoneAtMs = supervisor.adapterSetUpAtMs();
		state.lastRxMs = ObdProt.getLastRxMs();
		state.commandOutstanding = ObdProt.isCommandOutstanding();
		StallWatchdog.Action action = watchdog.update(state, now);
		if (action == StallWatchdog.Action.NONE && lastWatchdogAction == StallWatchdog.Action.NONE)
		{
			return;
		}
		lastWatchdogAction = action;
		switch (action)
		{
			case WAIT_QUIET:
				Log.i(TAG, "live data stopped, waiting for the line to go quiet");
				break;
			case SEND_ONE:
				boolean sent = CommService.elm.requestOneNow();
				Log.i(TAG, "live data stopped, one request sent at " + now
					+ ", attempt " + watchdog.getAttempts() + ", sent " + sent
					+ ", last answer " + ObdProt.getLastLiveAnswerMs()
					+ ", last received " + ObdProt.getLastRxMs());
				break;
			case RESET_ADAPTER:
				Log.i(TAG, "live data did not come back, setting the adapter up again at "
					+ now + ", last answer " + ObdProt.getLastLiveAnswerMs());
				if (adapterSetup.shouldRestart(now, true, false, true, false))
				{
					restartAdapterSetup(now, "the live answers did not come back");
				}
				break;
			default:
				break;
		}
	}

	/**
	 * The demo plays every PID, but the polled list may still be a screen selection.
	 * Once the demo reported which PIDs it supports, the trip list is fixed to the
	 * full set, so mass air flow and the second throttle reading are there too.
	 */
	private void loadDemoPidList()
	{
		if (demoPidsLoaded)
		{
			return;
		}
		if (!DemoPidList.loadIfSupported(ObdProt.getSupportedPidCodes()))
		{
			// the demo has not answered the supported PID query yet
			return;
		}
		demoPidsLoaded = true;
		Log.i(TAG, "demo PID list loaded");
	}

	/**
	 * Below nine answers per second the adapter is on a slow protocol: the medium
	 * group drops to five seconds and the slow group to thirty. Speed, RPM, MAF,
	 * TP and TP_B stay in the fast group and are never removed.
	 * <p>
	 * Speed, rpm, air flow and both throttle sensors stay in the fast group and
	 * are never removed. A fast reading that has waited 2.5 seconds is served
	 * before anything else, and the readings the pages always show are held at
	 * ten seconds by the planner, so nothing a page shows is left behind even at
	 * three answers per second.
	 */
	private void applyPollMode(long now)
	{
		// before the first reading the rate is zero, which says nothing about the
		// adapter: slow mode only starts once answers are coming in
		if (recorder.getMeter().totalCount() <= 0L)
		{
			slowModePolicy.reset();
			PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
			return;
		}
		boolean slow = slowModePolicy.update(recorder.getMeter().perSecond(now));
		if (slow)
		{
			PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		}
		else
		{
			PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
		}
	}

	private void updateWakeLock()
	{
		if (recorder != null && recorder.isRecording())
		{
			acquireWakeLock();
		}
		else
		{
			releaseWakeLock();
		}
	}

	private void acquireWakeLock()
	{
		if (wakeLock == null)
		{
			PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
			if (powerManager == null)
			{
				return;
			}
			wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YarisMonitor:trip");
			wakeLock.setReferenceCounted(false);
		}
		if (!wakeLock.isHeld())
		{
			wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
		}
	}

	private void releaseWakeLock()
	{
		if (wakeLock != null && wakeLock.isHeld())
		{
			wakeLock.release();
		}
	}

	/** stop retrying, and stop the service, when there is nothing left to record */
	private void enforceServiceLimits(long now)
	{
		boolean recording = recorder.isRecording();
		CommService.STATE state = (comm == null) ? CommService.STATE.NONE : comm.getState();
		boolean connected = state == CommService.STATE.CONNECTED;
		boolean connecting = state == CommService.STATE.CONNECTING;

		if (recording)
		{
			// keep the trip alive: try the adapter again during the grace period
			if (LinkPolicy.reconnectAllowed(demoMode, true, linkOf(state))
				&& reconnectPolicy.shouldRetry(true, connected, connecting, now))
			{
				reconnectPolicy.onAttempt(now);
				retryConnection();
			}
			return;
		}
		if (connecting)
		{
			return;
		}
		if (ServicePolicy.shouldStopAfterFailure(false, false) && state == CommService.STATE.OFFLINE)
		{
			Log.i(TAG, "connection failed and no trip is open, stopping");
			stopConnection();
			stopSelf();
			return;
		}
		if ((connected || demoMode)
			&& ServicePolicy.shouldStop(true, false, connectedSinceMs, now))
		{
			Log.i(TAG, "no trip started in time, releasing the adapter");
			stopConnection();
			stopSelf();
		}
	}

	private String buildStatusText(long now)
	{
		StringBuilder text = new StringBuilder();
		if (recorder.isRecording())
		{
			text.append(getString(R.string.yaris_notif_recording));
		}
		else
		{
			text.append(getString(R.string.yaris_notif_waiting));
		}
		String protocol = CommService.elm.getAdapterProtocol();
		if (protocol != null)
		{
			text.append(" | ").append(protocol);
		}
		text.append(String.format(" | %.1f/s", Double.valueOf(recorder.getMeter().perSecond(now))));
		if (slowModePolicy.isSlow())
		{
			text.append(" | ").append(getString(R.string.yaris_notif_slow));
		}
		return text.toString();
	}

	@Override
	public void onTripClosed(long timestampMs, String reason)
	{
		// a finished trip releases the adapter, so it is not left connected
		// with the engine off
		if (serviceHandler == null)
		{
			return;
		}
		serviceHandler.post(new Runnable()
		{
			@Override
			public void run()
			{
				stopConnection();
				stopSelf();
			}
		});
	}

	/* ------------------------------------------------------------------ */
	/* notification                                                       */
	/* ------------------------------------------------------------------ */

	private void createChannel()
	{
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
		{
			NotificationManager manager = getSystemService(NotificationManager.class);
			if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null)
			{
				NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
					getString(R.string.yaris_notif_channel), NotificationManager.IMPORTANCE_LOW);
				channel.setDescription(getString(R.string.yaris_notif_channel_description));
				channel.setShowBadge(false);
				manager.createNotificationChannel(channel);
			}
		}
	}

	private void startForegroundSafely(String text)
	{
		Notification notification = buildNotification(text);
		try
		{
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
			{
				startForeground(NOTIFICATION_ID, notification,
					ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
			}
			else
			{
				startForeground(NOTIFICATION_ID, notification);
			}
		}
		catch (RuntimeException ex)
		{
			// a platform that refuses the service type must not crash the app
			Log.w(TAG, "foreground start refused", ex);
			stopSelf();
		}
	}

	/**
	 * His case 5: one normal notification when the app stops by itself, on the channel
	 * and with the permission it already has.
	 */
	private void showStoppedNotification()
	{
		NotificationManager manager =
			(NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
		if (manager == null)
		{
			return;
		}
		Intent openIntent = new Intent(this, MainActivity.class);
		openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
		PendingIntent contentIntent = PendingIntent.getActivity(this, 0, openIntent,
			pendingIntentFlags());
		Notification stopped = new NotificationCompat.Builder(this, CHANNEL_ID)
			.setSmallIcon(R.drawable.ic_stat_yaris)
			.setContentTitle(getString(R.string.yaris_notif_title))
			.setContentText(getString(R.string.yaris_notif_stopped))
			.setOngoing(false)
			.setAutoCancel(true)
			.setContentIntent(contentIntent)
			.build();
		manager.notify(STOPPED_NOTIFICATION_ID, stopped);
	}

	private void updateNotification(String text)
	{
		if (text == null || text.equals(lastNotificationText))
		{
			return;
		}
		lastNotificationText = text;
		NotificationManager manager =
			(NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
		if (manager != null)
		{
			manager.notify(NOTIFICATION_ID, buildNotification(text));
		}
	}

	private Notification buildNotification(String text)
	{
		Intent openIntent = new Intent(this, MainActivity.class);
		openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
		PendingIntent contentIntent = PendingIntent.getActivity(this, 0, openIntent,
			pendingIntentFlags());

		Intent stopIntent = new Intent(this, TripService.class);
		stopIntent.setAction(ACTION_STOP_RECORDING);
		PendingIntent stopPending = PendingIntent.getService(this, 1, stopIntent,
			pendingIntentFlags());

		Intent markIntent = new Intent(this, TripService.class);
		markIntent.setAction(ACTION_MARK_NOW);
		PendingIntent markPending = PendingIntent.getService(this, 2, markIntent,
			pendingIntentFlags());

		return new NotificationCompat.Builder(this, CHANNEL_ID)
			.setSmallIcon(R.drawable.ic_stat_yaris)
			.setContentTitle(getString(R.string.yaris_notif_title))
			.setContentText(text)
			.setOngoing(true)
			.setOnlyAlertOnce(true)
			.setContentIntent(contentIntent)
			.addAction(0, getString(R.string.graph_mark_now), markPending)
			.addAction(0, getString(R.string.yaris_notif_stop), stopPending)
			.setPriority(NotificationCompat.PRIORITY_LOW)
			.build();
	}

	private int pendingIntentFlags()
	{
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
		{
			return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
		}
		return PendingIntent.FLAG_UPDATE_CURRENT;
	}
}
