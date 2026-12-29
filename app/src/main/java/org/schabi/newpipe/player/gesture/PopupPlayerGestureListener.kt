package org.schabi.newpipe.player.gesture

import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.isVisible
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import org.schabi.newpipe.MainActivity
import org.schabi.newpipe.R
import org.schabi.newpipe.ktx.AnimationType
import org.schabi.newpipe.ktx.animate
import org.schabi.newpipe.player.helper.PlayerHelper.getMinimumVideoHeight
import org.schabi.newpipe.player.ui.PopupPlayerUi

class PopupPlayerGestureListener(
    private val playerUi: PopupPlayerUi
) : BasePlayerGestureListener(playerUi) {

    private var isMoving = false
    private var isPanning = false

    private var initialPopupX: Int = -1
    private var initialPopupY: Int = -1
    private var isResizing = false
    private var pinchStartedMoving = false

    // Pinch snapshot at 2-finger down (keeps finger focal point anchored with zero drift)
    private var initPointerDistance = -1.0
    private var initFirstPointerX = -1f
    private var initFirstPointerY = -1f
    private var initSecPointerX = -1f
    private var initSecPointerY = -1f
    private var pinchStartWidth = 0.0
    private var pinchStartHeight = 0.0
    private var pinchStartFocusX = 0.0
    private var pinchStartFocusY = 0.0
    private var pinchStartScreenFocusX = 0.0
    private var pinchStartScreenFocusY = 0.0

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (event.pointerCount < 2 && !isResizing) {
            super.onTouch(v, event)
        }
        if (event.pointerCount == 2 && !isMoving && !isPanning && !isResizing) {
            if (DEBUG) {
                Log.d(TAG, "onTouch() 2 finger pointer detected, enabling window zoom/resizing.")
            }
            onPopupResizingStart()
            playerUi.updateScreenSize()

            initFirstPointerX = event.getX(0)
            initFirstPointerY = event.getY(0)
            initSecPointerX = event.getX(1)
            initSecPointerY = event.getY(1)
            initPointerDistance = hypot(
                initFirstPointerX - initSecPointerX.toDouble(),
                initFirstPointerY - initSecPointerY.toDouble()
            )
            pinchStartWidth = playerUi.popupLayoutParams.width.toDouble()
            pinchStartHeight = playerUi.popupLayoutParams.height.toDouble()
            pinchStartFocusX = (initFirstPointerX + initSecPointerX) / 2.0
            pinchStartFocusY = (initFirstPointerY + initSecPointerY) / 2.0
            pinchStartScreenFocusX = playerUi.popupLayoutParams.x + pinchStartFocusX
            pinchStartScreenFocusY = playerUi.popupLayoutParams.y + pinchStartFocusY
            pinchStartedMoving = false
            isResizing = true
        }
        if (action == MotionEvent.ACTION_MOVE && !isMoving && !isPanning && isResizing) {
            if (DEBUG) {
                Log.d(
                    TAG,
                    "onTouch() ACTION_MOVE > v = [$v], e1.getRaw =" +
                        "[${event.rawX}, ${event.rawY}]"
                )
            }
            return handleMultiDrag(event)
        }
        if (action == MotionEvent.ACTION_POINTER_UP && event.pointerCount <= 2 && isResizing) {
            isResizing = false
            isPanning = false
            resetPinchState()
            onPopupResizingEnd()
            player.changeState(player.currentState)
            if (!playerUi.isPopupClosing) {
                playerUi.savePopupPositionAndSizeToPrefs()
            }
            return true
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (DEBUG) {
                Log.d(
                    TAG,
                    "onTouch() ACTION_UP > v = [$v], e1.getRaw =" +
                        " [${event.rawX}, ${event.rawY}]"
                )
            }
            val wasMoving = isMoving
            val wasPanning = isPanning
            val wasResizing = isResizing
            isMoving = false
            isPanning = false
            isResizing = false
            resetPinchState()

            if (wasMoving) {
                onScrollEnd(event)
            } else if (wasPanning) {
                super.onScrollEnd(event)
            }
            if (wasResizing) {
                onPopupResizingEnd()
                player.changeState(player.currentState)
            }
            if (!playerUi.isPopupClosing && (wasMoving || wasResizing)) {
                playerUi.savePopupPositionAndSizeToPrefs()
            }
        }

        v.performClick()
        return true
    }

    private fun resetPinchState() {
        initPointerDistance = -1.0
        initFirstPointerX = -1f
        initFirstPointerY = -1f
        initSecPointerX = -1f
        initSecPointerY = -1f
        pinchStartWidth = 0.0
        pinchStartHeight = 0.0
        pinchStartedMoving = false
    }

    override fun onScrollEnd(event: MotionEvent) {
        super.onScrollEnd(event)
        if (playerUi.isInsideClosingRadius(event)) {
            playerUi.closePopup()
        } else if (!playerUi.isPopupClosing) {
            playerUi.closeOverlayBinding.closeButton.animate(false, 200)
            binding.closingOverlay.animate(false, 200)
        }
    }

    private fun handleMultiDrag(event: MotionEvent): Boolean {
        if (initPointerDistance <= 0.0 || pinchStartWidth <= 0.0 || event.pointerCount != 2) {
            return false
        }

        if (!pinchStartedMoving) {
            val firstPointerMove = hypot(
                event.getX(0) - initFirstPointerX.toDouble(),
                event.getY(0) - initFirstPointerY.toDouble()
            )
            val secPointerMove = hypot(
                event.getX(1) - initSecPointerX.toDouble(),
                event.getY(1) - initSecPointerY.toDouble()
            )
            val minimumMove = ViewConfiguration.get(player.context).scaledTouchSlop
            if (max(firstPointerMove, secPointerMove) <= minimumMove) {
                return false
            }
            pinchStartedMoving = true
        }

        val currentPointerDistance = hypot(
            event.getX(0) - event.getX(1).toDouble(),
            event.getY(0) - event.getY(1).toDouble()
        )
        if (currentPointerDistance <= 0.0) {
            return false
        }

        playerUi.updateScreenSize()
        val minWidth = player.context.resources.getDimensionPixelSize(R.dimen.popup_minimum_width)
        val maxWidth = playerUi.maxPopupWidth
        val scale = currentPointerDistance / initPointerDistance
        val newWidth = (pinchStartWidth * scale).roundToInt().coerceIn(minWidth, maxWidth)
        val widthRatio = newWidth.toDouble() / pinchStartWidth
        val newHeight = getMinimumVideoHeight(newWidth.toFloat()).toDouble()
        val heightRatio = if (pinchStartHeight > 0.0) newHeight / pinchStartHeight else widthRatio

        // Keep the spot between the two fingers anchored on screen as the window expands past edges
        playerUi.popupLayoutParams.x =
            (pinchStartScreenFocusX - pinchStartFocusX * widthRatio).roundToInt()
        playerUi.popupLayoutParams.y =
            (pinchStartScreenFocusY - pinchStartFocusY * heightRatio).roundToInt()

        playerUi.checkPopupPositionBounds()
        playerUi.changePopupSize(newWidth)
        return true
    }

    private fun onPopupResizingStart() {
        if (DEBUG) {
            Log.d(TAG, "onPopupResizingStart called")
        }
        binding.loadingPanel.visibility = View.GONE
        playerUi.hideControls(0, 0)
        binding.fastSeekOverlay.animate(false, 0)
        binding.currentDisplaySeek.animate(false, 0, AnimationType.ALPHA, 0)
    }

    private fun onPopupResizingEnd() {
        if (DEBUG) {
            Log.d(TAG, "onPopupResizingEnd called")
        }
    }

    override fun onLongPress(e: MotionEvent) {
        playerUi.updateScreenSize()
        // Reset an oversized popup window back to full screen width (or expand a small one)
        if (playerUi.popupLayoutParams.width > playerUi.screenWidth) {
            val targetWidth = playerUi.screenWidth
            val targetHeight = getMinimumVideoHeight(targetWidth.toFloat()).toInt()
            playerUi.popupLayoutParams.x = 0
            playerUi.popupLayoutParams.y =
                ((playerUi.screenHeight - targetHeight) / 4).coerceAtLeast(0)
            playerUi.changePopupSize(targetWidth)
        } else {
            playerUi.popupLayoutParams.x = 0
            playerUi.checkPopupPositionBounds()
            playerUi.changePopupSize(playerUi.screenWidth)
        }
        playerUi.savePopupPositionAndSizeToPrefs()
    }

    override fun onFling(
        e1: MotionEvent?,
        e2: MotionEvent,
        velocityX: Float,
        velocityY: Float
    ): Boolean {
        // Never fling an oversized or inner-zoomed window wildly off-screen
        if (playerUi.isVideoZoomed || isPanning ||
            playerUi.popupLayoutParams.width > playerUi.screenWidth
        ) {
            return false
        }
        return if (player.popupPlayerSelected()) {
            val absVelocityX = abs(velocityX)
            val absVelocityY = abs(velocityY)
            if (absVelocityX.coerceAtLeast(absVelocityY) > TOSS_FLING_VELOCITY) {
                if (absVelocityX > TOSS_FLING_VELOCITY) {
                    playerUi.popupLayoutParams.x = velocityX.toInt()
                }
                if (absVelocityY > TOSS_FLING_VELOCITY) {
                    playerUi.popupLayoutParams.y = velocityY.toInt()
                }
                playerUi.checkPopupPositionBounds()
                playerUi.windowManager.updateViewLayout(binding.root, playerUi.popupLayoutParams)
                return true
            }
            return false
        } else {
            true
        }
    }

    override fun onDownNotDoubleTapping(e: MotionEvent): Boolean {
        playerUi.updateScreenSize()
        playerUi.checkPopupPositionBounds()
        playerUi.popupLayoutParams.let {
            initialPopupX = it.x
            initialPopupY = it.y
        }
        return true // we want `super.onDown(e)` to be called
    }

    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        if (DEBUG) {
            Log.d(TAG, "onSingleTapConfirmed() called with: e = [$e]")
        }

        if (isDoubleTapping) {
            return true
        }
        if (player.exoPlayerIsNull()) {
            return false
        }

        onSingleTap()
        return true
    }

    override fun onScroll(
        initialEvent: MotionEvent?,
        movingEvent: MotionEvent,
        distanceX: Float,
        distanceY: Float
    ): Boolean {
        if (initialEvent == null || isResizing) {
            return false
        }

        // If user explicitly turned on inner video zoom (+/- buttons), pan inside the video.
        // At default inner 1x zoom, 1-finger drag freely moves the popup window (even off-edge).
        if (playerUi.isVideoZoomed) {
            isPanning = true
            playerUi.panVideoBy(-distanceX, -distanceY)
            return true
        }

        if (!isMoving) {
            playerUi.closeOverlayBinding.closeButton.animate(true, 200)
        }

        isMoving = true

        val diffX = movingEvent.rawX - initialEvent.rawX
        val diffY = movingEvent.rawY - initialEvent.rawY

        playerUi.popupLayoutParams.x = (initialPopupX + diffX).roundToInt()
        playerUi.popupLayoutParams.y = (initialPopupY + diffY).roundToInt()
        playerUi.checkPopupPositionBounds()

        val showClosingOverlayView: Boolean = playerUi.isInsideClosingRadius(movingEvent)
        if (binding.closingOverlay.isVisible != showClosingOverlayView) {
            binding.closingOverlay.animate(showClosingOverlayView, 200)
        }

        playerUi.windowManager.updateViewLayout(binding.root, playerUi.popupLayoutParams)
        return true
    }

    override fun getDisplayPortion(e: MotionEvent): DisplayPortion {
        return when {
            e.x < playerUi.popupLayoutParams.width / 3.0 -> DisplayPortion.LEFT
            e.x > playerUi.popupLayoutParams.width * 2.0 / 3.0 -> DisplayPortion.RIGHT
            else -> DisplayPortion.MIDDLE
        }
    }

    override fun getDisplayHalfPortion(e: MotionEvent): DisplayPortion {
        return when {
            e.x < playerUi.popupLayoutParams.width / 2.0 -> DisplayPortion.LEFT_HALF
            else -> DisplayPortion.RIGHT_HALF
        }
    }

    companion object {
        private val TAG = PopupPlayerGestureListener::class.java.simpleName
        private val DEBUG = MainActivity.DEBUG
        private const val TOSS_FLING_VELOCITY = 2500
    }
}
