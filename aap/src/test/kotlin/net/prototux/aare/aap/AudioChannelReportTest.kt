package net.prototux.aare.aap

import aap_protobuf.service.control.message.ServiceDiscoveryResponseOuterClass.ServiceDiscoveryResponse
import net.prototux.aare.aap.cert.SelfSignedCertificate
import net.prototux.aare.aap.channels.AudioChannel
import net.prototux.aare.aap.channels.MediaSinkChannel
import net.prototux.aare.aap.sim.HeadUnitSimulator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AudioChannelReportTest {
    private val simulators = CopyOnWriteArrayList<HeadUnitSimulator>()

    @After
    fun tearDown() {
        simulators.forEach { it.stop() }
    }

    private fun openAllAudioChannels(): Pair<HeadUnitSimulator, List<AudioChannel>> {
        val server = ServerSocket(0)
        val huSocket = Socket("127.0.0.1", server.localPort)
        val phoneSocket = server.accept()
        server.close()
        val hu = HeadUnitSimulator(SocketTransport(huSocket), maxUnacked = 2)
        simulators += hu
        val channels = CopyOnWriteArrayList<AudioChannel>()
        val running = CountDownLatch(1)
        val id = SelfSignedCertificate.generate("phone")
        AapSession(
            SocketTransport(phoneSocket),
            PhoneIdentity(id.certificate, id.keyPair.private),
            PhoneDescription(deviceName = "Test phone", label = "DroidCar", instanceId = "test-audio-report"),
            callbacks = object : AapSession.Callbacks {
                override fun onServiceDiscovery(session: AapSession, response: ServiceDiscoveryResponse): List<ServiceChannel> =
                    response.channelsList.mapNotNull { s ->
                        if (s.hasMediaSinkService() && s.mediaSinkService.videoConfigsCount == 0) {
                            AudioChannel(s).also { channels += it }
                        } else {
                            null
                        }
                    }

                override fun onRunning(session: AapSession) = running.countDown()
                override fun onClosed(session: AapSession, reason: String, error: Throwable?) {}
            },
        ).start()
        hu.start()
        assertTrue("session should reach RUNNING", running.await(10, TimeUnit.SECONDS))
        val deadline = System.currentTimeMillis() + 5_000
        while (channels.any { !it.ready } && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue("all audio channels should become ready", channels.all { it.ready })
        return hu to channels
    }

    @Test
    fun reportLabelsEachStreamTypeAccurately() {
        val (_, channels) = openAllAudioChannels()
        val media = channels.first { it.streamType.name.endsWith("MEDIA") }
        val guidance = channels.first { it.streamType.name.endsWith("GUIDANCE") }
        val system = channels.first { it.streamType.name.endsWith("SYSTEM_AUDIO") }

        assertTrue(media.report().startsWith("media sent "))
        assertTrue(guidance.report().startsWith("guidance sent "))
        assertTrue(system.report().startsWith("system_audio sent "))
    }

    @Test
    fun noteWindowFullIncrementsDropsOncePerCallAndFeedsStallDetection() {
        val (hu, channels) = openAllAudioChannels()
        val media = channels.first { it.streamType.name.endsWith("MEDIA") }
        hu.ackAudio = false
        media.startPlayback()

        var ts = 0L
        while (media.hasRoom) {
            assertTrue(media.sendPcm(ByteArray(10 + 3840), 10, 3840, ts++ * 20_000L))
        }
        assertFalse(media.ackless)

        val before = media.droppedChunks
        media.noteWindowFull()
        assertEquals(before + 1L, media.droppedChunks)
        assertFalse("one dropped frame must not trip ackless immediately", media.ackless)

        val threshold = 2 * media.maxUnacked + MediaSinkChannel.ACKLESS_AFTER + 2
        repeat(threshold) { media.noteWindowFull() }
        assertEquals(before + 1L + threshold, media.droppedChunks)
        assertTrue("sustained noteWindowFull without acks must trip ackless", media.ackless)
    }
}
