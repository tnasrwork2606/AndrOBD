/*
 * Yaris Monitor - recording service
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.fr3ts0n.ecu.prot.obd.ElmProt;

/**
 * Keeps the adapter connection and the trip recording alive while another app
 * is in front, with a visible notification and a Stop recording action.
 * <p>
 * The connection itself is created here, so a screen that comes and goes (a
 * rotation, or the app being reopened) attaches to the running connection
 * instead of opening a second one.
 */
public class TripService extends Service implements TripRecorder.EndListener
{
	private static final String TAG = "TripService";

	public static final String ACTION_CONNECT = "com.fr3ts0n.ecu.gui.androbd.yaris.CONNECT";
	public static final String ACTION_DEMO = "com.fr3ts0n.ecu.gui.androbd.yaris.DEMO";
	public static final String ACTION_DISCONNECT = "com.fr3ts0n.ecu.gui.androbd.yaris.DISCONNECT";
	public static final String ACTION_STOP_RECORDING = "com.fr3ts0n.ecu.gui.androbd.yaris.STOP_RECORDING";

	public static final String EXTRA_MEDIUM = "medium";
	public static final String EXTRA_ADDRESS = "address";
	public static final String EXTRA_PORT = "port";
	public static final String EXTRA_SECURE = "secure";

	private static final String CHANNEL_ID = "yaris_recording";
	private static final int NOTIFICATION_ID = 4711;
	private static final long TICK_MS = 1000L;

	/** the screen currently attached, if any */
	private static volatile Handler uiHandler;
	/** the running service, if any */
	private static volatile TripService instance;

