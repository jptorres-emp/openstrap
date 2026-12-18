package org.openstrap.app.device

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.openstrap.app.ble.GattClient
import org.openstrap.app.ble.GattStrapLink
import org.openstrap.protocol.ChannelSession

/** Live HR's reasons: the workout and the screen are separate, and a pause with nothing open doesn't wait. */
class LiveHeartRateStreamTest {
    private val noLink = object : LiveLink {
        override val session: ChannelSession? = null
        override val gatt: GattClient? = null
        override val link: GattStrapLink? = null
        override val activeSession: ChannelSession? = null
    }

    @Test
    fun theWorkoutAndTheScreenAreSeparateReasons() = runTest {
        val log = mutableListOf<String>()
        val live = LiveHeartRateStream(
            backgroundScope, noLink, MutableStateFlow(ConnectionState.Disconnected), MutableStateFlow(false), { log += it }, clock = { 0L },
        )
        live.setAppVisible(true)
        live.setWorkoutActive(true)
        live.setWorkoutActive(true)
        live.setAppVisible(false)
        live.setWorkoutActive(false)
        // Each change of the workout is logged once, whatever else is on.
        assertEquals(listOf("workout started: live hr stays on in the background", "workout ended"), log)
    }

    /** How often a stream is opened on a connect, with [announce] telling it of the new connection and its state. */
    private fun opens(announce: (LiveHeartRateStream, MutableStateFlow<ConnectionState>, () -> Unit) -> Unit): Int {
        var opens = 0
        runTest {
            val state = MutableStateFlow<ConnectionState>(ConnectionState.Authenticating)
            val link = object : LiveLink by noLink {
                override val activeSession: ChannelSession? get() { opens++; return null }
            }
            val live = LiveHeartRateStream(backgroundScope, link, state, MutableStateFlow(false), {}, clock = { 0L })
            live.setWorkoutActive(true)
            runCurrent()
            announce(live, state) { runCurrent() }
            runCurrent()
        }
        return opens
    }

    @Test
    fun aConnectOpensTheStreamOnce() {
        assertEquals(1, opens { live, state, settle -> live.onConnected(); settle(); state.value = ConnectionState.Connected(64, null) })
    }

    @Test
    fun aLinkThatCameBackUnseenOpensItAgain() {
        assertEquals(2, opens { live, state, settle ->
            live.onConnected()
            state.value = ConnectionState.Connected(64, null)
            settle()
            // Dropped and back before the stream saw any other state.
            live.onConnected()
        })
    }

    @Test
    fun pauseReturnsAtOnceWhenNothingIsOpen() = runTest {
        val live = LiveHeartRateStream(
            backgroundScope, noLink, MutableStateFlow(ConnectionState.Disconnected), MutableStateFlow(false), {}, clock = { 0L },
        )
        live.pause()
    }
}
