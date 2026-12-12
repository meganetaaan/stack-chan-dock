package jp.stackchan.localvoicepoc.conversation

import jp.stackchan.localvoicepoc.audio.*
import jp.stackchan.localvoicepoc.model.*
import jp.stackchan.localvoicepoc.piper.SpeechSynthesizer
import com.google.gson.JsonParser
import jp.stackchan.localvoicepoc.diagnostics.PttTrace
import jp.stackchan.localvoicepoc.speech.LocalSpeechRecognizer
import jp.stackchan.localvoicepoc.speech.PttRecognizer
import jp.stackchan.localvoicepoc.speech.PttStream
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Real conversation engine, fake phone audio only: no USB, microphone, model requests or GPU. */
class PhoneConversationTest {
    private class Mic : PcmAudioSource {
        override val sampleRate=16000;override val channelCount=1;override val bytesPerSample=2
        val opened=Channel<Channel<ByteArray>>(Channel.UNLIMITED)
        @Volatile var active=false;var starts=0
        @Volatile var current:Channel<ByteArray>?=null
        override fun chunks()=flow {
            check(!active);active=true;starts++
            val frames=Channel<ByteArray>(Channel.UNLIMITED);current=frames;opened.send(frames)
            try { for(frame in frames) emit(frame) } finally { active=false;current=null }
        }
        override fun stop(){current?.close()}
    }
    private class Speaker(private val mic:Mic) : PcmAudioSink {
        val writes=Channel<Unit>(Channel.UNLIMITED);val finished=Channel<Unit>(Channel.UNLIMITED)
        val finishing=CompletableDeferred<Unit>();var drain:CompletableDeferred<Unit>?=null
        val calls=CopyOnWriteArrayList<String>()
        override suspend fun begin(sampleRate:Int){check(!mic.active){"Microphone overlapped speaker"};assertEquals(24000,sampleRate);calls+="begin"}
        override suspend fun write(samples:ShortArray) {
            calls += "write"
            writes.send(Unit)
            currentCoroutineContext()[PttTrace]?.queuedNs = System.nanoTime()
        }
        override suspend fun finish(){finishing.complete(Unit);drain?.await();calls+="finish";finished.send(Unit)}
        override suspend fun abort(){calls+="abort"}
        override fun stop(){calls+="stop"}
    }
    private class Recognizer(private val mic:Mic) : LocalSpeechRecognizer {
        var calls=0
        override val isLoaded=true
        override suspend fun load(modelDirectory:java.io.File)=Unit
        override suspend fun transcribe(pcm16Le:ByteArray,sampleRate:Int):String {
            check(!mic.active);assertEquals(16000,sampleRate);assertTrue(pcm16Le.size>=8000);calls++;return "こんにちは"
        }
        override fun close()=Unit
    }
    private class Llm : LocalLanguageModel {
        val requests = CopyOnWriteArrayList<String>()
        override val isLoaded=true
        override val backend=LanguageModelBackend.CPU
        override suspend fun prepare(modelSpec:LanguageModelSpec,modelFile:java.io.File,preference:LanguageModelBackendPreference)=backend
        override fun generate(request:GenerationRequest)=flow {requests += request.userText; emit("こんにちは。")}
        override suspend fun cancel()=Unit
        override fun close()=Unit
    }
    private class Voice : SpeechSynthesizer {
        override val isLoaded=true;var block=false;var starts=0
        override fun synthesize(text:String)=flow {starts++;emit(SpeechSynthesizer.AudioChunk(24000,ShortArray(1920){200}));if(block)awaitCancellation()}
        override fun cancel()=Unit
        override fun close()=Unit
    }
    private class Decoder(val final: String = "語尾まで", val fail: Boolean = false) : PttRecognizer {
        val first = CompletableDeferred<Unit>()
        val frames = CopyOnWriteArrayList<Byte>()
        var finished = 0
        var closed = 0
        override fun open(sampleRate: Int) = object : PttStream {
            override fun accept(pcm16Le: ByteArray) {
                frames += pcm16Le.last()
                first.complete(Unit)
                if (fail) error("decode")
            }

            override fun finish(): String {
                finished++
                return final
            }

            override fun close() { closed++ }
        }

        override fun close() = Unit
    }

