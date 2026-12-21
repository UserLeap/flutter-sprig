package com.sprig.sprig_flutter_plugin

import com.userleap.EventPayload
import com.userleap.SprigSurveyResult
import com.userleap.SurveyState
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import org.mockito.Mockito
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class SprigFlutterPluginTrackTest {
    private val tracked = mutableListOf<EventPayload>()
    private val delayed = mutableListOf<Pair<Long, () -> Unit>>()
    private val plugin = SprigFlutterPlugin(
        track = { tracked.add(it) },
        postToMain = { it() },
        postToMainDelayed = { delayMs, block -> delayed.add(delayMs to block) }
    )

    private fun timeOut() = delayed.forEach { (_, block) -> block() }

    private fun call(method: String, args: Map<String, Any?>): MethodChannel.Result {
        val result = Mockito.mock(MethodChannel.Result::class.java)
        plugin.onMethodCall(MethodCall(method, HashMap(args)), result)
        return result
    }

    private fun completeWith(state: SurveyState, surveyId: Int) {
        tracked.single().resultCallback!!.invoke(SprigSurveyResult(state, surveyId))
    }

    @Test
    fun trackReturnsTheSurveyResult() {
        val result = call("track", mapOf("eventName" to "event"))
        Mockito.verifyNoInteractions(result)

        completeWith(SurveyState.READY, 42)

        assertEquals("event", tracked.single().event)
        Mockito.verify(result).success(mapOf("surveyState" to 1, "surveyId" to 42))
    }

    @Test
    fun trackWithPropertiesReturnsTheSurveyResult() {
        val properties = mapOf("flow" to "cancellation")
        val result = call(
            "trackWithProperties",
            mapOf("eventName" to "event", "userId" to "user", "partnerAnonymousId" to null, "properties" to properties)
        )
        Mockito.verifyNoInteractions(result)

        completeWith(SurveyState.READY, 42)

        val payload = tracked.single()
        assertEquals("event", payload.event)
        assertEquals("user", payload.userId)
        assertNull(payload.partnerAnonymousId)
        assertEquals(properties, payload.properties)
        Mockito.verify(result).success(mapOf("surveyState" to 1, "surveyId" to 42))
    }

    @Test
    fun trackAndIdentifyReturnsTheSurveyResult() {
        val result = call(
            "trackAndIdentify",
            mapOf("eventName" to "event", "userId" to "user", "partnerAnonymousId" to "anon")
        )
        Mockito.verifyNoInteractions(result)

        completeWith(SurveyState.PREVIOUS_SURVEY_READY, 7)

        val payload = tracked.single()
        assertEquals("event", payload.event)
        assertEquals("user", payload.userId)
        assertEquals("anon", payload.partnerAnonymousId)
        Mockito.verify(result).success(mapOf("surveyState" to 3, "surveyId" to 7))
    }

    @Test
    fun missingArgumentsReturnNoSurveyWithoutTracking() {
        val calls = listOf(
            "track" to emptyMap(),
            "trackWithProperties" to mapOf("eventName" to "event"),
            "trackAndIdentify" to mapOf("eventName" to "event", "userId" to "user")
        )
        calls.forEach { (method, args) ->
            val result = call(method, args)
            Mockito.verify(result).success(mapOf("surveyState" to 0, "surveyId" to 0))
        }
        assertTrue(tracked.isEmpty())
    }

    @Test
    fun aTrackTheSdkNeverAnswersReturnsNoSurveyAfterTheTimeout() {
        listOf(
            "track" to mapOf("eventName" to "event"),
            "trackWithProperties" to mapOf("eventName" to "event", "userId" to "user", "partnerAnonymousId" to null, "properties" to emptyMap<String, Any>()),
            "trackAndIdentify" to mapOf("eventName" to "event", "userId" to "user", "partnerAnonymousId" to "anon"),
        ).forEach { (method, args) ->
            delayed.clear()
            val result = call(method, args)
            Mockito.verifyNoInteractions(result)
            assertEquals(TRACK_RESULT_TIMEOUT_MS, delayed.single().first)

            timeOut()

            Mockito.verify(result).success(mapOf("surveyState" to 0, "surveyId" to 0))
        }
    }

    @Test
    fun theTimeoutDoesNotReplyAgainAfterTheResult() {
        val result = call("track", mapOf("eventName" to "event"))

        completeWith(SurveyState.READY, 42)
        timeOut()

        Mockito.verify(result).success(mapOf("surveyState" to 1, "surveyId" to 42))
        Mockito.verifyNoMoreInteractions(result)
    }

    @Test
    fun aResultAfterTheTimeoutIsIgnored() {
        val result = call("track", mapOf("eventName" to "event"))

        timeOut()
        completeWith(SurveyState.READY, 42)

        Mockito.verify(result).success(mapOf("surveyState" to 0, "surveyId" to 0))
        Mockito.verifyNoMoreInteractions(result)
    }

    @Test
    fun surveyStatesMatchTheDartValues() {
        assertEquals(0, SurveyState.NO_SURVEY.toFlutterValue())
        assertEquals(1, SurveyState.READY.toFlutterValue())
        assertEquals(2, SurveyState.DISABLED.toFlutterValue())
        assertEquals(3, SurveyState.PREVIOUS_SURVEY_READY.toFlutterValue())
    }
}