	private HandlerThread workerThread;
	private Handler serviceHandler;
	private CommService comm;
	private CommService.MEDIUM connectedMedium;
	private String connectedAddress;
	private TripRecorder recorder;
	private boolean demoMode;
	private String deviceName;
	private String lastNotificationText = "";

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
			if (instance != null)
			{
				serviceHandler.postDelayed(this, TICK_MS);
			}
		}
	};

	/* ------------------------------------------------------------------ */
	/* lifecycle                                                          */
	/* ------------------------------------------------------------------ */

	@Override
	public void onCreate()
	{
		super.onCreate();
		instance = this;
		// recording does disk work, so it never runs on the main thread
		workerThread = new HandlerThread("yaris-trip");
		workerThread.start();
		serviceHandler = new Handler(workerThread.getLooper());
		createChannel();
		Log.i(TAG, "service created");
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId)
	{
		startForegroundSafely(getString(R.string.yaris_notif_waiting));

		if (intent != null && intent.getAction() != null)
		{
			final Intent request = intent;
			serviceHandler.post(new Runnable()
			{
				@Override
				public void run()
				{
					handleAction(request);
				}
			});
		}
		return START_STICKY;
	}

	@Override
	public void onDestroy()
	{
		Log.i(TAG, "service destroyed");
		if (serviceHandler != null)
		{
			serviceHandler.removeCallbacks(ticker);
		}
		stopConnection();
		if (recorder != null)
		{
			recorder.stop();
			recorder = null;
		}
		if (workerThread != null)
		{
			workerThread.quitSafely();
			workerThread = null;
		}
		instance = null;
		super.onDestroy();
	}

	private void handleAction(Intent intent)
	{
		String action = intent.getAction();
		if (ACTION_CONNECT.equals(action))
		{
			startConnection(intent);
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
	}

	@Override
	public IBinder onBind(Intent intent)
	{
		return null;
	}

	/* ------------------------------------------------------------------ */
	/* static helpers used by the screen                                  */
	/* ------------------------------------------------------------------ */

	/** attach a screen so connection messages reach it */
	public static void setUiHandler(Handler handler)
	{
		uiHandler = handler;
	}

	/** @return true while the service is running */
	public static boolean isRunning()
	{
		return instance != null;
	}

	/** @return true while a trip is being recorded */
	public static boolean isRecording()
	{
		TripService service = instance;
		return service != null && service.recorder != null && service.recorder.isRecording();
	}

	/** @return the running service, or null */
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

	/** open a connection through the service */
	public static void connect(Context context, CommService.MEDIUM medium, String address,
	                           int port, boolean secure)
	{
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_CONNECT);
		intent.putExtra(EXTRA_MEDIUM, medium.name());
		intent.putExtra(EXTRA_ADDRESS, address);
		intent.putExtra(EXTRA_PORT, port);
		intent.putExtra(EXTRA_SECURE, secure);
		ContextCompat.startForegroundService(context, intent);
	}

	/** start recording Demo mode data into the demo database */
	public static void startDemoRecording(Context context)
	{
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_DEMO);
		ContextCompat.startForegroundService(context, intent);
	}

	/** close the connection and stop the service */
	public static void disconnect(Context context)
	{
		Intent intent = new Intent(context, TripService.class);
		intent.setAction(ACTION_DISCONNECT);
		ContextCompat.startForegroundService(context, intent);
	}

	/* ------------------------------------------------------------------ */
	/* connection                                                         */
	/* ------------------------------------------------------------------ */

	private void startConnection(Intent intent)
	{
		String mediumName = intent.getStringExtra(EXTRA_MEDIUM);
		String address = intent.getStringExtra(EXTRA_ADDRESS);
		int port = intent.getIntExtra(EXTRA_PORT, 0);
		boolean secure = intent.getBooleanExtra(EXTRA_SECURE, false);

		if (comm != null && connectedMedium != null
				&& connectedMedium.name().equals(mediumName)
				&& (address == null ? connectedAddress == null : address.equals(connectedAddress)))
		{
			// the same connection is already open: never open a second one
			Log.i(TAG, "connection already open, reusing it");
			return;
		}

		stopConnection();
		demoMode = false;
		ensureRecorder();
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
					BluetoothDevice device = adapter.getRemoteLeDevice(address,
						BluetoothDevice.ADDRESS_TYPE_PUBLIC);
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
		stopConnection();
		demoMode = true;
		CommService.medium = CommService.MEDIUM.DEMO;
		ensureRecorder();
		updateNotification(getString(R.string.yaris_notif_waiting));
		startTicker();
	}

	private void ensureRecorder()
	{
		if (recorder == null)
		{
			recorder = new TripRecorder(getApplicationContext(), demoMode);
			recorder.setEndListener(this);
			recorder.setAdapterName(deviceName);
			recorder.start();
			startTicker();
		}
	}

	private void startTicker()
	{
		serviceHandler.removeCallbacks(ticker);
		serviceHandler.postDelayed(ticker, TICK_MS);
	}

	private void stopConnection()
	{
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
	}

	private void stopRecordingByUser()
	{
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
			CommService.STATE state = (CommService.STATE) msg.obj;
			boolean connected = state == CommService.STATE.CONNECTED;
			if (recorder != null)
			{
				recorder.onConnection(connected, System.currentTimeMillis());
			}
			if (connected)
			{
				serviceHandler.postDelayed(new Runnable()
				{
					@Override
					public void run()
					{
						askForProtocol();
					}
				}, 3000L);
			}
			else
			{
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

	private void sendStateToUi()
	{
		Handler ui = uiHandler;
		if (ui == null)
		{
			return;
		}
		CommService.STATE state = (comm == null) ? CommService.STATE.OFFLINE : comm.getState();
		Message msg = ui.obtainMessage(MainActivity.MESSAGE_STATE_CHANGE, state);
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
		recorder.tick(now);
		applyPollMode(now);
		updateNotification(buildStatusText(now));
	}

	/**
	 * Below 10 answers per second the adapter is on a slow protocol: the medium
	 * group drops to five seconds and the slow group to thirty. Speed, RPM, MAF,
	 * TP and TP_B stay in the fast group and are never removed.
	 */
	private void applyPollMode(long now)
	{
		double rate = recorder.getMeter().perSecond(now);
		boolean slow = rate < 10.0;
		if (slow)
		{
			com.fr3ts0n.ecu.prot.obd.PollPlanner.setGroupPeriods(0L, 5000L, 30000L);
		}
		else
		{
			com.fr3ts0n.ecu.prot.obd.PollPlanner.setGroupPeriods(0L, 1000L, 5000L);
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
		return text.toString();
	}

	@Override
	public void onTripClosed(long timestampMs, String reason)
	{
		// a finished trip releases the adapter, so it is not left connected
		// with the engine off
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

		return new NotificationCompat.Builder(this, CHANNEL_ID)
			.setSmallIcon(R.drawable.ic_stat_yaris)
			.setContentTitle(getString(R.string.yaris_notif_title))
			.setContentText(text)
			.setOngoing(true)
			.setOnlyAlertOnce(true)
			.setContentIntent(contentIntent)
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