    @Test fun streamConsumesWhileHeldAndCommitsOnlyOnceAfterTheTail() = runBlocking {
        val mic = Mic()
        val llm = Llm()
        val decoder = Decoder()
        val whisper = Recognizer(mic)
        val logs = Channel<String>(1)
        val engine = ConversationEngine(mic, Speaker(mic), Voice(), whisper, llm,
            pttRecognizer = decoder, reportPtt = { logs.trySend(it) })
        engine.startPushToTalk()
        val input = withTimeout(5000) { mic.opened.receive() }
        input.send(ByteArray(640) { 1 })
        withTimeout(5000) { decoder.first.await() }
        assertTrue(llm.requests.isEmpty())
        assertEquals(0, decoder.finished)
        for (n in 2..14) input.send(ByteArray(640) { n.toByte() })
        val released = System.nanoTime()
        engine.stopPushToTalkAndProcess(released)
        engine.stopPushToTalkAndProcess()
        val log = withTimeout(5000) { logs.receive() }
        assertEquals((1..14).map { it.toByte() }, decoder.frames)
        assertEquals(listOf("語尾まで"), llm.requests)
        assertEquals(1, decoder.finished)
        assertEquals(1, decoder.closed)
        assertEquals(0, whisper.calls)
        assertFalse(log.contains("語尾") || log.contains("こんにちは"))
        val turn = JsonParser.parseString(log).asJsonObject
        assertEquals("stream", turn["mode"].asString)
        assertEquals("ok", turn["outcome"].asString)
        assertEquals(released, turn["releaseNs"].asLong)
        val times = listOf("firstAccept", "release", "final", "text", "sentence", "tts", "queued")
            .map { turn[it + "Ns"].asLong }
        assertEquals(times.sorted(), times)
        assertTrue(turn["lastPcmNs"].asLong <= turn["finalNs"].asLong)
        close(engine)
    }

    @Test fun sameModelBatchStartsOnlyAfterRelease() = runBlocking {
        val mic = Mic()
        val decoder = Decoder()
        val llm = Llm()
        val logs = Channel<String>(1)
        val engine = ConversationEngine(mic, Speaker(mic), Voice(), Recognizer(mic), llm,
            pttRecognizer = decoder, batchPtt = { true }, reportPtt = { logs.trySend(it) })
        engine.startPushToTalk(remoteStartNs = System.nanoTime())
        mic.record()
        engine.stopPushToTalkAndProcess()
        val turn = JsonParser.parseString(withTimeout(5000) { logs.receive() }).asJsonObject
        assertEquals("batch", turn["mode"].asString)
        assertEquals("host", turn["trigger"].asString)
        assertTrue(turn["releaseNs"].asLong <= turn["firstAcceptNs"].asLong)
        assertEquals(20, decoder.frames.size)
        assertEquals(listOf("語尾まで"), llm.requests)
        close(engine)
    }

    @Test fun cancellationShortAndEmptyResultsNeverStartConversation() = runBlocking {
        val mic = Mic()
        val decoder = Decoder(final = "")
        val llm = Llm()
        val whisper = Recognizer(mic)
        val logs = Channel<String>(4)
        val engine = ConversationEngine(mic, Speaker(mic), Voice(), whisper, llm,
            pttRecognizer = decoder, reportPtt = { logs.trySend(it) })
        suspend fun outcome(): String {
            val log = withTimeout(5000) { logs.receive() }
            withTimeout(5000) { while (engine.hasSession) yield() }
            return JsonParser.parseString(log).asJsonObject["outcome"].asString
        }
        engine.startPushToTalk()
        mic.record()
        withTimeout(5000) { decoder.first.await() }
        engine.stop()
        assertEquals("cancelled", outcome())
        for (count in listOf(0, 1, 20)) {
            engine.startPushToTalk()
            val frames = withTimeout(5000) { mic.opened.receive() }
            repeat(count) { frames.send(ByteArray(640) { 3 }) }
            engine.stopPushToTalkAndProcess()
            assertEquals(if (count == 20) "empty" else "short", outcome())
        }
        assertEquals(1, decoder.finished)
        assertTrue(llm.requests.isEmpty())
        assertEquals(0, whisper.calls)
        close(engine)
    }

    @Test fun recognizerFailureReplaysTheWholeRecordingThroughWhisper() = runBlocking {
        val mic = Mic()
        val decoder = Decoder(fail = true)
        val llm = Llm()
        val logs = Channel<String>(1)
        val replay = CompletableDeferred<ByteArray>()
        val whisper = object : LocalSpeechRecognizer by Recognizer(mic) {
            override suspend fun transcribe(pcm16Le: ByteArray, sampleRate: Int): String {
                replay.complete(pcm16Le)
                return "代替"
            }
        }
        val engine = ConversationEngine(mic, Speaker(mic), Voice(), whisper, llm,
            pttRecognizer = decoder, reportPtt = { logs.trySend(it) })
        engine.startPushToTalk()
        mic.record()
        withTimeout(5000) { decoder.first.await() }
        engine.stopPushToTalkAndProcess()
        val log = withTimeout(5000) { logs.receive() }
        assertArrayEquals(ByteArray(20 * 640) { 10 }, withTimeout(5000) { replay.await() })
        assertEquals("fallback", JsonParser.parseString(log).asJsonObject["mode"].asString)
        assertEquals(listOf("代替"), llm.requests)
        close(engine)
    }

