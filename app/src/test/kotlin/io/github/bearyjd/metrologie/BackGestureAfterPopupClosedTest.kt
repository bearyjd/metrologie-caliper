package io.github.bearyjd.metrologie

import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.OnBackInvokedOverlayInput
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * H1: a back swipe with the More menu open killed the app with
 * "IllegalStateException: This input is not added to any dispatcher" (owner's Pixel 8 Pro, 2026-12-20).
 *
 * A Compose popup (DropdownMenu) registers an [OnBackInvokedOverlayInput] with the system when it is attached and removes it
 * from its [NavigationEventDispatcher] when it is detached. This test plays the system's part: it keeps the callback the input
 * registered and calls it after the input was removed, as a back gesture still in progress does. With androidx.navigationevent
 * 1.1.2 the call threw the exception above; with 1.2.0 it is ignored.
 *
 * What this does not show: that a closing popup is what removed the input on the phone, and that the phone no longer crashes.
 */
class BackGestureAfterPopupClosedTest {
    /** Stands in for android.window.WindowOnBackInvokedDispatcher: remembers the callback, like the system does during a gesture. */
    private class SystemDispatcher : OnBackInvokedDispatcher {
        var registered: OnBackInvokedCallback? = null
        var lastSeen: OnBackInvokedCallback? = null
        override fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) { registered = callback; lastSeen = callback }
        override fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) { if (registered === callback) registered = null }
    }

    private class Handler : NavigationEventHandler<NavigationEventInfo.None>(NavigationEventInfo.None, true) {
        var completed = 0
        override fun onBackCompleted() { completed++ }
    }

    private fun popupWithGestureCallback(system: SystemDispatcher, handler: Handler): Pair<NavigationEventDispatcher, OnBackInvokedOverlayInput> {
        val dispatcher = NavigationEventDispatcher()
        dispatcher.addHandler(handler)
        val input = OnBackInvokedOverlayInput(system)
        dispatcher.addInput(input)
        assertNotNull(system.registered, "the popup's input registers a callback with the system while a handler is enabled")
        return dispatcher to input
    }

    @Test fun backWhileThePopupIsOpenReachesItsHandler() {
        val system = SystemDispatcher(); val handler = Handler()
        popupWithGestureCallback(system, handler)
        system.registered!!.onBackInvoked()
        assertEquals(1, handler.completed)
    }

    @Test fun gestureEventsAfterThePopupClosedAreIgnored() {
        val system = SystemDispatcher(); val handler = Handler()
        val (dispatcher, input) = popupWithGestureCallback(system, handler)
        val callback = system.lastSeen as OnBackAnimationCallback // the class in the crash stack: OnBackInvokedInput.createOnBackAnimationCallback

        dispatcher.removeInput(input) // what PopupLayout does in onDetachedFromWindow
        assertNull(system.registered, "removing the input unregisters the callback")

        // The gesture that was already running still reports to the callback it started with.
        callback.onBackCancelled()
        callback.onBackInvoked()
        assertEquals(0, handler.completed, "a closed popup's handler is not called")
    }
}
