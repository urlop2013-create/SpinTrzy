package dev.spinshot.data

import dev.spinshot.core.CaptureMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun savedCaptureCanBeReadBackAndDeleted() {
        val repository = CaptureRepository(folder.root)
        val writer = repository.newCapture(CaptureMode.ROTATION, now = 1000)
        writer.addFrame(5000, 0f, 960, 1280) { it.write(1) }
        writer.addFrame(5100, 3f, 960, 1280) { it.write(2) }
        assertTrue("unfinished captures are hidden", repository.list().isEmpty())

        val id = writer.finish(3f)!!
        val capture = repository.list().single()
        assertEquals(id, capture.id)
        assertEquals(listOf("frame_0000.jpg", "frame_0001.jpg"), capture.frames.map { it.name })
        assertEquals(960, capture.width)
        assertEquals(3f, capture.sweepDegrees, 0.001f)

        repository.delete(id)
        assertNull(repository.get(id))
    }

    @Test
    fun tooShortAndInterruptedCapturesLeaveNothingBehind() {
        val repository = CaptureRepository(folder.root)
        val short = repository.newCapture(CaptureMode.TIME)
        short.addFrame(0, 0f, 10, 10) { it.write(1) }
        assertNull(short.finish(0f))

        repository.newCapture(CaptureMode.TIME) // never finished
        repository.cleanupIncomplete()
        assertEquals(0, folder.root.list()!!.size)
    }
}