    private suspend fun Mic.record() {
        val frames=withTimeout(5000){opened.receive()}
        repeat(20){frames.send(ByteArray(640){10})}
    }
    private suspend fun close(engine:ConversationEngine){engine.close();withTimeout(5000){engine.awaitClosed()}}
    @Test fun phonePushToTalkRunsSttLlmSelectedTtsWithoutUsbAndRejectsDuplicateSend()=runBlocking {
        val mic=Mic();val speaker=Speaker(mic);val recognizer=Recognizer(mic);val voice=Voice()
        val engine=ConversationEngine(mic,speaker,voice,recognizer,Llm())
        engine.startPushToTalk();mic.record()
        engine.stopPushToTalkAndProcess();engine.stopPushToTalkAndProcess()
        withTimeout(5000){speaker.finished.receive()}
        assertEquals(1,recognizer.calls);assertEquals(1,voice.starts)
        assertEquals(listOf("begin","write","finish"),speaker.calls.toList())
        engine.stop();close(engine)
    }
    @Test fun stopDiscardsRecordingAndRestartUsesFreshMicrophone()=runBlocking {
        val mic=Mic();val speaker=Speaker(mic);val recognizer=Recognizer(mic)
        val engine=ConversationEngine(mic,speaker,Voice(),recognizer,Llm())
        engine.startPushToTalk();mic.record();engine.stop()
        assertFalse(mic.active);assertEquals(0,recognizer.calls)
        engine.startPushToTalk();mic.record();engine.stopPushToTalkAndProcess()
        withTimeout(5000){speaker.finished.receive()}
        assertEquals(2,mic.starts);assertEquals(1,recognizer.calls)
        close(engine)
    }
    @Test fun modeSwitchAbortsOldSpeechAndNextTurnUsesOnlyNewAudioDevices()=runBlocking {
        val old=Mic();val speaker=Speaker(old);val voice=Voice().apply{block=true}
        val recognizer=Recognizer(old)
        val engine=ConversationEngine(old,speaker,voice,recognizer,Llm())
        engine.startPushToTalk();old.record();engine.stopPushToTalkAndProcess()
        withTimeout(5000){speaker.writes.receive()}
        val phone=Mic();val next=Speaker(phone)
        withTimeout(5000){engine.switchAudio(phone,next)}
        assertFalse(old.active);assertTrue("abort" in speaker.calls);assertFalse("finish" in speaker.calls)
        voice.block=false
        engine.startPushToTalk();phone.record();engine.stopPushToTalkAndProcess()
        withTimeout(5000){next.finished.receive()}
        assertEquals(1,old.starts);assertEquals(1,phone.starts);assertEquals(2,voice.starts)
        close(engine)
    }
    @Test fun automaticListeningWaitsUntilSpeakerDrainFinishes()=runBlocking {
        val mic=Mic();val speaker=Speaker(mic).apply{drain=CompletableDeferred()}
        val recognizer=Recognizer(mic)
        val engine=ConversationEngine(mic,speaker,Voice(),recognizer,Llm(),endpointDetectorFactory={object:SpeechEndpointDetector{
            var n=0;override fun reset(){n=0};override fun isSpeech(chunk:ByteArray)=n++<20;override fun close()=Unit
        }})
        engine.startAutomatic()
        val frames=withTimeout(5000){mic.opened.receive()}
        repeat(60){frames.send(ByteArray(640){10})}
        withTimeout(5000){speaker.finishing.await()}
        assertFalse(mic.active);assertEquals(1,mic.starts)
        speaker.drain!!.complete(Unit)
        withTimeout(5000){mic.opened.receive()}
        assertEquals(2,mic.starts)
        engine.stop();assertFalse(mic.active);close(engine)
    }
    @Test fun missingSelectedVoiceCannotOpenMicrophone()=runBlocking {
        val mic=Mic();val speaker=Speaker(mic)
        val missing=object:SpeechSynthesizer{override val isLoaded=false;override fun synthesize(text:String)=emptyFlow<SpeechSynthesizer.AudioChunk>();override fun cancel()=Unit;override fun close()=Unit}
        val engine=ConversationEngine(mic,speaker,missing,Recognizer(mic),Llm())
        assertTrue(runCatching{engine.startPushToTalk()}.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching{engine.startAutomatic()}.exceptionOrNull() is IllegalStateException)
        assertEquals(0,mic.starts);close(engine)
    }
    @Test fun permissionFailureReturnsIdleAndGrantAloneDoesNotStartRecording()=runBlocking {
        val mic=Mic();val speaker=Speaker(mic);val recognizer=Recognizer(mic)
        val denied=object:PcmAudioSource {
            override val sampleRate=16000;override val channelCount=1;override val bytesPerSample=2
            override fun chunks()=flow<ByteArray>{throw SecurityException("permission denied")}
            override fun stop()=Unit
        }
        val engine=ConversationEngine(denied,speaker,Voice(),recognizer,Llm())
        val errors=Channel<ConversationEvent.Failure>(Channel.UNLIMITED)
        val collector=launch {engine.events.collect {if(it is ConversationEvent.Failure)errors.send(it)}}
        yield();engine.startPushToTalk()
        assertTrue(withTimeout(5000){errors.receive()}.cause is SecurityException)
        withTimeout(5000){engine.switchAudio(mic,speaker)}
        assertEquals(0,mic.starts);assertEquals(0,recognizer.calls)
        engine.startPushToTalk();mic.record();engine.stopPushToTalkAndProcess()
        withTimeout(5000){speaker.finished.receive()}
        assertEquals(1,recognizer.calls)
        collector.cancel();close(engine)
    }
}
