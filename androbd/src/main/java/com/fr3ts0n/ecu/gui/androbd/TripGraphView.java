/*
 * Yaris Monitor - the view which draws the trip graph
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * Draws what {@link GraphPainter} works out, and turns the fingers into a
 * window of time: one finger drags the window, two fingers pinch it, and a tap
 * puts the moment line where the finger is.
 * <p>
 * The drawing itself is not here: the shapes come from the painter, so the same
 * shapes are checked by a test and rendered to a picture without a phone.
 */
public class TripGraphView extends View
{
	/** told when the window or the touched moment changes */
	public interface Listener
	{
		/**
		 * @param fromMs start of the visible window
		 * @param toMs end of the visible window
		 */
		void onWindowChanged(long fromMs, long toMs);

		/**
		 * @param hasTouch true while a moment is picked
		 * @param tsMs the moment
		 */
		void onTouchChanged(boolean hasTouch, long tsMs);
	}

	private final GraphPainter.Request request = new GraphPainter.Request();
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private Listener listener;

	/** the shortest window which can be zoomed into: ten seconds */
	private static final long MIN_WINDOW_MS = 10000L;
	/** how far outside the trip the window may be dragged */
	private static final long OVERSCROLL_MS = 60000L;

	private float downX;
	private float downY;
	private long downFrom;
	private long downTo;
	private long downTouchMs;
	private boolean moved;
	private boolean pinching;
	private float pinchSpan;
	private long pinchFrom;
	private long pinchTo;

	public TripGraphView(Context context)
	{
		super(context);
		init();
	}

	public TripGraphView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		init();
	}

	private void init()
	{
		setBackgroundColor(GraphPainter.COLOR_BACKGROUND);
		paint.setStyle(Paint.Style.FILL);
	}

	public void setListener(Listener newListener)
	{
		listener = newListener;
	}

	/**
	 * @param strips the variables to draw, one strip each
	 * @param marks the moments of the trip
	 * @param fromMs start of the window
	 * @param toMs end of the window
	 * @param demo true for a demo trip
	 * @param perMinute true when only per minute rows exist
	 */
	/** when the trip started, for the axis */
	private long tripStartMs;

	/**
	 * @param tripStartMs when the trip started
	 */
	public void setTripStart(long tripStartMs)
	{
		this.tripStartMs = tripStartMs;
		invalidate();
	}

	public void setData(List<GraphPainter.Strip> strips, List<TripMark> marks,
	                    long fromMs, long toMs, boolean demo, boolean perMinute)
	{
		request.strips.clear();
		request.strips.addAll(strips);
		request.marks.clear();
		request.marks.addAll(marks);
		request.fromMs = fromMs;
		request.toMs = toMs;
		request.demo = demo;
		request.perMinute = perMinute;
		request.tripStartMs = tripStartMs;
		invalidate();
	}

	/** @return the start of the visible window */
	public long getFromMs()
	{
		return request.fromMs;
	}

	/** @return the end of the visible window */
	public long getToMs()
	{
		return request.toMs;
	}

	/** @return the moment the finger is on, meaningless unless hasTouch() */
	public long getTouchMs()
	{
		return request.touchMs;
	}

	/** @return true while a moment is picked */
	public boolean hasTouch()
	{
		return request.hasTouch;
	}

	/**
	 * Show a window of time.
	 *
	 * @param fromMs start
	 * @param toMs end
	 */
	public void setWindow(long fromMs, long toMs)
	{
		if (toMs <= fromMs)
		{
			return;
		}
		request.fromMs = fromMs;
		request.toMs = toMs;
		if (listener != null)
		{
			listener.onWindowChanged(request.fromMs, request.toMs);
		}
		invalidate();
	}

	/**
	 * Put the moment line somewhere, or take it away.
	 *
	 * @param hasTouch true to show it
	 * @param tsMs the moment
	 */
	public void setTouch(boolean hasTouch, long tsMs)
	{
		request.hasTouch = hasTouch;
		request.touchMs = tsMs;
		if (listener != null)
		{
			listener.onTouchChanged(hasTouch, tsMs);
		}
		invalidate();
	}

	@Override
	protected void onDraw(Canvas canvas)
	{
		super.onDraw(canvas);
		request.width = getWidth();
		request.height = getHeight();
		request.density = getResources().getDisplayMetrics().density;
		for (GraphPainter.Primitive shape : GraphPainter.paint(request))
		{
			paint.setColor(shape.color);
			switch (shape.kind)
			{
				case GraphPainter.LINE:
					paint.setStyle(Paint.Style.STROKE);
					paint.setStrokeWidth(Math.max(1f, shape.width));
					canvas.drawLine(shape.x1, shape.y1, shape.x2, shape.y2, paint);
					break;
				case GraphPainter.RECT:
					paint.setStyle(Paint.Style.FILL);
					canvas.drawRect(shape.x1, shape.y1, shape.x2, shape.y2, paint);
					break;
				case GraphPainter.TEXT:
					paint.setStyle(Paint.Style.FILL);
					paint.setTextSize(shape.size);
					canvas.drawText(shape.text, shape.x1, shape.y1 + shape.size, paint);
					break;
				default:
					break;
			}
		}
	}

	@Override
	public boolean onTouchEvent(MotionEvent event)
	{
		switch (event.getActionMasked())
		{
			case MotionEvent.ACTION_DOWN:
				downX = event.getX();
				downY = event.getY();
				downFrom = request.fromMs;
				downTo = request.toMs;
				downTouchMs = request.touchMs;
				moved = false;
				pinching = false;
				return true;

			case MotionEvent.ACTION_POINTER_DOWN:
				pinching = true;
				pinchSpan = spanOf(event);
				pinchFrom = request.fromMs;
				pinchTo = request.toMs;
				return true;

			case MotionEvent.ACTION_MOVE:
				if (pinching && event.getPointerCount() >= 2)
				{
					float span = spanOf(event);
					if (pinchSpan > 1f && span > 1f)
					{
						long window = pinchTo - pinchFrom;
						long zoomed = (long) (window * (pinchSpan / span));
						zoomed = Math.max(MIN_WINDOW_MS, zoomed);
						long middle = pinchFrom + window / 2L;
						setWindow(middle - zoomed / 2L, middle + zoomed / 2L);
						moved = true;
					}
					return true;
				}
				float dx = event.getX() - downX;
				if (Math.abs(dx) > 4f || Math.abs(event.getY() - downY) > 4f)
				{
					moved = true;
					long window = downTo - downFrom;
					long shift = (long) (-dx * window / Math.max(1, getWidth()));
					setWindow(downFrom + shift, downTo + shift);
				}
				return true;

			case MotionEvent.ACTION_UP:
				if (!moved)
				{
					// a tap picks the moment under the finger
					long ts = request.fromMs + (long) ((request.toMs - request.fromMs)
						* (event.getX() / Math.max(1, getWidth())));
					setTouch(true, ts);
				}
				pinching = false;
				return true;

			case MotionEvent.ACTION_POINTER_UP:
				pinching = false;
				return true;

			default:
				return super.onTouchEvent(event);
		}
	}

	private static float spanOf(MotionEvent event)
	{
		if (event.getPointerCount() < 2)
		{
			return 0f;
		}
		return Math.abs(event.getX(1) - event.getX(0));
	}
}
